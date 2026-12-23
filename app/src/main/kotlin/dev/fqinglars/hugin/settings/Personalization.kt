package dev.fqinglars.hugin.settings

import dev.fqinglars.munin.model.PersonaProfile

internal data class Personalization(
    val name: String = "",
    val language: String = "",
    val responseStyle: String = "",
) {
    fun applyChanges(original: Personalization, profile: PersonaProfile): PersonaProfile {
        val originalFields = original.fields()
        val facts = profile.facts.toMutableMap()
        for ((key, text) in fields()) {
            val value = text.trim()
            if (value == originalFields.getValue(key).trim()) continue
            if (value.isEmpty()) facts.remove(key) else facts[key] = value
        }
        return profile.copy(facts = facts)
    }

    private fun fields(): Map<String, String> = mapOf(
        NAME to name,
        LANGUAGE to language,
        RESPONSE_STYLE to responseStyle,
    )

    companion object {
        private const val NAME = "name"
        private const val LANGUAGE = "language"
        private const val RESPONSE_STYLE = "response_style"

        fun from(profile: PersonaProfile): Personalization = Personalization(
            name = profile.facts[NAME].orEmpty(),
            language = profile.facts[LANGUAGE].orEmpty(),
            responseStyle = profile.facts[RESPONSE_STYLE].orEmpty(),
        )
    }
}
