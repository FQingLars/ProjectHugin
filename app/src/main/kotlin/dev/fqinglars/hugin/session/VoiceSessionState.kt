package dev.fqinglars.hugin.session

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class VoiceSessionState(
    val running: Boolean = false,
    val trigger: VoiceTrigger? = null,
    val inputDeviceName: String? = null,
    val chunksCaptured: Long = 0,
    val error: String? = null,
)

object VoiceSessionBus {
    private val mutableState = MutableStateFlow(VoiceSessionState())
    val state: StateFlow<VoiceSessionState> = mutableState.asStateFlow()

    fun update(transform: (VoiceSessionState) -> VoiceSessionState) {
        mutableState.value = transform(mutableState.value)
    }

    fun reset(error: String? = null) {
        mutableState.value = VoiceSessionState(error = error)
    }
}
