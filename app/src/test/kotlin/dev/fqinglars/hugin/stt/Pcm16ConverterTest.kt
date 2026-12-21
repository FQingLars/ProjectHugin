package dev.fqinglars.hugin.stt

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class Pcm16ConverterTest {
    @Test
    fun `converts little endian pcm16 samples to normalized floats`() {
        val bytes = byteArrayOf(
            0x00, 0x00,
            0xFF.toByte(), 0x7F,
            0x00, 0x80.toByte(),
        )

        val samples = Pcm16Converter.toFloatArray(bytes)

        assertEquals(3, samples.size)
        assertEquals(0f, samples[0])
        assertEquals(1f, samples[1], 0.0001f)
        assertEquals(-1f, samples[2])
    }

    @Test
    fun `ignores trailing incomplete sample and empty input`() {
        val samples = Pcm16Converter.toFloatArray(byteArrayOf(0x00, 0x00, 0x7F))
        assertEquals(1, samples.size)
        assertEquals(0, Pcm16Converter.toFloatArray(ByteArray(0)).size)
    }
}
