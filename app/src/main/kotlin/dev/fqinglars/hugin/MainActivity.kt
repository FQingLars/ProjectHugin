package dev.fqinglars.hugin

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import dev.fqinglars.hugin.audio.AndroidAudioDeviceSource
import dev.fqinglars.hugin.settings.HuginSettingsStore
import dev.fqinglars.hugin.settings.SharedPreferencesSettingsStorage
import dev.fqinglars.hugin.ui.HuginTheme
import dev.fqinglars.hugin.ui.SettingsScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences(HuginSettingsStore.PREFS_NAME, Context.MODE_PRIVATE)
        val settings = HuginSettingsStore(SharedPreferencesSettingsStorage(prefs))
        val audioSource = AndroidAudioDeviceSource(applicationContext)
        setContent {
            HuginTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    SettingsScreen(
                        settings = settings,
                        audioSource = audioSource,
                        onOpenAssistantSettings = ::openAssistantSettings,
                    )
                }
            }
        }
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
