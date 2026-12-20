package dev.fqinglars.hugin.audio

import kotlin.math.PI
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

object PcmTone {
    fun generate(
        frequencyHz: Double = 440.0,
        durationMs: Int = 1000,
        sampleRate: Int = 16_000,
        amplitude: Double = 0.25,
    ): ByteArray {
        require(sampleRate > 0) { "sampleRate must be positive" }
        require(durationMs > 0) { "durationMs must be positive" }
        require(frequencyHz > 0.0 && frequencyHz < sampleRate / 2.0) { "frequencyHz must be in (0, sampleRate/2)" }
        require(amplitude in 0.0..1.0) { "amplitude must be in 0..1" }

        val sampleCount = (sampleRate.toLong() * durationMs / 1000L).toInt().coerceAtLeast(1)
        val fadeSamples = min(sampleRate / 100, sampleCount / 2)
        val pcm = ByteArray(sampleCount * 2)
        for (i in 0 until sampleCount) {
            val envelope = when {
                fadeSamples == 0 -> 1.0
                i < fadeSamples -> i.toDouble() / fadeSamples
                i >= sampleCount - fadeSamples -> (sampleCount - i).toDouble() / fadeSamples
                else -> 1.0
            }
            val time = i.toDouble() / sampleRate
            val value = (sin(2.0 * PI * frequencyHz * time) * amplitude * envelope * Short.MAX_VALUE)
                .roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            pcm[i * 2] = (value and 0xFF).toByte()
            pcm[i * 2 + 1] = ((value shr 8) and 0xFF).toByte()
        }
        return pcm
    }
}
