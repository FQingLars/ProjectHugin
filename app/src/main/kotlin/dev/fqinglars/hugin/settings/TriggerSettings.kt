package dev.fqinglars.hugin.settings

enum class TriggerType(val storageKey: String) {
    IN_APP_BUTTON("in_app_button"),
    QUICK_SETTINGS_TILE("quick_settings_tile"),
    HEADSET_BUTTON("headset_button"),
}

data class TriggerSettings(val enabled: Set<TriggerType> = setOf(TriggerType.IN_APP_BUTTON)) {
    init {
        require(enabled.isNotEmpty()) { "At least one trigger must be enabled" }
    }

    fun isEnabled(type: TriggerType): Boolean = type in enabled

    fun withToggle(type: TriggerType, enabled: Boolean): TriggerSettings {
        val next = if (enabled) this.enabled + type else this.enabled - type
        require(next.isNotEmpty()) { "At least one trigger must be enabled" }
        return copy(enabled = next)
    }

    companion object {
        val DEFAULT = TriggerSettings()

        fun fromStorage(values: Set<String>?): TriggerSettings {
            val parsed = values.orEmpty()
                .mapNotNull { key -> TriggerType.entries.firstOrNull { it.storageKey == key } }
                .toSet()
            return if (parsed.isEmpty()) DEFAULT else TriggerSettings(parsed)
        }

        fun toStorage(settings: TriggerSettings): Set<String> = settings.enabled.map { it.storageKey }.toSet()
    }
}
