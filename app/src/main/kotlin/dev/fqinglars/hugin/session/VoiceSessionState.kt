package dev.fqinglars.hugin.session

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class VoiceSessionPhase(val label: String) {
    IDLE("Ожидание"),
    LISTENING("Слушаю"),
    THINKING("Думаю"),
    SPEAKING("Говорю"),
    FOLLOW_UP("Жду продолжения"),
}

object VoiceSessionTransitions {
    fun canTransition(from: VoiceSessionPhase, to: VoiceSessionPhase): Boolean {
        if (from == to) return true
        if (to == VoiceSessionPhase.IDLE) return true
        return when (from) {
            VoiceSessionPhase.IDLE -> to == VoiceSessionPhase.LISTENING
            VoiceSessionPhase.LISTENING -> to == VoiceSessionPhase.THINKING
            VoiceSessionPhase.THINKING -> to == VoiceSessionPhase.SPEAKING || to == VoiceSessionPhase.LISTENING
            VoiceSessionPhase.SPEAKING -> to == VoiceSessionPhase.FOLLOW_UP || to == VoiceSessionPhase.LISTENING
            VoiceSessionPhase.FOLLOW_UP -> to == VoiceSessionPhase.LISTENING || to == VoiceSessionPhase.THINKING
        }
    }

    fun requireTransition(from: VoiceSessionPhase, to: VoiceSessionPhase) {
        require(canTransition(from, to)) { "Invalid session phase transition: " + from + " -> " + to }
    }
}

data class VoiceSessionState(
    val phase: VoiceSessionPhase = VoiceSessionPhase.IDLE,
    val sessionId: String? = null,
    val trigger: VoiceTrigger? = null,
    val inputDeviceName: String? = null,
    val chunksCaptured: Long = 0,
    val bytesCaptured: Long = 0,
    val error: String? = null,
    val partialTranscript: String? = null,
    val transcript: String? = null,
    val assistantText: String? = null,
    val activeToolName: String? = null,
    val turnIndex: Int = 0,
) {
    val running: Boolean
        get() = phase != VoiceSessionPhase.IDLE
}

class VoiceSessionStateMachine {
    private val lock = Any()
    private val mutableState = MutableStateFlow(VoiceSessionState())
    val state: StateFlow<VoiceSessionState> = mutableState.asStateFlow()

    fun start(
        trigger: VoiceTrigger,
        inputDeviceName: String,
        sessionId: String? = null,
    ): VoiceSessionState = synchronized(lock) {
        val current = mutableState.value
        require(current.phase == VoiceSessionPhase.IDLE) { "Session is already running" }
        VoiceSessionTransitions.requireTransition(current.phase, VoiceSessionPhase.LISTENING)
        val updated = VoiceSessionState(
            phase = VoiceSessionPhase.LISTENING,
            sessionId = sessionId?.trim()?.takeIf { it.isNotEmpty() },
            trigger = trigger,
            inputDeviceName = inputDeviceName,
        )
        mutableState.value = updated
        updated
    }

    fun transitionTo(phase: VoiceSessionPhase): VoiceSessionState = synchronized(lock) {
        val current = mutableState.value
        VoiceSessionTransitions.requireTransition(current.phase, phase)
        val updated = if (phase == VoiceSessionPhase.IDLE) {
            current.copy(
                phase = VoiceSessionPhase.IDLE,
                trigger = null,
                inputDeviceName = null,
                chunksCaptured = 0,
                bytesCaptured = 0,
                activeToolName = null,
            )
        } else {
            current.copy(phase = phase, error = null)
        }
        mutableState.value = updated
        updated
    }

    fun updateProgress(chunksDelta: Long = 1, bytesDelta: Long = 0): VoiceSessionState = synchronized(lock) {
        require(chunksDelta >= 0 && bytesDelta >= 0) { "Progress deltas must not be negative" }
        val current = mutableState.value
        if (current.phase == VoiceSessionPhase.IDLE) return current
        val updated = current.copy(
            chunksCaptured = current.chunksCaptured + chunksDelta,
            bytesCaptured = current.bytesCaptured + bytesDelta,
        )
        mutableState.value = updated
        updated
    }

    fun finish(error: String? = null): VoiceSessionState = synchronized(lock) {
        val current = mutableState.value
        val updated = current.copy(
            phase = VoiceSessionPhase.IDLE,
            sessionId = null,
            trigger = null,
            inputDeviceName = null,
            chunksCaptured = 0,
            bytesCaptured = 0,
            error = error,
            partialTranscript = null,
            activeToolName = null,
        )
        mutableState.value = updated
        updated
    }

    fun clearTurn(nextTurnIndex: Int? = null): VoiceSessionState = synchronized(lock) {
        val current = mutableState.value
        if (current.phase == VoiceSessionPhase.IDLE) return current
        val updated = current.copy(
            partialTranscript = null,
            transcript = null,
            assistantText = null,
            activeToolName = null,
            turnIndex = nextTurnIndex ?: current.turnIndex,
        )
        mutableState.value = updated
        updated
    }

    fun updatePartialTranscript(text: String?): VoiceSessionState = synchronized(lock) {
        val current = mutableState.value
        if (current.phase == VoiceSessionPhase.IDLE) return current
        val updated = current.copy(partialTranscript = text?.takeIf { it.isNotBlank() })
        mutableState.value = updated
        updated
    }

    fun updateTranscript(text: String): VoiceSessionState = synchronized(lock) {
        val current = mutableState.value
        val updated = current.copy(transcript = text, partialTranscript = null)
        mutableState.value = updated
        updated
    }

    fun updateAssistantText(text: String): VoiceSessionState = synchronized(lock) {
        val current = mutableState.value
        val updated = current.copy(assistantText = text.takeIf { it.isNotBlank() })
        mutableState.value = updated
        updated
    }

    fun updateActiveTool(sessionId: String, name: String?): VoiceSessionState = synchronized(lock) {
        val current = mutableState.value
        if (!current.running || current.sessionId != sessionId) return current
        val updated = current.copy(activeToolName = name)
        mutableState.value = updated
        updated
    }

    fun abort(): VoiceSessionState = finish(error = null)

    fun reset(error: String? = null): VoiceSessionState = finish(error = error)
}

object VoiceSessionBus {
    private val machine = VoiceSessionStateMachine()
    val state: StateFlow<VoiceSessionState> = machine.state

    fun start(
        trigger: VoiceTrigger,
        inputDeviceName: String,
        sessionId: String? = null,
    ): VoiceSessionState = machine.start(trigger, inputDeviceName, sessionId)

    fun transitionTo(phase: VoiceSessionPhase): VoiceSessionState = machine.transitionTo(phase)

    fun updateProgress(chunksDelta: Long = 1, bytesDelta: Long = 0): VoiceSessionState =
        machine.updateProgress(chunksDelta, bytesDelta)

    fun finish(error: String? = null): VoiceSessionState = machine.finish(error)

    fun reset(error: String? = null): VoiceSessionState = machine.reset(error)

    fun clearTurn(nextTurnIndex: Int): VoiceSessionState = machine.clearTurn(nextTurnIndex)

    fun abort(): VoiceSessionState = machine.abort()

    fun updatePartialTranscript(text: String?): VoiceSessionState = machine.updatePartialTranscript(text)

    fun updateTranscript(text: String): VoiceSessionState = machine.updateTranscript(text)

    fun updateAssistantText(text: String): VoiceSessionState = machine.updateAssistantText(text)

    fun updateActiveTool(sessionId: String, name: String?): VoiceSessionState =
        machine.updateActiveTool(sessionId, name)
}
