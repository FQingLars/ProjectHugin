package dev.fqinglars.hugin.audio

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class PcmToneTest {
    @Test
    fun `length matches duration and sample rate`() {
        val pcm = PcmTone.generate(durationMs = 500, sampleRate = 16_000)
        assertEquals(8_000 * 2, pcm.size)
    }

    @Test
    fun `peak amplitude stays within expected bounds and fades at edges`() {
        val pcm = PcmTone.generate(frequencyHz = 440.0, durationMs = 200, sampleRate = 16_000, amplitude = 0.25)
        val samples = toSamples(pcm)
        val peak = samples.maxOf { abs(it.toInt()) }
        assertTrue(peak in 7000..8300, "peak was " + peak)
        assertTrue(abs(samples.first().toInt()) <= 2)
        assertTrue(abs(samples.last().toInt()) <= 10)
    }

    @Test
    fun `generated signal matches sine wave frequency`() {
        val sampleRate = 16_000
        val pcm = PcmTone.generate(frequencyHz = 440.0, durationMs = 100, sampleRate = sampleRate, amplitude = 0.5)
        val samples = toSamples(pcm)
        var zeroCrossings = 0
        for (i in 1 until samples.size) {
            if ((samples[i - 1] < 0) != (samples[i] < 0)) zeroCrossings++
        }
        val estimatedHz = zeroCrossings * sampleRate / (2.0 * samples.size)
        assertTrue(abs(estimatedHz - 440.0) < 25.0, "estimated " + estimatedHz)
        // spot-check middle sample against the ideal sine
        val idx = samples.size / 2
        val expected = (sin(2.0 * PI * 440.0 * idx / sampleRate) * 0.5 * Short.MAX_VALUE).toInt()
        assertTrue(abs(samples[idx].toInt() - expected) <= 400)
    }

    @Test
    fun `rejects invalid parameters`() {
        assertThrows(IllegalArgumentException::class.java) { PcmTone.generate(sampleRate = 0) }
        assertThrows(IllegalArgumentException::class.java) { PcmTone.generate(durationMs = 0) }
        assertThrows(IllegalArgumentException::class.java) { PcmTone.generate(frequencyHz = 8000.0, sampleRate = 16_000) }
        assertThrows(IllegalArgumentException::class.java) { PcmTone.generate(amplitude = 1.5) }
    }

    private fun toSamples(pcm: ByteArray): ShortArray =
        ShortArray(pcm.size / 2) { i ->
            ((pcm[i * 2].toInt() and 0xFF) or (pcm[i * 2 + 1].toInt() shl 8)).toShort()
        }
}
