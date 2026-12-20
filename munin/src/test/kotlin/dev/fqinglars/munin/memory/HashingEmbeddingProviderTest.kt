package dev.fqinglars.munin.memory

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.sqrt

class HashingEmbeddingProviderTest {
    private val provider = HashingEmbeddingProvider(64)

    private fun cosine(a: FloatArray, b: FloatArray): Double {
        val dot = a.indices.sumOf { (a[it] * b[it]).toDouble() }
        val normA = sqrt(a.sumOf { (it * it).toDouble() })
        val normB = sqrt(b.sumOf { (it * it).toDouble() })
        return if (normA == 0.0 || normB == 0.0) 0.0 else dot / (normA * normB)
    }

    @Test
    fun `is deterministic and normalized`() {
        val a = provider.embed("Квантование нейросетей")
        val b = provider.embed("квантование нейросетей")

        assertTrue(a.contentEquals(b))
        val norm = sqrt(a.sumOf { (it * it).toDouble() })
        assertEquals(1.0, norm, 1e-5)
    }

    @Test
    fun `similar texts are closer than unrelated ones`() {
        val query = provider.embed("квантование моделей")
        val similar = provider.embed("статья про квантование нейросетей")
        val unrelated = provider.embed("рецепт борща и салата")

        assertTrue(cosine(query, similar) > cosine(query, unrelated))
    }

    @Test
    fun `empty and punctuation-only text yields zero vector`() {
        val vector = provider.embed("   ... !!! ")
        assertTrue(vector.all { it == 0f })
    }
}
