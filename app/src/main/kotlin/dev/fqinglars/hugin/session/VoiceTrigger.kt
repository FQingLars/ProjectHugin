package dev.fqinglars.hugin.session

import dev.fqinglars.hugin.settings.TriggerSettings
import dev.fqinglars.hugin.settings.TriggerType

enum class VoiceTrigger(val setting: TriggerType, val displayName: String) {
    IN_APP_BUTTON(TriggerType.IN_APP_BUTTON, "кнопка в приложении"),
    QUICK_SETTINGS_TILE(TriggerType.QUICK_SETTINGS_TILE, "плитка"),
    HEADSET_BUTTON(TriggerType.HEADSET_BUTTON, "кнопка гарнитуры");

    companion object {
        fun fromName(name: String?): VoiceTrigger? = entries.firstOrNull { it.name == name }
    }
}

object TriggerGate {
    fun allows(trigger: VoiceTrigger, settings: TriggerSettings): Boolean = settings.isEnabled(trigger.setting)
}
