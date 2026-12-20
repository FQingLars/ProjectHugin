package dev.fqinglars.munin

import dev.fqinglars.munin.model.ConversationTurn
import dev.fqinglars.munin.model.MemoryItem
import dev.fqinglars.munin.model.MemoryKind
import dev.fqinglars.munin.port.Clock
import dev.fqinglars.munin.port.EmbeddingProvider
import java.time.Duration
import java.time.Instant

class FakeClock(var current: Instant = Instant.parse("2026-01-01T00:00:00Z")) : Clock {
    override fun now(): Instant = current

    fun advance(duration: Duration) {
        current = current.plus(duration)
    }
}

class KeywordEmbeddingProvider(private val vocabulary: List<String>) : EmbeddingProvider {
    override fun embed(text: String): FloatArray {
        val lower = text.lowercase()
        return FloatArray(vocabulary.size) { index -> if (lower.contains(vocabulary[index].lowercase())) 1f else 0f }
    }
}

fun memoryOf(
    id: String,
    content: String,
    createdAt: Instant = Instant.parse("2026-01-01T00:00:00Z"),
    kind: MemoryKind = MemoryKind.EPISODE,
    tags: Set<String> = emptySet(),
    importance: Double = 0.5,
    feedbackScore: Double = 0.0,
) = MemoryItem(
    id = id,
    kind = kind,
    content = content,
    tags = tags,
    importance = importance,
    feedbackScore = feedbackScore,
    createdAt = createdAt,
)

fun userTurn(text: String, at: Instant) = ConversationTurn(dev.fqinglars.munin.model.TurnRole.USER, text, at)
fun assistantTurn(text: String, at: Instant) = ConversationTurn(dev.fqinglars.munin.model.TurnRole.ASSISTANT, text, at)
