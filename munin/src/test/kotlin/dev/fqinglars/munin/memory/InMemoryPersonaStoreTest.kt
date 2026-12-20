package dev.fqinglars.munin.memory

import dev.fqinglars.munin.FakeClock
import dev.fqinglars.munin.model.PersonaProfile
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

class InMemoryPersonaStoreTest {
    private val clock = FakeClock()

    @Test
    fun `empty profile by default`() {
        val store = InMemoryPersonaStore(clock)

        assertEquals(PersonaProfile(), store.get())
        assertTrue(store.get().isEmpty)
    }

    @Test
    fun `update increments version and stamps updatedAt`() {
        val store = InMemoryPersonaStore(clock)

        val first = store.update { it.copy(facts = it.facts + ("language" to "ru")) }
        assertEquals(1, first.version)
        assertEquals(clock.now(), first.updatedAt)
        assertEquals("ru", store.get().facts["language"])

        clock.advance(Duration.ofSeconds(5))
        val second = store.update { it.copy(rules = listOf("speak briefly")) }
        assertEquals(2, second.version)
        assertEquals(clock.now(), second.updatedAt)
        assertEquals("ru", second.facts["language"])
        assertEquals(listOf("speak briefly"), second.rules)
    }
}
