package dev.fqinglars.hugin.agent

data class TtsConfig(
    val sampleRate: Int = 16_000,
    val language: String? = null,
)

data class TtsAudio(
    val pcm: ByteArray,
    val sampleRate: Int,
)

interface TtsEngine {
    /** Synthesizes one sentence or phrase into PCM16 mono audio. */
    suspend fun synthesize(text: String, config: TtsConfig = TtsConfig()): TtsAudio
}
