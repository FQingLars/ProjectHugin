package dev.fqinglars.hugin.agent

import dev.fqinglars.munin.memory.SystemClock
import dev.fqinglars.munin.memory.UuidIdGenerator
import dev.fqinglars.munin.model.MemoryItem
import dev.fqinglars.munin.model.MemoryKind
import dev.fqinglars.munin.port.Clock
import dev.fqinglars.munin.port.EmbeddingProvider
import dev.fqinglars.munin.port.EpisodicStore
import dev.fqinglars.munin.port.IdGenerator
import dev.fqinglars.munin.port.VectorIndex

class MuninAgentMemory(
    private val episodicStore: EpisodicStore,
    private val vectorIndex: VectorIndex? = null,
    private val embeddingProvider: EmbeddingProvider? = null,
    private val clock: Clock = SystemClock,
    private val idGenerator: IdGenerator = UuidIdGenerator,
) : AgentMemoryRecorder {
    override suspend fun rememberExchange(sessionId: String, userText: String, assistantText: String) {
        val content = "Пользователь: " + userText + "\nHugin: " + assistantText
        val item = MemoryItem(
            id = idGenerator.next(),
            kind = MemoryKind.EPISODE,
            content = content,
            metadata = mapOf("sessionId" to sessionId),
            tags = setOf("conversation"),
            importance = 0.5,
            createdAt = clock.now(),
        )
        episodicStore.save(item)
        if (vectorIndex != null && embeddingProvider != null) {
            val vector = embeddingProvider.embed(content)
            if (vector.isNotEmpty()) vectorIndex.upsert(item.id, vector)
        }
    }
}
