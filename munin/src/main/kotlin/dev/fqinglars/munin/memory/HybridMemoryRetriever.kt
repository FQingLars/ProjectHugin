package dev.fqinglars.munin.memory

import dev.fqinglars.munin.model.MemoryQuery
import dev.fqinglars.munin.model.ScoredMemory
import dev.fqinglars.munin.port.EmbeddingProvider
import dev.fqinglars.munin.port.EpisodicStore
import dev.fqinglars.munin.port.MemoryRetriever
import dev.fqinglars.munin.port.VectorIndex

class HybridMemoryRetriever(
    private val episodicStore: EpisodicStore,
    private val vectorIndex: VectorIndex,
    private val embeddingProvider: EmbeddingProvider,
    private val vectorWeight: Double = 0.65,
    private val keywordWeight: Double = 0.25,
    private val importanceWeight: Double = 0.1,
    private val feedbackWeight: Double = 0.05,
) : MemoryRetriever {
    override fun retrieve(query: MemoryQuery): List<ScoredMemory> {
        val items = episodicStore.list()
        if (items.isEmpty()) return emptyList()

        val queryTokens = TextTokenizer.tokenize(query.text).toSet()
        if (queryTokens.isEmpty()) {
            return items.take(query.limit).map { ScoredMemory(it, it.importance) }
        }

        val queryVector = embeddingProvider.embed(query.text)
        val vectorScores = if (queryVector.isEmpty()) {
            emptyMap()
        } else {
            vectorIndex.search(queryVector, items.size).associate { it.id to it.score }
        }

        return items.mapNotNull { item ->
            val itemTokens = TextTokenizer.tokenize(item.content + " " + item.tags.joinToString(" ")).toSet()
            val keywordScore = if (itemTokens.isEmpty()) 0.0 else queryTokens.count { it in itemTokens }.toDouble() / queryTokens.size
            val vectorScore = (vectorScores[item.id] ?: 0.0).coerceIn(0.0, 1.0)
            if (keywordScore == 0.0 && vectorScore == 0.0) return@mapNotNull null
            val score = vectorWeight * vectorScore +
                keywordWeight * keywordScore +
                importanceWeight * item.importance +
                feedbackWeight * item.feedbackScore.coerceIn(-1.0, 1.0)
            ScoredMemory(item, score)
        }.sortedWith(compareByDescending<ScoredMemory> { it.score }.thenBy { it.item.id })
            .take(query.limit)
    }
}
