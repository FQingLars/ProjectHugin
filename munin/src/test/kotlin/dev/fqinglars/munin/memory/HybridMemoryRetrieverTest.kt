package dev.fqinglars.munin.memory

import dev.fqinglars.munin.FakeClock
import dev.fqinglars.munin.KeywordEmbeddingProvider
import dev.fqinglars.munin.memoryOf
import dev.fqinglars.munin.model.MemoryQuery
import dev.fqinglars.munin.port.EmbeddingProvider
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class HybridMemoryRetrieverTest {
    private val t0 = Instant.parse("2026-01-01T00:00:00Z")
    private val embedder = KeywordEmbeddingProvider(listOf("квантование", "arxiv", "рецепт"))
    private val store = InMemoryEpisodicStore()
    private val index = InMemoryVectorIndex()
    private val retriever = HybridMemoryRetriever(store, index, embedder)

    private fun add(id: String, content: String, createdAt: Instant, importance: Double = 0.5, feedback: Double = 0.0, withVector: Boolean = true) {
        store.save(memoryOf(id, content, createdAt = createdAt, importance = importance, feedbackScore = feedback))
        if (withVector) index.upsert(id, embedder.embed(content))
    }

    @Test
    fun `relevant memory ranks first and unrelated are excluded`() {
        add("quant", "Статья про квантование нейросетей", t0)
        add("arxiv", "Новые статьи arxiv", t0.plusSeconds(10))
        add("recipe", "Рецепт борща", t0.plusSeconds(20))

        val result = retriever.retrieve(MemoryQuery("квантование", 5))

        assertEquals(listOf("quant"), result.map { it.item.id })
    }

    @Test
    fun `limit is respected`() {
        add("a", "квантование раз", t0)
        add("b", "квантование два", t0.plusSeconds(1))

        val result = retriever.retrieve(MemoryQuery("квантование", 1))

        assertEquals(1, result.size)
    }

    @Test
    fun `blank query returns newest memories`() {
        add("old", "первое", t0)
        add("new", "второе", t0.plusSeconds(10))

        val result = retriever.retrieve(MemoryQuery("   ", 5))

        assertEquals(listOf("new", "old"), result.map { it.item.id })
    }

    @Test
    fun `keyword match works without a stored vector`() {
        add("kw", "Рецепт борща", t0, withVector = false)

        val result = retriever.retrieve(MemoryQuery("рецепт", 5))

        assertEquals(listOf("kw"), result.map { it.item.id })
    }

    @Test
    fun `vector-only semantic match is included`() {
        val semantic = object : EmbeddingProvider {
            override fun embed(text: String): FloatArray {
                val lower = text.lowercase()
                return when {
                    "машина" in lower || "авто" in lower -> floatArrayOf(1f, 0f)
                    else -> floatArrayOf(0f, 1f)
                }
            }
        }
        val semanticStore = InMemoryEpisodicStore()
        val semanticIndex = InMemoryVectorIndex()
        val semanticRetriever = HybridMemoryRetriever(semanticStore, semanticIndex, semantic)
        val item = memoryOf("car", "Купить авто", createdAt = t0)
        semanticStore.save(item)
        semanticIndex.upsert("car", semantic.embed(item.content))

        val result = semanticRetriever.retrieve(MemoryQuery("машина", 5))

        assertEquals(listOf("car"), result.map { it.item.id })
        assertTrue(result.single().score > 0.0)
    }

    @Test
    fun `no matches returns empty`() {
        add("quant", "Статья про квантование", t0)

        assertTrue(retriever.retrieve(MemoryQuery("погода на завтра", 5)).isEmpty())
    }

    @Test
    fun `equal relevance prefers higher importance`() {
        add("low", "квантование", t0, importance = 0.1)
        add("high", "квантование", t0, importance = 1.0)

        val result = retriever.retrieve(MemoryQuery("квантование", 5))

        assertEquals(listOf("high", "low"), result.map { it.item.id })
    }

    @Test
    fun `empty store returns empty`() {
        assertTrue(retriever.retrieve(MemoryQuery("квантование", 5)).isEmpty())
    }
}
