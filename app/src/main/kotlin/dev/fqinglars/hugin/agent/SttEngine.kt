package dev.fqinglars.hugin.agent

import kotlinx.coroutines.flow.Flow

data class SttConfig(
    val sampleRate: Int = 16_000,
    val language: String? = null,
)

sealed interface SttEvent {
    data class Partial(val text: String) : SttEvent
    data class Final(val text: String) : SttEvent
    data class Error(val message: String) : SttEvent
}

/**
 * Streaming speech-to-text engine. Consumes PCM16 mono chunks (e.g. 300 ms frames)
 * and emits partial/final transcripts plus errors.
 */
interface SttEngine {
    fun transcribe(audio: Flow<ByteArray>, config: SttConfig = SttConfig()): Flow<SttEvent>
}
