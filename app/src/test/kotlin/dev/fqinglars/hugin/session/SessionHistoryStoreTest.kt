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
    fun `multi-turn entries roundtrip and replace same id`() {
        val file = tempFile()
        val store = SessionHistoryStore(file)
        val first = SessionHistoryEntry(
            id = "multi",
            startedAtMs = 1000L,
            turns = listOf(SessionTurn("первый вопрос", "первый ответ")),
        )
        store.add(first)
        val updated = first.copy(
            finishedAtMs = 3000L,
            turns = first.turns + SessionTurn("второй вопрос", "второй ответ"),
        )
        store.add(updated)

        val reloaded = SessionHistoryStore(file).load().single()
        assertEquals(listOf("multi"), listOf(reloaded.id))
        assertEquals(2, reloaded.turns.size)
        assertEquals("второй вопрос", reloaded.turns[1].transcript)
        assertEquals("второй ответ", reloaded.turns[1].assistantText)
        assertEquals(updated.turns, reloaded.allTurns())
    }

    @Test
    fun `legacy text entries are exposed as a single turn and recording-only entries are dropped`() {
        val file = tempFile()
        val store = SessionHistoryStore(file)
        store.add(entry("legacy", transcript = "старый вопрос", answer = "старый ответ"))
        val loaded = store.load().single()
        assertEquals(listOf(SessionTurn("старый вопрос", "старый ответ")), loaded.allTurns())

        file.writeText(
            """[{"id":"wav-only","startedAtMs":1,"recordingFileName":"a.wav","recordingDurationMs":100}]""",
        )
        assertTrue(SessionHistoryStore(file).load().isEmpty())
    }

    @Test
    fun `ignore empty entries and support delete clear and max entries`() {
        val file = tempFile()
        val store = SessionHistoryStore(file, 2)
        store.add(SessionHistoryEntry(id = "empty", startedAtMs = 1L))
        assertTrue(store.load().isEmpty())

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
