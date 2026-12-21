package dev.fqinglars.hugin.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
    var selectedChatId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingNewChat by remember { mutableStateOf(false) }

    LaunchedEffect(sessionState.running, sessionState.sessionId) {
        if (pendingNewChat && sessionState.running) {
            val id = sessionState.sessionId
            if (id != null) {
                selectedChatId = id
                pendingNewChat = false
            }
        }
    }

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
        return
    }

    val chatId = selectedChatId
    if (chatId != null) {
        BackHandler { selectedChatId = null }
        val entry = history.firstOrNull { it.id == chatId }
        ChatScreen(
            state = sessionState,
            entry = entry,
            live = sessionState.running && sessionState.sessionId == chatId,
            onBack = { selectedChatId = null },
            onStopSession = onStopSession,
        )
        return
    }

    MainScreen(
        state = sessionState,
        history = history,
        inAppEnabled = settings.triggerSettings().isEnabled(dev.fqinglars.hugin.settings.TriggerType.IN_APP_BUTTON),
        pipelineEnabled = settings.llmSettings() != null,
        onStartSession = {
            pendingNewChat = true
            onStartSession()
        },
        onStopSession = onStopSession,
        onOpenChat = { id -> selectedChatId = id },
        onOpenActiveSession = {
            val id = sessionState.sessionId
            if (id != null) {
                selectedChatId = id
            } else {
                pendingNewChat = true
            }
        },
        onOpenSettings = { showSettings = true },
        onDeleteHistory = { id ->
            if (selectedChatId == id) selectedChatId = null
            SessionHistory.delete(id)
        },
        onClearHistory = {
            selectedChatId = null
            SessionHistory.clear()
        },
    )
}
