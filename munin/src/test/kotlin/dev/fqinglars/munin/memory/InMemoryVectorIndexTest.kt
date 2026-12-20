package dev.fqinglars.munin.memory

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class InMemoryVectorIndexTest {
    @Test
    fun `search ranks closest vector first`() {
        val index = InMemoryVectorIndex()
        index.upsert("a", floatArrayOf(1f, 0f))
        index.upsert("b", floatArrayOf(0f, 1f))

        val matches = index.search(floatArrayOf(0.9f, 0.1f), 10)

        assertEquals(listOf("a", "b"), matches.map { it.id })
        assertTrue(matches[0].score > matches[1].score)
        assertTrue(matches[0].score > 0.99)
    }

    @Test
    fun `search respects limit and handles empty index`() {
        val index = InMemoryVectorIndex()
        assertEquals(emptyList<String>(), index.search(floatArrayOf(1f, 0f), 5).map { it.id })

        index.upsert("a", floatArrayOf(1f, 0f))
        index.upsert("b", floatArrayOf(0.8f, 0.2f))
        index.upsert("c", floatArrayOf(0f, 1f))

        assertEquals(1, index.search(floatArrayOf(1f, 0f), 1).size)
        assertEquals(emptyList<String>(), index.search(floatArrayOf(1f, 0f), 0).map { it.id })
    }

    @Test
    fun `remove drops vector from search`() {
        val index = InMemoryVectorIndex()
        index.upsert("a", floatArrayOf(1f, 0f))
        index.upsert("b", floatArrayOf(0f, 1f))

        index.remove("a")

        assertEquals(listOf("b"), index.search(floatArrayOf(1f, 0f), 10).map { it.id })
        index.remove("missing")
    }

    @Test
    fun `rejects dimension mismatch`() {
        val index = InMemoryVectorIndex()
        index.upsert("a", floatArrayOf(1f, 0f))

        assertThrows(IllegalArgumentException::class.java) { index.upsert("b", floatArrayOf(1f, 0f, 0f)) }
        assertThrows(IllegalArgumentException::class.java) { index.search(floatArrayOf(1f, 0f, 0f), 5) }
        assertThrows(IllegalArgumentException::class.java) { index.upsert("c", floatArrayOf()) }
    }

    @Test
    fun `zero vector scores zero`() {
        val index = InMemoryVectorIndex()
        index.upsert("a", floatArrayOf(0f, 0f))

        val matches = index.search(floatArrayOf(1f, 0f), 5)

        assertEquals(0.0, matches.single().score, 1e-9)
    }
}
