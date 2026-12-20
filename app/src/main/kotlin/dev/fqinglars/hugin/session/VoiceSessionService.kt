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
import dev.fqinglars.hugin.agent.LlmProviderConfig
import dev.fqinglars.hugin.agent.LlmRouter
import dev.fqinglars.hugin.agent.PromptBuilder
import dev.fqinglars.hugin.agent.SttConfig
import dev.fqinglars.hugin.agent.SttEvent
import dev.fqinglars.hugin.agent.ToolRegistry
import dev.fqinglars.hugin.agent.registerIn
import dev.fqinglars.hugin.llm.LlmProviderCatalog
import dev.fqinglars.hugin.audio.AndroidAudioCapture
import dev.fqinglars.hugin.audio.AndroidAudioDeviceSource
import dev.fqinglars.hugin.audio.AndroidAudioOutput
import dev.fqinglars.hugin.audio.AudioCapture
import dev.fqinglars.hugin.audio.AudioInputChooser
import dev.fqinglars.hugin.audio.AudioOutput
import dev.fqinglars.hugin.audio.RecordingHandle
import dev.fqinglars.hugin.audio.RecordingStore
import dev.fqinglars.hugin.mcp.McpClient
import dev.fqinglars.hugin.mcp.StreamableHttpMcpTransport
import dev.fqinglars.hugin.mcp.registerTools
import dev.fqinglars.hugin.models.ModelLocator
import dev.fqinglars.hugin.runtime.HuginRuntime
import dev.fqinglars.hugin.settings.HuginSettingsStore
import dev.fqinglars.hugin.settings.SharedPreferencesSettingsStorage
import dev.fqinglars.hugin.session.SessionHistory
import dev.fqinglars.hugin.session.SessionHistoryEntry
import dev.fqinglars.hugin.stt.EndpointDetector
import dev.fqinglars.hugin.stt.EndpointSignal
import dev.fqinglars.hugin.stt.TOneSttEngine
import dev.fqinglars.hugin.tts.SupertonicTtsEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.coroutines.resume

