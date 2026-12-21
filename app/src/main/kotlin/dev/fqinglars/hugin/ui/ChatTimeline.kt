package dev.fqinglars.hugin.ui

import dev.fqinglars.hugin.session.SessionHistoryEntry
import dev.fqinglars.hugin.session.SessionTurn
import dev.fqinglars.hugin.session.VoiceSessionState

data class ChatMessage(
    val fromUser: Boolean,
    val text: String,
    val pending: Boolean = false,
)

object ChatTimeline {
    fun build(
        entry: SessionHistoryEntry?,
        state: VoiceSessionState,
        live: Boolean,
    ): List<ChatMessage> {
        val turns = entry?.allTurns().orEmpty().toMutableList()
        if (live) {
            val transcript = state.transcript?.trim().orEmpty()
            val answer = state.assistantText?.trim()?.takeIf { it.isNotEmpty() }
            if (transcript.isNotEmpty()) {
                val last = turns.lastOrNull()
                val persisted = last != null &&
                    last.transcript.trim() == transcript &&
                    answer != null &&
                    last.assistantText?.trim() == answer
                if (!persisted) {
                    if (last != null && last.transcript.trim() == transcript && last.assistantText.isNullOrBlank()) {
                        turns[turns.lastIndex] = last.copy(assistantText = answer)
                    } else {
                        turns += SessionTurn(transcript = transcript, assistantText = answer)
                    }
                }
            }
        }
        val messages = ArrayList<ChatMessage>()
        turns.forEach { turn ->
            val question = turn.transcript.trim()
            if (question.isNotEmpty()) {
                messages += ChatMessage(fromUser = true, text = question)
            }
            val answer = turn.assistantText?.trim().orEmpty()
            if (answer.isNotEmpty()) {
                messages += ChatMessage(fromUser = false, text = answer)
            }
        }
        if (live) {
            state.partialTranscript?.trim()?.takeIf { it.isNotEmpty() }?.let { partial ->
                messages += ChatMessage(fromUser = true, text = partial, pending = true)
            }
        }
        return messages
    }
}
