package dev.fqinglars.hugin.settings

import dev.fqinglars.munin.model.PersonaProfile
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PersonalizationTest {
    @Test
    fun `updates only edited preferences and preserves other Munin data`() {
        val original = Personalization(name = "Ларс", language = "Русский")
        val current = PersonaProfile(
            facts = mapOf("name" to "Ларс", "language" to "English", "city" to "Минск"),
            lists = mapOf("topics" to listOf("Android")),
            rules = listOf("Уточнять сроки"),
        )
        val draft = original.copy(name = "  ", responseStyle = " Коротко, на ты ")
        val updated = draft.applyChanges(original, current)

        assertEquals(
            mapOf("language" to "English", "city" to "Минск", "response_style" to "Коротко, на ты"),
            updated.facts,
        )
        assertEquals(current.lists, updated.lists)
        assertEquals(current.rules, updated.rules)
        assertEquals(Personalization(language = "English", responseStyle = "Коротко, на ты"), Personalization.from(updated))
    }
}
