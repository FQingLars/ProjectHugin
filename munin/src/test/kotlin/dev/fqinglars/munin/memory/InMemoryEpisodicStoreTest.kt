package dev.fqinglars.munin.memory

import dev.fqinglars.munin.memoryOf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class InMemoryEpisodicStoreTest {
    private val t0 = Instant.parse("2026-01-01T00:00:00Z")

    @Test
    fun `save get delete roundtrip`() {
        val store = InMemoryEpisodicStore()
        val item = memoryOf("a", "first", createdAt = t0)

        store.save(item)

        assertEquals(item, store.get("a"))
        assertTrue(store.delete("a"))
        assertNull(store.get("a"))
        assertFalse(store.delete("a"))
        assertNull(store.get("missing"))
    }

    @Test
    fun `list returns newest first and respects limit`() {
        val store = InMemoryEpisodicStore()
        store.save(memoryOf("old", "old", createdAt = t0))
        store.save(memoryOf("new", "new", createdAt = t0.plusSeconds(60)))
        store.save(memoryOf("mid", "mid", createdAt = t0.plusSeconds(30)))

        assertEquals(listOf("new", "mid", "old"), store.list().map { it.id })
        assertEquals(listOf("new", "mid"), store.list(2).map { it.id })
        assertEquals(emptyList<String>(), store.list(0).map { it.id })
    }

    @Test
    fun `save with same id overwrites`() {
        val store = InMemoryEpisodicStore()
        store.save(memoryOf("a", "first", createdAt = t0))
        store.save(memoryOf("a", "second", createdAt = t0))

        assertEquals("second", store.get("a")?.content)
        assertEquals(1, store.list().size)
    }
}
