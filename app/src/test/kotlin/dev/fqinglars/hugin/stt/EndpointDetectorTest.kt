package dev.fqinglars.hugin.stt

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EndpointDetectorTest {
    private fun chunk(sample: Short, samples: Int = 100): ByteArray =
        ByteArray(samples * 2).also { bytes ->
            for (i in 0 until samples) {
                bytes[i * 2] = (sample.toInt() and 0xFF).toByte()
                bytes[i * 2 + 1] = ((sample.toInt() shr 8) and 0xFF).toByte()
            }
        }

    @Test
    fun `defaults are tuned for longer natural pauses`() {
        val config = EndpointConfig()
        assertEquals(2_500L, config.silenceDurationMs)
        assertEquals(60_000L, config.maxSpeechMs)
        assertEquals(2, config.speechStartChunks)
    }

    @Test
    fun `silence after speech triggers endpoint`() {
        val detector = EndpointDetector(
            EndpointConfig(
                minSpeechRms = 250.0,
                speechStartChunks = 1,
                silenceDurationMs = 600,
                maxSpeechMs = 10_000,
            ),
        )
        val speech = chunk(1000)
        val silence = chunk(0)

        assertTrue(detector.onChunk(speech, 300) is EndpointSignal.SpeechStarted)
        assertNull(detector.onChunk(speech, 300))
        assertNull(detector.onChunk(silence, 300))
        val signal = detector.onChunk(silence, 300)
        assertTrue(signal is EndpointSignal.EndpointReached)
        assertEquals("silence", (signal as EndpointSignal.EndpointReached).reason)
        assertNull(detector.onChunk(silence, 300))
    }

    @Test
    fun `single noisy chunk does not start speech by default`() {
        val detector = EndpointDetector(EndpointConfig(minSpeechRms = 250.0))
        val speech = chunk(2000)
        val silence = chunk(0)
        assertNull(detector.onChunk(speech, 300))
        assertNull(detector.onChunk(silence, 300))
        // Two consecutive speech chunks are required to enter speech state.
        assertNull(detector.onChunk(speech, 300))
        assertTrue(detector.onChunk(speech, 300) is EndpointSignal.SpeechStarted)
    }

    @Test
    fun `no speech timeout fires after initial silence`() {
        val detector = EndpointDetector(EndpointConfig(minSpeechRms = 250.0, initialSilenceTimeoutMs = 900))
        val silence = chunk(0)
        assertNull(detector.onChunk(silence, 300))
        assertNull(detector.onChunk(silence, 300))
        val signal = detector.onChunk(silence, 300)
        assertTrue(signal is EndpointSignal.EndpointReached)
        assertEquals("no_speech", (signal as EndpointSignal.EndpointReached).reason)
    }

    @Test
    fun `max duration ends turn`() {
        val detector = EndpointDetector(
            EndpointConfig(
                minSpeechRms = 250.0,
                speechStartChunks = 1,
                maxSpeechMs = 600,
                silenceDurationMs = 10_000,
            ),
        )
        val speech = chunk(2000)
        assertTrue(detector.onChunk(speech, 300) is EndpointSignal.SpeechStarted)
        val signal = detector.onChunk(speech, 300)
        assertTrue(signal is EndpointSignal.EndpointReached)
        assertEquals("max_duration", (signal as EndpointSignal.EndpointReached).reason)
    }
}
