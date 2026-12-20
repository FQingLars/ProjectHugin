package dev.fqinglars.hugin.audio

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.Instant

class WavFileWriterTest {
    @TempDir
    lateinit var tempDir: File

    private fun readIntLe(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

    private fun readShortLe(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    @Test
    fun `writes valid pcm wav header and payload`() {
        val file = File(tempDir, "test.wav")
        val writer = WavFileWriter(file)
        writer.write(byteArrayOf(1, 2, 3, 4))
        writer.write(byteArrayOf(5, 6, 7, 8))
        assertEquals(8L, writer.dataBytes)
        writer.close()

        val bytes = file.readBytes()
        assertEquals(44 + 8, bytes.size)
        assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
        assertEquals(36 + 8, readIntLe(bytes, 4))
        assertEquals("WAVE", String(bytes, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(bytes, 12, 4, Charsets.US_ASCII))
        assertEquals(16, readIntLe(bytes, 16))
        assertEquals(1, readShortLe(bytes, 20))
        assertEquals(1, readShortLe(bytes, 22))
        assertEquals(16_000, readIntLe(bytes, 24))
        assertEquals(32_000, readIntLe(bytes, 28))
        assertEquals(2, readShortLe(bytes, 32))
        assertEquals(16, readShortLe(bytes, 34))
        assertEquals("data", String(bytes, 36, 4, Charsets.US_ASCII))
        assertEquals(8, readIntLe(bytes, 40))
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8), bytes.copyOfRange(44, 52))
    }

    @Test
    fun `updates header size on close and computes duration`() {
        val file = File(tempDir, "duration.wav")
        val writer = WavFileWriter(file)
        writer.write(ByteArray(32_000))
        assertEquals(1000L, writer.durationMs)

        writer.close()

        val bytes = file.readBytes()
        assertEquals(44 + 32_000, bytes.size)
        assertEquals(36 + 32_000, readIntLe(bytes, 4))
        assertEquals(32_000, readIntLe(bytes, 40))
        assertEquals(1000L, writer.durationMs)
    }

    @Test
    fun `empty recording produces valid header with zero data`() {
        val file = File(tempDir, "empty.wav")
        val writer = WavFileWriter(file)
        writer.close()

        val bytes = file.readBytes()
        assertEquals(44, bytes.size)
        assertEquals(36, readIntLe(bytes, 4))
        assertEquals(0, readIntLe(bytes, 40))
        assertEquals(0L, writer.durationMs)
    }

    @Test
    fun `double close is idempotent and write after close fails`() {
        val file = File(tempDir, "twice.wav")
        val writer = WavFileWriter(file)
        writer.write(byteArrayOf(1, 2))
        writer.close()
        writer.close()
        assertEquals(46L, file.length())
        assertThrows(IllegalStateException::class.java) { writer.write(byteArrayOf(3, 4)) }
    }

    @Test
    fun `recording store creates unique wav files for the same instant`() {
        val directory = File(tempDir, "recordings")
        val store = RecordingStore(directory)
        val instant = Instant.parse("2026-12-20T20:00:00Z")

        val first = store.startRecording(instant)
        val second = store.startRecording(instant)
        try {
            assertTrue(directory.isDirectory)
            assertNotEquals(first.file.name, second.file.name)
            assertTrue(first.file.name.startsWith("hugin-"))
            assertTrue(first.file.name.endsWith(".wav"))
            first.writer.write(byteArrayOf(1, 2, 3, 4))
        } finally {
            first.close()
            second.close()
        }
        assertEquals(44 + 4, first.file.length())
        assertEquals(44, second.file.length())
    }
}
