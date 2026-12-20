package dev.fqinglars.hugin.session

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

data class SavedRecording(
    val fileName: String,
    val absolutePath: String,
    val sizeBytes: Long,
    val durationMs: Long,
) {
    val durationLabel: String
        get() = formatDuration(durationMs)
}

fun formatDuration(durationMs: Long): String {
    val safe = durationMs.coerceAtLeast(0)
    val totalSeconds = safe / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return if (minutes > 0) {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    } else {
        String.format(Locale.US, "%.1f с", safe / 1000.0)
    }
}

data class VoiceSessionState(
    val running: Boolean = false,
    val trigger: VoiceTrigger? = null,
    val inputDeviceName: String? = null,
    val chunksCaptured: Long = 0,
    val bytesCaptured: Long = 0,
    val error: String? = null,
    val lastRecording: SavedRecording? = null,
)

object VoiceSessionBus {
    private val mutableState = MutableStateFlow(VoiceSessionState())
    val state: StateFlow<VoiceSessionState> = mutableState.asStateFlow()

    fun update(transform: (VoiceSessionState) -> VoiceSessionState) {
        mutableState.value = transform(mutableState.value)
    }

    fun reset(error: String? = null) {
        mutableState.value = VoiceSessionState(error = error, lastRecording = mutableState.value.lastRecording)
    }
}
