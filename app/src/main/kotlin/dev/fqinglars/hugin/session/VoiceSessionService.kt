package dev.fqinglars.hugin.session

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import dev.fqinglars.hugin.MainActivity
import dev.fqinglars.hugin.agent.AgentConfig
import dev.fqinglars.hugin.agent.AgentEvent
import dev.fqinglars.hugin.agent.AgentOrchestrator
import dev.fqinglars.hugin.agent.LatencyTracker
import dev.fqinglars.hugin.agent.LlmProviderConfig
import dev.fqinglars.hugin.agent.LlmRequest
import dev.fqinglars.hugin.agent.LlmRouter
import dev.fqinglars.hugin.agent.SttConfig
import dev.fqinglars.hugin.agent.SttEngine
import dev.fqinglars.hugin.agent.SttEvent
import dev.fqinglars.hugin.agent.ToolRegistry
import dev.fqinglars.hugin.agent.TtsEngine
import dev.fqinglars.hugin.agent.registerIn
import dev.fqinglars.hugin.audio.AndroidAudioCapture
import dev.fqinglars.hugin.audio.AndroidAudioDeviceSource
import dev.fqinglars.hugin.audio.AndroidAudioOutput
import dev.fqinglars.hugin.audio.AudioCapture
import dev.fqinglars.hugin.audio.AudioInputChooser
import dev.fqinglars.hugin.audio.AudioOutput
import dev.fqinglars.hugin.audio.LegacyRecordingCleanup
import dev.fqinglars.hugin.llm.LlmProviderCatalog
import dev.fqinglars.hugin.mcp.McpClient
import dev.fqinglars.hugin.mcp.StreamableHttpMcpTransport
import dev.fqinglars.hugin.mcp.registerTools
import dev.fqinglars.hugin.models.ModelLocator
import dev.fqinglars.hugin.runtime.HuginRuntime
import dev.fqinglars.hugin.settings.HuginSettingsStore
import dev.fqinglars.hugin.settings.SharedPreferencesSettingsStorage
import dev.fqinglars.hugin.settings.TtsEngineKind
import dev.fqinglars.hugin.stt.EndpointDetector
import dev.fqinglars.hugin.stt.EndpointSignal
import dev.fqinglars.hugin.stt.SttEngineFactory
import dev.fqinglars.hugin.stt.SttModelCatalog
import dev.fqinglars.hugin.stt.SttModelLocator
import dev.fqinglars.hugin.stt.SttModelOption
import dev.fqinglars.hugin.tools.AndroidSystemTools
import dev.fqinglars.hugin.tts.PiperTtsEngine
import dev.fqinglars.hugin.tts.SupertonicTtsEngine
import java.io.Closeable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume

private sealed interface PlaybackMessage {
    data class Audio(val pcm: ByteArray, val sampleRate: Int) : PlaybackMessage
    data class Barrier(val done: CompletableDeferred<Unit>) : PlaybackMessage
}

