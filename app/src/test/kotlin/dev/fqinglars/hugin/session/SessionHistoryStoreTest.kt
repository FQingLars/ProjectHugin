package dev.fqinglars.hugin.session

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files

class SessionHistoryStoreTest {
    private fun tempFile(): File {
        val dir = Files.createTempDirectory("hugin-history").toFile()
        return File(dir, "history.json")
    }

    private fun entry(id: String, transcript: String = "привет", answer: String = "ответ") =
        SessionHistoryEntry(
            id = id,
            startedAtMs = 1000L,
            finishedAtMs = 2000L,
            trigger = "IN_APP_BUTTON",
            transcript = transcript,
            assistantText = answer,
            recordingFileName = "hugin.wav",
            recordingDurationMs = 1200L,
            inputDeviceName = "Авто",
        )

    @Test
    fun `entries persist newest first and survive reload`() {
        val file = tempFile()
        val store = SessionHistoryStore(file)
        store.add(entry("one", transcript = "первый", answer = "1"))
        store.add(entry("two", transcript = "второй", answer = "2"))

        val entries = SessionHistoryStore(file).load()
        assertEquals(listOf("two", "one"), entries.map { it.id })
        assertEquals("второй", entries.first().transcript)
    }

    @Test
    fun `replace same id and ignore empty entries`() {
        val file = tempFile()
        val store = SessionHistoryStore(file)
        store.add(entry("same", transcript = "old"))
        store.add(entry("same", transcript = "new"))
        assertEquals(listOf("same"), store.load().map { it.id })
        assertEquals("new", store.load().single().transcript)

        val empty = SessionHistoryEntry(id = "empty", startedAtMs = 1L)
        store.add(empty)
        assertEquals(listOf("same"), store.load().map { it.id })
    }

    @Test
    fun `delete clear and max entries work`() {
        val file = tempFile()
        val store = SessionHistoryStore(file, 2)
        store.add(entry("1"))
        store.add(entry("2"))
        store.add(entry("3"))
        assertEquals(listOf("3", "2"), store.load().map { it.id })

        store.delete("2")
        assertEquals(listOf("3"), store.load().map { it.id })
        assertEquals(emptyList<SessionHistoryEntry>(), store.clear())
        assertTrue(SessionHistoryStore(file).load().isEmpty())
    }

    @Test
    fun `malformed history file is treated as empty`() {
        val file = tempFile()
        val store = SessionHistoryStore(file)
        file.writeText("broken")
        assertTrue(store.load().isEmpty())
        assertEquals(listOf("fresh"), store.add(entry("fresh")).map { it.id })
    }
}
