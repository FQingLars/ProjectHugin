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
import dev.fqinglars.hugin.MainActivity
import dev.fqinglars.hugin.audio.AndroidAudioCapture
import dev.fqinglars.hugin.audio.AndroidAudioDeviceSource
import dev.fqinglars.hugin.audio.AudioCapture
import dev.fqinglars.hugin.audio.AudioInputChooser
import dev.fqinglars.hugin.audio.RecordingHandle
import dev.fqinglars.hugin.audio.RecordingStore
import dev.fqinglars.hugin.settings.HuginSettingsStore
import dev.fqinglars.hugin.settings.SharedPreferencesSettingsStorage
import java.io.File
import java.io.IOException

class VoiceSessionService : Service() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var settings: HuginSettingsStore
    private lateinit var notificationManager: NotificationManager
    private lateinit var recordingStore: RecordingStore
    private var capture: AndroidAudioCapture? = null
    private var recording: RecordingHandle? = null
    private var capturing = false

    override fun onCreate() {
        super.onCreate()
        val prefs = getSharedPreferences(HuginSettingsStore.PREFS_NAME, Context.MODE_PRIVATE)
        settings = HuginSettingsStore(SharedPreferencesSettingsStorage(prefs))
        notificationManager = getSystemService(NotificationManager::class.java)
        recordingStore = RecordingStore(File(filesDir, "recordings"))
        ensureChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> handleStart(intent)
            ACTION_STOP -> stopSession()
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun handleStart(intent: Intent) {
        notificationManager.cancel(RECORDING_NOTIFICATION_ID)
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

        val engine = AndroidAudioCapture(this, choice.deviceId)
        val error = engine.start(object : AudioCapture.Listener {
            override fun onChunk(chunk: ByteArray) {
                try {
                    handle.writer.write(chunk)
                } catch (e: IOException) {
                    mainHandler.post { if (capturing) failAndStop("Ошибка записи: " + e.message) }
                    return
                }
                VoiceSessionBus.update {
                    it.copy(chunksCaptured = it.chunksCaptured + 1, bytesCaptured = it.bytesCaptured + chunk.size)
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
            failAndStop(error)
            return
        }
        capture = engine
        capturing = true
        VoiceSessionBus.update {
            VoiceSessionState(
                running = true,
                trigger = trigger,
                inputDeviceName = deviceName,
                chunksCaptured = 0,
                bytesCaptured = 0,
                error = null,
                lastRecording = null,
            )
        }
        runCatching {
            notificationManager.notify(
                NOTIFICATION_ID,
                buildNotification("Триггер: " + trigger.displayName + " · вход: " + deviceName),
            )
        }
    }

    private fun stopSession() {
        capturing = false
        capture?.stop()
        capture = null
        val saved = finishRecording()
        publishStopped(error = null, saved = saved)
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (saved != null) notifyRecordingSaved(saved)
        stopSelf()
    }

    private fun failAndStop(message: String) {
        capturing = false
        capture?.stop()
        capture = null
        val saved = finishRecording()
        publishStopped(error = message, saved = saved)
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (saved != null) notifyRecordingSaved(saved)
        stopSelf()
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

    private fun publishStopped(error: String?, saved: SavedRecording?) {
        VoiceSessionBus.update { state ->
            state.copy(
                running = false,
                trigger = null,
                inputDeviceName = null,
                chunksCaptured = 0,
                bytesCaptured = 0,
                error = error,
                lastRecording = saved ?: state.lastRecording,
            )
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
        if (VoiceSessionBus.state.value.running || saved != null) {
            publishStopped(error = null, saved = saved)
        }
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "dev.fqinglars.hugin.action.START_VOICE_SESSION"
        const val ACTION_STOP = "dev.fqinglars.hugin.action.STOP_VOICE_SESSION"
        const val EXTRA_TRIGGER = "trigger"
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
    }
}
