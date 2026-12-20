package dev.fqinglars.hugin

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import dev.fqinglars.hugin.audio.AndroidAudioOutput
import dev.fqinglars.hugin.audio.AudioOutput
import dev.fqinglars.hugin.audio.PcmTone
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import dev.fqinglars.hugin.audio.AndroidAudioDeviceSource
import dev.fqinglars.hugin.session.VoiceSessionService
import dev.fqinglars.hugin.session.VoiceTrigger
import dev.fqinglars.hugin.settings.HuginSettingsStore
import dev.fqinglars.hugin.settings.SharedPreferencesSettingsStorage
import dev.fqinglars.hugin.ui.HuginTheme
import dev.fqinglars.hugin.ui.SettingsScreen

class MainActivity : ComponentActivity() {
    private var pendingTrigger: VoiceTrigger? = null
    private var pendingTileLaunch = false
    private var audioOutput: AndroidAudioOutput? = null

    private val audioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        val trigger = pendingTrigger
        pendingTrigger = null
        if (trigger == null) return@registerForActivityResult
        if (result[Manifest.permission.RECORD_AUDIO] == true) {
            launchSession(trigger)
        } else {
            Toast.makeText(this, "Без разрешения на микрофон захват звука невозможен", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent?.getBooleanExtra(HuginTileService.EXTRA_START_VOICE_SESSION, false) == true) {
            pendingTileLaunch = true
            intent.removeExtra(HuginTileService.EXTRA_START_VOICE_SESSION)
        }
        val prefs = getSharedPreferences(HuginSettingsStore.PREFS_NAME, Context.MODE_PRIVATE)
        val settings = HuginSettingsStore(SharedPreferencesSettingsStorage(prefs))
        val audioSource = AndroidAudioDeviceSource(applicationContext)
        setContent {
            HuginTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    SettingsScreen(
                        settings = settings,
                        audioSource = audioSource,
                        onStartSession = ::requestSessionStart,
                        onStopSession = ::stopSession,
                        onTestOutput = ::playTestTone,
                        onOpenAssistantSettings = ::openAssistantSettings,
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (pendingTileLaunch) {
            pendingTileLaunch = false
            requestSessionStart(VoiceTrigger.QUICK_SETTINGS_TILE)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(HuginTileService.EXTRA_START_VOICE_SESSION, false)) {
            intent.removeExtra(HuginTileService.EXTRA_START_VOICE_SESSION)
            requestSessionStart(VoiceTrigger.QUICK_SETTINGS_TILE)
        }
    }

    private fun requestSessionStart(trigger: VoiceTrigger) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            launchSession(trigger)
        } else {
            pendingTrigger = trigger
            audioPermissionLauncher.launch(requiredPermissions())
        }
    }

    private fun requiredPermissions(): Array<String> = arrayOf(
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.POST_NOTIFICATIONS,
        Manifest.permission.BLUETOOTH_CONNECT,
    )

    private fun launchSession(trigger: VoiceTrigger) {
        startForegroundService(VoiceSessionService.startIntent(this, trigger))
    }

    private fun stopSession() {
        startService(VoiceSessionService.stopIntent(this))
    }

    private fun playTestTone(outputDeviceId: Int?) {
        audioOutput?.stop()
        val output = AndroidAudioOutput(applicationContext, outputDeviceId)
        audioOutput = output
        val tone = PcmTone.generate(frequencyHz = 440.0, durationMs = 2000, sampleRate = 16_000, amplitude = 0.25)
        val error = output.play(tone, 16_000, object : AudioOutput.Listener {
            override fun onComplete() {
                runOnUiThread { Toast.makeText(this@MainActivity, "Воспроизведение завершено", Toast.LENGTH_SHORT).show() }
            }

            override fun onError(message: String) {
                runOnUiThread { Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show() }
            }
        })
        if (error != null) {
            Toast.makeText(this, error, Toast.LENGTH_LONG).show()
        }
    }

    override fun onDestroy() {
        audioOutput?.stop()
        audioOutput = null
        super.onDestroy()
    }

    private fun openAssistantSettings() {
        val intent = Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            runCatching {
                startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}
