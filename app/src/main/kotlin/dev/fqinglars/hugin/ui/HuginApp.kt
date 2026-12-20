package dev.fqinglars.hugin.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.fqinglars.hugin.audio.AudioDeviceSource
import dev.fqinglars.hugin.session.SessionHistory
import dev.fqinglars.hugin.session.VoiceSessionBus
import dev.fqinglars.hugin.settings.HuginSettingsStore

@Composable
fun HuginApp(
    settings: HuginSettingsStore,
    audioSource: AudioDeviceSource,
    onStartSession: () -> Unit,
    onStopSession: () -> Unit,
    onTestOutput: (Int?) -> Unit,
    onOpenAssistantSettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
) {
    val sessionState by VoiceSessionBus.state.collectAsState()
    val history by SessionHistory.entries.collectAsState()
    var showSettings by rememberSaveable { mutableStateOf(false) }

    if (showSettings) {
        BackHandler { showSettings = false }
        SettingsScreen(
            settings = settings,
            audioSource = audioSource,
            onBack = { showSettings = false },
            onTestOutput = onTestOutput,
            onOpenAssistantSettings = onOpenAssistantSettings,
            onOpenAccessibilitySettings = onOpenAccessibilitySettings,
        )
    } else {
        MainScreen(
            state = sessionState,
            history = history,
            inAppEnabled = settings.triggerSettings().isEnabled(dev.fqinglars.hugin.settings.TriggerType.IN_APP_BUTTON),
            pipelineEnabled = settings.llmSettings() != null,
            onStartSession = onStartSession,
            onStopSession = onStopSession,
            onOpenSettings = { showSettings = true },
            onDeleteHistory = { id -> SessionHistory.delete(id) },
            onClearHistory = { SessionHistory.clear() },
        )
    }
}