class VoiceSessionService : Service() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var settings: HuginSettingsStore
    private lateinit var notificationManager: NotificationManager
    private lateinit var recordingStore: RecordingStore

    private var capture: AndroidAudioCapture? = null
    private var recording: RecordingHandle? = null
    private var capturing = false
    private var lastSavedRecording: SavedRecording? = null
    private var sessionId: String = ""
    private var sessionStartedAtMs = 0L
    private var historyRecorded = false
    private var pipelineActive = false
    private var turnStarted = false
    private var audioChannel: Channel<ByteArray>? = null
    private var endpointDetector: EndpointDetector? = null
    private var sttEngine: TOneSttEngine? = null
    private var ttsEngine: SupertonicTtsEngine? = null
    private var runtime: HuginRuntime? = null
    private var sttJob: Job? = null
    private var turnJob: Job? = null
    private val mcpClients = ArrayList<McpClient>()
    @Volatile
    private var activeAudioOutput: AndroidAudioOutput? = null

    override fun onCreate() {
        super.onCreate()
        val prefs = getSharedPreferences(HuginSettingsStore.PREFS_NAME, Context.MODE_PRIVATE)
        settings = HuginSettingsStore(SharedPreferencesSettingsStorage(prefs))
        notificationManager = getSystemService(NotificationManager::class.java)
        recordingStore = RecordingStore(File(filesDir, "recordings"))
        SessionHistory.initialize(applicationContext)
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
        notificationManager.cancel(RECORDING_NOTIFICATION_ID)
        sessionId = ""
        sessionStartedAtMs = 0L
        historyRecorded = false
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
        if (capturing) return

        val llm = settings.llmSettings()
        if (llm != null) {
            val sttModel = ModelLocator.tOneModel(this)
            if (!sttModel.isFile) {
                failAndStop("Модель T-One не найдена: " + sttModel.absolutePath)
                return
            }
        }

        val inputs = AndroidAudioDeviceSource(this).inputDevices()
        val choice = AudioInputChooser.choose(settings.preferredInputDeviceId(), inputs)
        val deviceName = choice.deviceId?.let { id -> inputs.firstOrNull { it.id == id }?.name } ?: "Авто"

        val handle = try {
            recordingStore.startRecording()
        } catch (e: IOException) {
            failAndStop("Не удалось создать файл записи: " + e.message)
            return
        }
        recording = handle

        pipelineActive = llm != null
        turnStarted = false
        lastSavedRecording = null
        sessionId = UUID.randomUUID().toString()
        sessionStartedAtMs = System.currentTimeMillis()
        if (pipelineActive) {
            audioChannel = Channel(Channel.UNLIMITED)
            endpointDetector = EndpointDetector()
        }

        val engine = AndroidAudioCapture(this, choice.deviceId)
        val error = engine.start(object : AudioCapture.Listener {
            override fun onChunk(chunk: ByteArray) {
                try {
                    handle.writer.write(chunk)
                } catch (e: IOException) {
                    mainHandler.post { if (capturing) failAndStop("Ошибка записи: " + e.message) }
                    return
                }
                VoiceSessionBus.updateProgress(chunksDelta = 1, bytesDelta = chunk.size.toLong())
                if (pipelineActive) {
                    audioChannel?.trySend(chunk)
                    val signal = endpointDetector?.onChunk(chunk, CHUNK_MS)
                    if (signal is EndpointSignal.EndpointReached) {
                        mainHandler.post { onEndpointReached(signal.reason) }
                    }
                }
            }

            override fun onError(message: String) {
                mainHandler.post { if (capturing) failAndStop(message) }
            }
        })
        if (error != null) {
            recording = null
            runCatching { handle.writer.close() }
            handle.file.delete()
            audioChannel?.close()
            audioChannel = null
            endpointDetector = null
            failAndStop(error)
            return
        }
        capture = engine
        capturing = true
        VoiceSessionBus.start(trigger, deviceName)
        runCatching {
            notificationManager.notify(
                NOTIFICATION_ID,
                buildNotification("Триггер: " + trigger.displayName + " · вход: " + deviceName),
            )
        }
        if (pipelineActive) {
            startSttCollection()
        }
    }

    private fun startSttCollection() {
        val channel = audioChannel ?: return
        val modelPath = ModelLocator.tOneModel(this)
        sttJob = serviceScope.launch(Dispatchers.Default) {
            try {
                val engine = sttEngine ?: TOneSttEngine(modelPath).also { sttEngine = it }
                engine.transcribe(channel.receiveAsFlow(), SttConfig(sampleRate = 16_000)).collect { event ->
                    withContext(Dispatchers.Main.immediate) { handleSttEvent(event) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    if (capturing || VoiceSessionBus.state.value.phase == VoiceSessionPhase.THINKING) {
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
                    failAndStop("Не удалось распознать речь")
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
            failAndStop("Речь не обнаружена")
            return
        }
        stopCaptureAndSave(notify = true)
        updateNotification("Распознаю…")
    }

    private fun startAgentTurn(transcript: String) {
        if (VoiceSessionBus.state.value.phase != VoiceSessionPhase.LISTENING) return
        VoiceSessionBus.transitionTo(VoiceSessionPhase.THINKING)
        updateNotification("Думаю…")
        val savedBeforeTurn = lastSavedRecording
        val outputDevice = settings.preferredOutputDeviceId()
        turnJob = serviceScope.launch(Dispatchers.Default) {
            var finished = false
            try {
                val llm = settings.llmSettings() ?: throw IllegalStateException("LLM не настроен")
                val appRuntime = getRuntime()
                val registry = ToolRegistry()
                appRuntime.memoryToolCatalog.registerIn(registry)
                for (plugin in settings.enabledMcpPlugins()) {
                    val headers = if (plugin.authToken.isNotBlank()) {
                        mapOf("Authorization" to "Bearer " + plugin.authToken)
                    } else {
                        emptyMap()
                    }
                    val mcpClient = McpClient({
                        StreamableHttpMcpTransport(plugin.url, extraHeaders = headers)
                    })
                    try {
                        mcpClient.registerTools(registry, plugin.namespace)
                        synchronized(mcpClients) { mcpClients += mcpClient }
                    } catch (e: Exception) {
                        runCatching { mcpClient.close() }
                        Log.w(TAG, "MCP plugin " + plugin.id + " unavailable: " + (e.message ?: e::class.simpleName))
                    }
                }
                val tts = getOrCreateTts()
                val router = LlmRouter(
                    listOf(
                        LlmProviderConfig(
                            id = "primary",
                            baseUrl = llm.baseUrl,
                            model = llm.model,
                            apiKey = llm.apiKey,
                            sessionHeaderName = LlmProviderCatalog.byId(llm.providerId)?.sessionHeaderName,
                        ),
                    ),
                )
                val orchestrator = AgentOrchestrator(
                    llmClient = router,
                    toolRegistry = registry,
                    contextAssembler = appRuntime.contextAssembler,
                    workingContext = appRuntime.workingContext,
                    ttsEngine = tts,
                    promptBuilder = PromptBuilder(),
                    memoryRecorder = appRuntime.memoryRecorder,
                    config = AgentConfig(recordMemory = true),
                )
                val assistant = StringBuilder()
                var spoke = false
                orchestrator.run(sessionId, transcript).collect { event ->
                    when (event) {
                        is AgentEvent.TextDelta -> {
                            assistant.append(event.delta)
                            VoiceSessionBus.updateAssistantText(assistant.toString())
                        }
                        is AgentEvent.Sentence, is AgentEvent.ToolCallStarted, is AgentEvent.ToolCallFinished -> Unit
                        is AgentEvent.Speech -> {
                            if (!spoke) {
                                spoke = true
                                VoiceSessionBus.transitionTo(VoiceSessionPhase.SPEAKING)
                                updateNotification("Говорю…")
                            }
                            val playbackError = playPcm(event.pcm, event.sampleRate, outputDevice)
                            if (playbackError != null) throw IllegalStateException("Ошибка воспроизведения: " + playbackError)
                        }
                        is AgentEvent.Completed -> {
                            finished = true
                            VoiceSessionBus.updateAssistantText(event.text)
                            withContext(Dispatchers.Main.immediate) { finishAfterTurn(savedBeforeTurn, null) }
                        }
                        is AgentEvent.Failed -> {
                            finished = true
                            withContext(Dispatchers.Main.immediate) { finishAfterTurn(savedBeforeTurn, event.message) }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!finished) {
                    withContext(NonCancellable + Dispatchers.Main.immediate) {
                        finishAfterTurn(savedBeforeTurn, e.message ?: "Ошибка агента")
                    }
                }
            } finally {
                activeAudioOutput = null
            }
        }
    }

    private suspend fun playPcm(pcm: ByteArray, sampleRate: Int, outputDeviceId: Int?): String? {
        val output = AndroidAudioOutput(applicationContext, outputDeviceId)
        activeAudioOutput = output
        return suspendCancellableCoroutine { continuation ->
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
    }

    private fun getRuntime(): HuginRuntime {
        runtime?.let { return it }
        return HuginRuntime(this).also { runtime = it }
    }

    private fun getOrCreateTts(): SupertonicTtsEngine? {
        ttsEngine?.let { return it }
        val dir = ModelLocator.supertonicOnnxDir(this)
        val style = ModelLocator.supertonicVoiceStyle(this, "M1")
        if (!File(dir, "tts.json").isFile || !style.isFile) {
            Log.w(TAG, "Supertonic models not found in " + dir.absolutePath)
            return null
        }
        return try {
            SupertonicTtsEngine(dir, style).also { ttsEngine = it }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to initialize TTS: " + (e.message ?: e::class.simpleName))
            null
        }
    }

    private fun stopSession() {
        val saved = stopCaptureAndSave(notify = true)
        cancelJobsAndAudio()
        finishSession(saved, null)
    }

    private fun failAndStop(message: String) {
        val saved = stopCaptureAndSave(notify = true)
        cancelJobsAndAudio()
        finishSession(saved, message)
    }

    private fun finishAfterTurn(saved: SavedRecording?, error: String?) {
        cancelJobsAndAudio(includeTurn = false)
        finishSession(saved, error)
    }

    private fun finishSession(saved: SavedRecording?, error: String?) {
        val effectiveSaved = saved ?: lastSavedRecording
        recordHistory(error)
        VoiceSessionBus.finish(saved = effectiveSaved, error = error)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun recordHistory(error: String?) {
        if (historyRecorded || sessionId.isEmpty()) return
        val current = VoiceSessionBus.state.value
        val recording = lastSavedRecording
        val entry = SessionHistoryEntry(
            id = sessionId,
            startedAtMs = sessionStartedAtMs,
            finishedAtMs = System.currentTimeMillis(),
            trigger = current.trigger?.name,
            transcript = current.transcript,
            assistantText = current.assistantText,
            error = error,
            recordingFileName = recording?.fileName,
            recordingDurationMs = recording?.durationMs ?: 0,
            inputDeviceName = current.inputDeviceName,
        )
        if (!entry.hasContent) return
        historyRecorded = true
        SessionHistory.add(entry)
    }

    private fun stopCaptureAndSave(notify: Boolean): SavedRecording? {
        capturing = false
        capture?.stop()
        capture = null
        runCatching { audioChannel?.close() }
        audioChannel = null
        endpointDetector = null
        val saved = finishRecording()
        if (saved != null) {
            lastSavedRecording = saved
            if (notify) notifyRecordingSaved(saved)
        }
        return saved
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
        synchronized(mcpClients) {
            mcpClients.forEach { runCatching { it.close() } }
            mcpClients.clear()
        }
    }

    private fun finishRecording(): SavedRecording? {
        val handle = recording ?: return null
        recording = null
        val writer = handle.writer
        runCatching { writer.close() }
        return if (writer.dataBytes > 0) {
            SavedRecording(
                fileName = handle.file.name,
                absolutePath = handle.file.absolutePath,
                sizeBytes = writer.dataBytes,
                durationMs = writer.durationMs,
            )
        } else {
            handle.file.delete()
            null
        }
    }

    private fun notifyRecordingSaved(saved: SavedRecording) {
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val notification = Notification.Builder(this, RECORDINGS_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Запись сохранена")
            .setContentText(saved.fileName + " · " + saved.durationLabel)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent())
            .build()
        runCatching { notificationManager.notify(RECORDING_NOTIFICATION_ID, notification) }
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
        if (notificationManager.getNotificationChannel(RECORDINGS_CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                RECORDINGS_CHANNEL_ID,
                "Сохранённые записи",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Уведомления о сохранённых записях Hugin"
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
        capturing = false
        capture?.stop()
        capture = null
        val saved = finishRecording()
        if (saved != null) lastSavedRecording = saved
        cancelJobsAndAudio()
        if (sessionId.isNotEmpty() && !historyRecorded) {
            recordHistory(null)
        }
        if (VoiceSessionBus.state.value.running || saved != null) {
            VoiceSessionBus.finish(saved = saved ?: lastSavedRecording, error = null)
        }
        serviceScope.cancel()
        sttEngine?.let { runCatching { it.close() } }
        sttEngine = null
        ttsEngine?.let { runCatching { it.close() } }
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
        const val RECORDING_NOTIFICATION_ID = 1002
        const val CHANNEL_ID = "hugin_voice_session"
        const val RECORDINGS_CHANNEL_ID = "hugin_recordings"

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
