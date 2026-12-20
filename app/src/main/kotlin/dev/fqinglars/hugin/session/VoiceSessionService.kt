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
import dev.fqinglars.hugin.settings.HuginSettingsStore
import dev.fqinglars.hugin.settings.SharedPreferencesSettingsStorage

class VoiceSessionService : Service() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var settings: HuginSettingsStore
    private lateinit var notificationManager: NotificationManager
    private var capture: AndroidAudioCapture? = null
    private var capturing = false

    override fun onCreate() {
        super.onCreate()
        val prefs = getSharedPreferences(HuginSettingsStore.PREFS_NAME, Context.MODE_PRIVATE)
        settings = HuginSettingsStore(SharedPreferencesSettingsStorage(prefs))
        notificationManager = getSystemService(NotificationManager::class.java)
        ensureChannel()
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
        val engine = AndroidAudioCapture(this, choice.deviceId)
        val error = engine.start(object : AudioCapture.Listener {
            override fun onChunk(chunk: ByteArray) {
                VoiceSessionBus.update { it.copy(chunksCaptured = it.chunksCaptured + 1) }
            }

            override fun onError(message: String) {
                mainHandler.post { if (capturing) failAndStop(message) }
            }
        })
        if (error != null) {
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
                error = null,
            )
        }
        runCatching {
            notificationManager.notify(NOTIFICATION_ID, buildNotification("Слушаю: " + deviceName))
        }
    }

    private fun stopSession() {
        capturing = false
        capture?.stop()
        capture = null
        VoiceSessionBus.reset()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun failAndStop(message: String) {
        capturing = false
        capture?.stop()
        capture = null
        VoiceSessionBus.reset(error = message)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun enterForeground(text: String) {
        startForeground(
            NOTIFICATION_ID,
            buildNotification(text),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
        )
    }

    private fun ensureChannel() {
        if (notificationManager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(CHANNEL_ID, "Голосовая сессия", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Активная голосовая сессия Hugin"
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent(this),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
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
            .setContentIntent(contentPendingIntent)
            .addAction(stopAction)
            .build()
    }

    override fun onDestroy() {
        capturing = false
        capture?.stop()
        capture = null
        if (VoiceSessionBus.state.value.running) VoiceSessionBus.reset()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "dev.fqinglars.hugin.action.START_VOICE_SESSION"
        const val ACTION_STOP = "dev.fqinglars.hugin.action.STOP_VOICE_SESSION"
        const val EXTRA_TRIGGER = "trigger"
        const val NOTIFICATION_ID = 1001
        const val CHANNEL_ID = "hugin_voice_session"

        fun startIntent(context: Context, trigger: VoiceTrigger): Intent =
            Intent(context, VoiceSessionService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_TRIGGER, trigger.name)

        fun stopIntent(context: Context): Intent =
            Intent(context, VoiceSessionService::class.java).setAction(ACTION_STOP)
    }
}