class VoiceSessionService : Service() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var settings: HuginSettingsStore
    private lateinit var notificationManager: NotificationManager

    private var capture: AndroidAudioCapture? = null
    private var capturing = false
    private var sessionId: String = ""
    private var sessionStartedAtMs = 0L
    private var sessionFinalized = false
    private var turnStarted = false
    private val sessionTurns = mutableListOf<SessionTurn>()
    private var selectedInputDeviceId: Int? = null
    private var audioChannel: Channel<ByteArray>? = null
    private var endpointDetector: EndpointDetector? = null
    private var sttEngine: SttEngine? = null
    private var ttsEngine: TtsEngine? = null
    private var runtime: HuginRuntime? = null
    private var sessionRegistry: ToolRegistry? = null
    private var sttJob: Job? = null
    private var turnJob: Job? = null
    private var speechQueue: Channel<PlaybackMessage>? = null
    private var playbackJob: Job? = null
    private val llmHttpClient = OkHttpClient()
    private val mcpClients = ArrayList<McpClient>()
    @Volatile
    private var activeAudioOutput: AndroidAudioOutput? = null

    override fun onCreate() {
        super.onCreate()
        val prefs = getSharedPreferences(HuginSettingsStore.PREFS_NAME, Context.MODE_PRIVATE)
        settings = HuginSettingsStore(SharedPreferencesSettingsStorage(prefs))
        notificationManager = getSystemService(NotificationManager::class.java)
        SessionHistory.initialize(applicationContext)
        LegacyRecordingCleanup.cleanup(applicationContext)
        ensureChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> handleStart(intent)
            ACTION_STOP, ACTION_ABORT -> stopSession()
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun handleStart(intent: Intent) {
        if (VoiceSessionBus.state.value.running) return
        sessionId = ""
        sessionStartedAtMs = 0L
        sessionFinalized = false
        turnStarted = false
        sessionTurns.clear()
        enterForeground("Подготовка…")

        val trigger = VoiceTrigger.fromName(intent.getStringExtra(EXTRA_TRIGGER))
        if (trigger == null) {
            failAndStop("Неизвестный триггер")
            return
        }
        if (!TriggerGate.allows(trigger, settings.triggerSettings())) {
            failAndStop("Триггер отключён в настройках")
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            failAndStop("Нет разрешения на микрофон")
            return
        }
        val llm = settings.llmSettings()
        if (llm == null) {
            failAndStop("LLM не настроен — выберите провайдера и модель в настройках")
            return
        }
        val sttModel = selectedSttModel()
        if (!SttModelLocator.isInstalled(this, sttModel)) {
            failAndStop(
                "Модель STT не найдена: " + sttModel.label +
                    ". Скачайте её в настройках → «Распознавание речи».",
            )
            return
        }

        val inputs = AndroidAudioDeviceSource(this).inputDevices()
        val choice = AudioInputChooser.choose(settings.preferredInputDeviceId(), inputs)
        selectedInputDeviceId = choice.deviceId
        val deviceName = choice.deviceId?.let { id -> inputs.firstOrNull { it.id == id }?.name } ?: "Авто"

        sessionId = UUID.randomUUID().toString()
        sessionStartedAtMs = System.currentTimeMillis()
        VoiceSessionBus.start(trigger, deviceName, sessionId)
        startPlaybackWorker()
        val error = startListening()
        if (error != null) {
            failAndStop(error)
        }
    }

    private fun startListening(): String? {
        if (sessionFinalized) return null
        val channel = Channel<ByteArray>(Channel.UNLIMITED)
        audioChannel = channel
        endpointDetector = EndpointDetector()
        turnStarted = false
        val engine = AndroidAudioCapture(this, selectedInputDeviceId)
        val error = engine.start(object : AudioCapture.Listener {
            override fun onChunk(chunk: ByteArray) {
                VoiceSessionBus.updateProgress(chunksDelta = 1, bytesDelta = chunk.size.toLong())
                audioChannel?.trySend(chunk)
                val signal = endpointDetector?.onChunk(chunk, CHUNK_MS)
                if (signal is EndpointSignal.EndpointReached) {
                    mainHandler.post { onEndpointReached(signal.reason) }
                }
            }

            override fun onError(message: String) {
                mainHandler.post { if (capturing) failAndStop(message) }
            }
        })
        if (error != null) {
            runCatching { channel.close() }
            audioChannel = null
            endpointDetector = null
            return error
        }
        capture = engine
        capturing = true
        updateNotification(if (sessionTurns.isEmpty()) "Слушаю…" else "Слушаю продолжение…")
        startSttCollection()
        return null
    }

    private fun startPlaybackWorker() {
        val queue = Channel<PlaybackMessage>(Channel.UNLIMITED)
        speechQueue = queue
        playbackJob = serviceScope.launch(Dispatchers.Main.immediate) {
            try {
                for (message in queue) {
                    when (message) {
                        is PlaybackMessage.Audio -> {
                            val error = playPcm(message.pcm, message.sampleRate, settings.preferredOutputDeviceId())
                            if (error != null) {
                                finishSession(error = "Ошибка воспроизведения: " + error)
                                return@launch
                            }
                        }
                        is PlaybackMessage.Barrier -> message.done.complete(Unit)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    private fun startSttCollection() {
        val channel = audioChannel ?: return
        val option = selectedSttModel()
        sttJob = serviceScope.launch(Dispatchers.Default) {
            try {
                val engine = sttEngine ?: SttEngineFactory.create(this@VoiceSessionService, option).also {
                    sttEngine = it
                    Log.i(TAG, "Using STT model " + option.id + " (" + option.engine.storageKey + ")")
                }
                engine.transcribe(channel.receiveAsFlow(), SttConfig(sampleRate = 16_000)).collect { event ->
                    withContext(Dispatchers.Main.immediate) { handleSttEvent(event) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    if (!sessionFinalized) {
                        failAndStop(e.message ?: "Ошибка распознавания речи")
                    }
                }
            }
        }
    }

    private fun handleSttEvent(event: SttEvent) {
        val state = VoiceSessionBus.state.value
        if (!state.running) return
        when (event) {
            is SttEvent.Partial -> {
                if (state.phase == VoiceSessionPhase.LISTENING) {
                    VoiceSessionBus.updatePartialTranscript(event.text)
                }
            }
            is SttEvent.Error -> failAndStop(event.message)
            is SttEvent.Final -> {
                if (turnStarted) return
                val text = event.text.trim()
                if (text.isEmpty()) {
                    if (sessionTurns.isNotEmpty()) {
                        beginNextListening()
                    } else {
                        failAndStop("Не удалось распознать речь")
                    }
                    return
                }
                turnStarted = true
                VoiceSessionBus.updateTranscript(text)
                startAgentTurn(text)
            }
        }
    }

    private fun onEndpointReached(reason: String) {
        if (!capturing || turnStarted) return
        if (reason == "no_speech") {
            if (sessionTurns.isEmpty()) {
                failAndStop("Речь не обнаружена")
            } else {
                finishSession(error = null)
            }
            return
        }
        stopCapture()
        updateNotification("Распознаю…")
    }

    private fun beginNextListening() {
        if (sessionFinalized || !VoiceSessionBus.state.value.running) return
        when (VoiceSessionBus.state.value.phase) {
            VoiceSessionPhase.SPEAKING -> {
                VoiceSessionBus.transitionTo(VoiceSessionPhase.FOLLOW_UP)
                VoiceSessionBus.transitionTo(VoiceSessionPhase.LISTENING)
            }
            VoiceSessionPhase.THINKING,
            VoiceSessionPhase.FOLLOW_UP,
            -> VoiceSessionBus.transitionTo(VoiceSessionPhase.LISTENING)
            VoiceSessionPhase.LISTENING -> Unit
            VoiceSessionPhase.IDLE -> return
        }
        VoiceSessionBus.clearTurn()
        turnStarted = false
        sttJob?.cancel()
        sttJob = null
        val error = startListening()
        if (error != null) {
            failAndStop(error)
        }
    }

    private fun startAgentTurn(transcript: String) {
        if (VoiceSessionBus.state.value.phase != VoiceSessionPhase.LISTENING) return
        VoiceSessionBus.transitionTo(VoiceSessionPhase.THINKING)
        updateNotification("Думаю…")
        val currentSessionId = sessionId
        turnJob = serviceScope.launch(Dispatchers.Default) {
            val latency = LatencyTracker()
            var finished = false
            try {
                val llm = settings.llmSettings() ?: throw IllegalStateException("LLM не настроен")
                val appRuntime = getRuntime()
                val registry = getSessionRegistry(appRuntime)
                latency.mark("tools_ready")
                val router = LlmRouter(
                    listOf(
                        LlmProviderConfig(
                            id = "primary",
                            baseUrl = llm.baseUrl,
                            model = llm.model,
                            apiKey = llm.apiKey,
                            sessionHeaderName = LlmProviderCatalog.byId(llm.providerId)?.sessionHeaderName,
                            reasoningEffortInObject = llm.providerId == "openrouter",
                        ),
                    ),
                    baseHttpClient = llmHttpClient,
                )
                val orchestrator = AgentOrchestrator(
                    llmClient = router,
                    toolRegistry = registry,
                    contextAssembler = appRuntime.contextAssembler,
                    workingContext = appRuntime.workingContext,
                    memoryRecorder = appRuntime.memoryRecorder,
                    config = AgentConfig(
                        recordMemory = true,
                        llmRequest = LlmRequest(reasoningEffort = llm.reasoningEffort),
                    ),
                    ttsProvider = ::getOrCreateTts,
                )
                val assistant = StringBuilder()
                var spoke = false
                var calledTool = false
                orchestrator.run(currentSessionId, transcript).collect { event ->
                    when (event) {
                        is AgentEvent.TextDelta -> {
                            if (assistant.isEmpty()) latency.mark("first_answer_text")
                            assistant.append(event.delta)
                            VoiceSessionBus.updateAssistantText(assistant.toString())
                        }
                        is AgentEvent.Sentence -> Unit
                        is AgentEvent.ToolCallStarted -> {
                            if (!calledTool) {
                                calledTool = true
                                latency.mark("first_tool")
                            }
                            VoiceSessionBus.updateActiveTool(currentSessionId, event.name)
                        }
                        is AgentEvent.ToolCallFinished -> VoiceSessionBus.updateActiveTool(currentSessionId, null)
                        is AgentEvent.Speech -> {
                            if (!spoke) {
                                spoke = true
                                latency.mark("first_audio_ready")
                                VoiceSessionBus.transitionTo(VoiceSessionPhase.SPEAKING)
                                updateNotification("Говорю…")
                            }
                            val queue = speechQueue
                            if (queue != null) {
                                queue.trySend(PlaybackMessage.Audio(event.pcm, event.sampleRate))
                            } else {
                                val playbackError = playPcm(event.pcm, event.sampleRate, settings.preferredOutputDeviceId())
                                if (playbackError != null) throw IllegalStateException("Ошибка воспроизведения: " + playbackError)
                            }
                        }
                        is AgentEvent.Completed -> {
                            finished = true
                            VoiceSessionBus.updateAssistantText(event.text)
                            val barrier = CompletableDeferred<Unit>()
                            val queued = speechQueue?.trySend(PlaybackMessage.Barrier(barrier))
                            if (queued == null || queued.isFailure) {
                                barrier.complete(Unit)
                            }
                            barrier.await()
                            withContext(Dispatchers.Main.immediate) {
                                if (!sessionFinalized) {
                                    sessionTurns += SessionTurn(
                                        transcript = transcript,
                                        assistantText = event.text.takeIf { it.isNotBlank() },
                                    )
                                    persistHistory(error = null, includeCurrent = false)
                                    beginNextListening()
                                }
                            }
                        }
                        is AgentEvent.Failed -> {
                            finished = true
                            withContext(Dispatchers.Main.immediate) {
                                finishSession(error = event.message, includeTurnCancel = false)
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!finished) {
                    withContext(NonCancellable + Dispatchers.Main.immediate) {
                        finishSession(error = e.message ?: "Ошибка агента", includeTurnCancel = false)
                    }
                }
            } finally {
                Log.d(TAG, "Turn latency: " + latency.spans().joinToString { it.name + "=" + it.elapsedMs + "ms" })
                activeAudioOutput = null
            }
        }
    }

    private suspend fun getSessionRegistry(appRuntime: HuginRuntime): ToolRegistry {
        sessionRegistry?.let { return it }
        val registry = ToolRegistry()
        appRuntime.memoryToolCatalog.registerIn(registry)
        AndroidSystemTools(applicationContext).registerIn(registry)
        val connections = settings.enabledMcpPlugins().map { plugin ->
            val headers = if (plugin.authToken.isNotBlank()) {
                mapOf("Authorization" to "Bearer " + plugin.authToken)
            } else {
                emptyMap()
            }
            val mcpClient = McpClient({
                StreamableHttpMcpTransport(plugin.url, extraHeaders = headers)
            })
            plugin to mcpClient
        }
        val registered = mutableListOf<McpClient>()
        try {
            val catalogs = coroutineScope {
                connections.map { (plugin, client) ->
                    async {
                        try {
                            client.listTools()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(TAG, "MCP plugin " + plugin.id + " unavailable: " + (e.message ?: e::class.simpleName))
                            null
                        }
                    }
                }.awaitAll()
            }
            for ((connection, tools) in connections.zip(catalogs)) {
                val (plugin, client) = connection
                if (tools == null) continue
                try {
                    client.registerTools(registry, plugin.namespace, tools)
                    registered += client
                } catch (e: IllegalArgumentException) {
                    Log.w(TAG, "MCP plugin " + plugin.id + " skipped: " + e.message)
                }
            }
            withContext(Dispatchers.Main.immediate) {
                if (sessionFinalized) throw CancellationException("Voice session finished")
                synchronized(mcpClients) { mcpClients += registered }
                sessionRegistry = registry
            }
        } finally {
            synchronized(mcpClients) {
                for ((_, client) in connections) {
                    if (client !in mcpClients) runCatching { client.close() }
                }
            }
        }
        return registry
    }

    private suspend fun playPcm(pcm: ByteArray, sampleRate: Int, outputDeviceId: Int?): String? {
        val output = AndroidAudioOutput(applicationContext, outputDeviceId)
        activeAudioOutput = output
        return try {
            suspendCancellableCoroutine { continuation ->
                val error = output.play(pcm, sampleRate, object : AudioOutput.Listener {
                    override fun onComplete() {
                        if (continuation.isActive) continuation.resume(null)
                    }

                    override fun onError(message: String) {
                        if (continuation.isActive) continuation.resume(message)
                    }
                })
                if (error != null && continuation.isActive) continuation.resume(error)
                continuation.invokeOnCancellation { output.stop() }
            }
        } finally {
            if (activeAudioOutput === output) activeAudioOutput = null
        }
    }

    private fun selectedSttModel(): SttModelOption {
        val kind = settings.sttEngineKind()
        val configured = SttModelCatalog.byId(settings.sttModelId(kind))
            ?.takeIf { it.engine == kind }
        return configured ?: SttModelCatalog.defaultFor(kind) ?: SttModelCatalog.models.first()
    }

    private fun getRuntime(): HuginRuntime {
        runtime?.let { return it }
        return HuginRuntime(this).also { runtime = it }
    }

    private fun getOrCreateTts(): TtsEngine? {
        ttsEngine?.let { return it }
        val selected = when (settings.ttsEngineKind()) {
            TtsEngineKind.NONE -> null
            TtsEngineKind.PIPER -> createPiperTts()
            TtsEngineKind.SUPERTONIC -> createSupertonicTts()
        }
        if (selected != null) {
            ttsEngine = selected
            return selected
        }
        Log.w(TAG, "TTS is disabled or selected model is not installed")
        return null
    }

    private fun createPiperTts(): PiperTtsEngine? {
        val voice = settings.piperVoice()
        val files = ModelLocator.piperModel(this, voice)
        if (!files.isAvailable) {
            Log.w(TAG, "Piper model not found: " + files.model.absolutePath)
            return null
        }
        return try {
            PiperTtsEngine(files).also { Log.i(TAG, "Using Piper TTS voice " + voice) }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to initialize Piper TTS: " + (e.message ?: e::class.simpleName))
            null
        } catch (e: LinkageError) {
            Log.w(TAG, "Piper native library failed: " + (e.message ?: e::class.simpleName))
            null
        }
    }

    private fun createSupertonicTts(): SupertonicTtsEngine? {
        val dir = ModelLocator.supertonicOnnxDir(this)
        val style = ModelLocator.supertonicVoiceStyle(this, ModelLocator.SUPERTONIC_STYLE)
        if (!ModelLocator.supertonicAvailable(this)) {
            Log.w(TAG, "Supertonic models not found in " + dir.absolutePath)
            return null
        }
        return try {
            SupertonicTtsEngine(dir, style).also { Log.i(TAG, "Using Supertonic TTS") }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to initialize Supertonic TTS: " + (e.message ?: e::class.simpleName))
            null
        }
    }

    private fun stopSession() {
        finishSession(error = null)
    }

    private fun failAndStop(message: String) {
        finishSession(error = message)
    }

    private fun finishSession(error: String?, includeTurnCancel: Boolean = true) {
        if (sessionFinalized) return
        sessionFinalized = true
        stopCapture()
        cancelJobsAndAudio(includeTurn = includeTurnCancel)
        persistHistory(error, includeCurrent = true)
        VoiceSessionBus.finish(error = error)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun persistHistory(error: String?, includeCurrent: Boolean) {
        if (sessionId.isEmpty()) return
        val current = VoiceSessionBus.state.value
        val turns = sessionTurns.toMutableList()
        if (includeCurrent) {
            val transcript = current.transcript?.trim().orEmpty()
            if (transcript.isNotEmpty()) {
                val answer = current.assistantText?.trim()?.takeIf { it.isNotEmpty() }
                val last = turns.lastOrNull()
                if (last == null || last.transcript != transcript || last.assistantText != answer) {
                    turns += SessionTurn(transcript = transcript, assistantText = answer)
                }
            }
        }
        val entry = SessionHistoryEntry(
            id = sessionId,
            startedAtMs = sessionStartedAtMs,
            finishedAtMs = System.currentTimeMillis(),
            trigger = current.trigger?.name,
            turns = turns,
            error = error,
            inputDeviceName = current.inputDeviceName,
        )
        if (!entry.hasContent) return
        SessionHistory.add(entry)
    }

    private fun stopCapture() {
        capturing = false
        capture?.stop()
        capture = null
        runCatching { audioChannel?.close() }
        audioChannel = null
        endpointDetector = null
    }

    private fun cancelJobsAndAudio(includeTurn: Boolean = true) {
        sttJob?.cancel()
        sttJob = null
        if (includeTurn) {
            turnJob?.cancel()
            turnJob = null
        }
        activeAudioOutput?.stop()
        activeAudioOutput = null
        runCatching { speechQueue?.close() }
        speechQueue = null
        playbackJob?.cancel()
        playbackJob = null
        synchronized(mcpClients) {
            mcpClients.forEach { runCatching { it.close() } }
            mcpClients.clear()
        }
        sessionRegistry = null
    }

    private fun updateNotification(text: String) {
        runCatching { notificationManager.notify(NOTIFICATION_ID, buildNotification(text)) }
    }

    private fun enterForeground(text: String) {
        startForeground(
            NOTIFICATION_ID,
            buildNotification(text),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
        )
    }

    private fun ensureChannels() {
        if (notificationManager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(CHANNEL_ID, "Голосовая сессия", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Активная голосовая сессия Hugin"
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun contentPendingIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun buildNotification(text: String): Notification {
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent(this),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopAction = Notification.Action.Builder(
            Icon.createWithResource(this, android.R.drawable.ic_media_pause),
            "Остановить",
            stopPendingIntent,
        ).build()
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Hugin")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentPendingIntent())
            .addAction(stopAction)
            .build()
    }

    override fun onDestroy() {
        stopCapture()
        cancelJobsAndAudio()
        if (!sessionFinalized && sessionId.isNotEmpty()) {
            sessionFinalized = true
            persistHistory(error = null, includeCurrent = true)
        }
        if (VoiceSessionBus.state.value.running) {
            VoiceSessionBus.finish(error = null)
        }
        serviceScope.cancel()
        (sttEngine as? Closeable)?.let { runCatching { it.close() } }
        sttEngine = null
        (ttsEngine as? Closeable)?.let { runCatching { it.close() } }
        ttsEngine = null
        runtime?.let { runCatching { it.close() } }
        runtime = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "VoiceSessionService"
        private const val CHUNK_MS = 300L
        const val ACTION_START = "dev.fqinglars.hugin.action.START_VOICE_SESSION"
        const val ACTION_STOP = "dev.fqinglars.hugin.action.STOP_VOICE_SESSION"
        const val ACTION_ABORT = "dev.fqinglars.hugin.action.ABORT_VOICE_SESSION"
        const val EXTRA_TRIGGER = "trigger"
        const val EXTRA_LAUNCH_TRIGGER = "dev.fqinglars.hugin.extra.LAUNCH_TRIGGER"
        const val NOTIFICATION_ID = 1001
        const val CHANNEL_ID = "hugin_voice_session"

        fun startIntent(context: Context, trigger: VoiceTrigger): Intent =
            Intent(context, VoiceSessionService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_TRIGGER, trigger.name)

        fun stopIntent(context: Context): Intent =
            Intent(context, VoiceSessionService::class.java).setAction(ACTION_STOP)

        fun abortIntent(context: Context): Intent =
            Intent(context, VoiceSessionService::class.java).setAction(ACTION_ABORT)
    }
}
