package dev.fqinglars.hugin.stt

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

data class EndpointConfig(
    val minSpeechRms: Double = 300.0,
    val noiseMultiplier: Double = 2.5,
    val speechStartChunks: Int = 2,
    val silenceDurationMs: Long = 2_500L,
    val initialSilenceTimeoutMs: Long = 10_000L,
    val maxSpeechMs: Long = 60_000L,
) {
    init {
        require(speechStartChunks >= 1) { "speechStartChunks must be at least 1" }
        require(silenceDurationMs > 0) { "silenceDurationMs must be positive" }
        require(initialSilenceTimeoutMs > 0) { "initialSilenceTimeoutMs must be positive" }
        require(maxSpeechMs > 0) { "maxSpeechMs must be positive" }
    }
}

sealed interface EndpointSignal {
    data object SpeechStarted : EndpointSignal
    data class EndpointReached(val reason: String) : EndpointSignal
}

class EndpointDetector(private val config: EndpointConfig = EndpointConfig()) {
    private var elapsedMs = 0L
    private var speechMs = 0L
    private var silenceMs = 0L
    private var speechStarted = false
    private var speechCandidateChunks = 0
    private var finished = false
    private var noiseFloor = 0.0

    fun onChunk(pcm16: ByteArray, durationMs: Long = 300L): EndpointSignal? {
        if (finished) return null
        val rms = rms(pcm16)
        elapsedMs += durationMs
        val threshold = maxOf(config.minSpeechRms, noiseFloor * config.noiseMultiplier)
        val isSpeech = rms > threshold

        if (!speechStarted) {
            if (isSpeech) {
                speechCandidateChunks++
                if (speechCandidateChunks >= config.speechStartChunks) {
                    speechStarted = true
                    speechMs = durationMs * speechCandidateChunks
                    silenceMs = 0L
                    if (speechMs >= config.maxSpeechMs) {
                        finished = true
                        return EndpointSignal.EndpointReached("max_duration")
                    }
                    return EndpointSignal.SpeechStarted
                }
            } else {
                speechCandidateChunks = 0
            }
            if (!isSpeech && rms < config.minSpeechRms) {
                noiseFloor = if (noiseFloor == 0.0) rms else noiseFloor * 0.9 + rms * 0.1
            }
            if (elapsedMs >= config.initialSilenceTimeoutMs) {
                finished = true
                return EndpointSignal.EndpointReached("no_speech")
            }
            return null
        }

        speechMs += durationMs
        if (isSpeech) {
            silenceMs = 0L
        } else {
            silenceMs += durationMs
        }
        if (silenceMs >= config.silenceDurationMs) {
            finished = true
            return EndpointSignal.EndpointReached("silence")
        }
        if (speechMs >= config.maxSpeechMs) {
            finished = true
            return EndpointSignal.EndpointReached("max_duration")
        }
        return null
    }

    private fun rms(pcm16: ByteArray): Double {
        if (pcm16.size < 2) return 0.0
        val samples = pcm16.size / 2
        val buffer = ByteBuffer.wrap(pcm16).order(ByteOrder.LITTLE_ENDIAN)
        var sum = 0.0
        for (i in 0 until samples) {
            val sample = buffer.short.toInt()
            sum += sample.toDouble() * sample
        }
        return sqrt(sum / samples)
    }
}
