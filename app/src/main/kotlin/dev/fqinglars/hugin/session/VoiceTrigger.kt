package dev.fqinglars.hugin.session

import dev.fqinglars.hugin.settings.TriggerSettings
import dev.fqinglars.hugin.settings.TriggerType

enum class VoiceTrigger(val setting: TriggerType) {
    IN_APP_BUTTON(TriggerType.IN_APP_BUTTON),
    QUICK_SETTINGS_TILE(TriggerType.QUICK_SETTINGS_TILE),
    HEADSET_BUTTON(TriggerType.HEADSET_BUTTON);

    companion object {
        fun fromName(name: String?): VoiceTrigger? = entries.firstOrNull { it.name == name }
    }
}

object TriggerGate {
    fun allows(trigger: VoiceTrigger, settings: TriggerSettings): Boolean = settings.isEnabled(trigger.setting)
}
