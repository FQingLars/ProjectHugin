package dev.fqinglars.hugin.ui

import dev.fqinglars.hugin.session.SessionHistoryEntry
import dev.fqinglars.hugin.session.SessionTurn
import dev.fqinglars.hugin.session.VoiceSessionPhase
import dev.fqinglars.hugin.session.VoiceSessionState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ChatTimelineTest {
    private val entry = SessionHistoryEntry(
        id = "s1",
        startedAtMs = 1000L,
        turns = listOf(
            SessionTurn("привет", "здравствуйте"),
            SessionTurn("как дела", "всё хорошо"),
        ),
    )

    @Test
    fun `renders historical turns as user and assistant messages`() {
        val messages = ChatTimeline.build(entry, VoiceSessionState(), live = false)

        assertEquals(
            listOf(
                ChatMessage(fromUser = true, text = "привет"),
                ChatMessage(fromUser = false, text = "здравствуйте"),
                ChatMessage(fromUser = true, text = "как дела"),
                ChatMessage(fromUser = false, text = "всё хорошо"),
            ),
            messages,
        )
    }

    @Test
    fun `does not duplicate a turn already persisted in history`() {
        val state = VoiceSessionState(
            phase = VoiceSessionPhase.THINKING,
            transcript = "как дела",
            assistantText = "всё хорошо",
            turnIndex = 1,
        )

        val messages = ChatTimeline.build(entry, state, live = true)

        assertEquals(4, messages.size)
        assertEquals(ChatMessage(fromUser = false, text = "всё хорошо"), messages.last())
    }

    @Test
    fun `repeated question in live session becomes a separate turn`() {
        val state = VoiceSessionState(
            phase = VoiceSessionPhase.THINKING,
            transcript = "как дела",
            assistantText = "всё хорошо",
            turnIndex = 2,
        )

        val messages = ChatTimeline.build(entry, state, live = true)

        assertEquals(6, messages.size)
        assertEquals(ChatMessage(fromUser = true, text = "как дела"), messages[4])
        assertEquals(ChatMessage(fromUser = false, text = "всё хорошо"), messages[5])
    }

    @Test
    fun `appends live transcript and partial recognition`() {
        val state = VoiceSessionState(
            phase = VoiceSessionPhase.LISTENING,
            transcript = "новый вопрос",
            assistantText = null,
            turnIndex = 2,
        )
        val messages = ChatTimeline.build(entry, state, live = true)
        assertEquals(5, messages.size)
        assertEquals(ChatMessage(fromUser = true, text = "новый вопрос"), messages[4])

        val partial = VoiceSessionState(
            phase = VoiceSessionPhase.LISTENING,
            partialTranscript = "распознаётся",
        )
        val partialMessages = ChatTimeline.build(entry, partial, live = true)
        assertEquals(ChatMessage(fromUser = true, text = "распознаётся", pending = true), partialMessages.last())
    }
}
