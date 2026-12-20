package dev.fqinglars.munin.memory

import dev.fqinglars.munin.FakeClock
import dev.fqinglars.munin.userTurn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

class InMemoryWorkingContextStoreTest {
    private val clock = FakeClock()
    private val store = InMemoryWorkingContextStore(clock, ttl = Duration.ofMinutes(15), maxTurns = 3)

    @Test
    fun `append and recent keep order and respect limit`() {
        store.append("s1", userTurn("one", clock.now()))
        store.append("s1", userTurn("two", clock.now()))
        store.append("s1", userTurn("three", clock.now()))

        assertEquals(listOf("one", "two", "three"), store.recent("s1").map { it.text })
        assertEquals(listOf("two", "three"), store.recent("s1", 2).map { it.text })
        assertEquals(emptyList<String>(), store.recent("s1", 0).map { it.text })
        assertEquals(emptyList<String>(), store.recent("unknown").map { it.text })
    }

    @Test
    fun `maxTurns trims the oldest turns`() {
        store.append("s1", userTurn("one", clock.now()))
        store.append("s1", userTurn("two", clock.now()))
        store.append("s1", userTurn("three", clock.now()))
        store.append("s1", userTurn("four", clock.now()))

        assertEquals(listOf("two", "three", "four"), store.recent("s1").map { it.text })
    }

    @Test
    fun `session expires after ttl of inactivity`() {
        store.append("s1", userTurn("hello", clock.now()))
        clock.advance(Duration.ofMinutes(14))
        assertEquals(1, store.recent("s1").size)

        clock.advance(Duration.ofMinutes(1))
        assertTrue(store.recent("s1").isEmpty())

        store.append("s1", userTurn("новое приветствие", clock.now()))
        assertEquals(listOf("новое приветствие"), store.recent("s1").map { it.text })
    }

    @Test
    fun `sessions are isolated and clear only removes one`() {
        store.append("s1", userTurn("first", clock.now()))
        store.append("s2", userTurn("second", clock.now()))

        store.clear("s1")

        assertTrue(store.recent("s1").isEmpty())
        assertEquals(listOf("second"), store.recent("s2").map { it.text })
    }
}
