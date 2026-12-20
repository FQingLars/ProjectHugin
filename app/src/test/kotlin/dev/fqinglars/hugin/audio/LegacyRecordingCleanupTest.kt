package dev.fqinglars.hugin.audio

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files

class LegacyRecordingCleanupTest {
    @Test
    fun `deletes legacy recordings directory recursively`() {
        val root = Files.createTempDirectory("hugin-recordings").toFile()
        val dir = File(root, "recordings")
        dir.mkdirs()
        File(dir, "a.wav").writeBytes(ByteArray(16))
        File(dir, "nested").mkdirs()
        File(File(dir, "nested"), "b.wav").writeBytes(ByteArray(8))

        assertTrue(LegacyRecordingCleanup.deleteRecordingsDirectory(dir))
        assertFalse(dir.exists())

        assertFalse(LegacyRecordingCleanup.deleteRecordingsDirectory(dir))
    }
}
