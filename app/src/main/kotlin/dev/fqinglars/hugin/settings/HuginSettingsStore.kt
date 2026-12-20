package dev.fqinglars.hugin.settings

class HuginSettingsStore(private val storage: SettingsStorage) {
    fun triggerSettings(): TriggerSettings =
        TriggerSettings.fromStorage(storage.getStringSet(KEY_TRIGGERS))

    fun saveTriggerSettings(settings: TriggerSettings) {
        storage.putStringSet(KEY_TRIGGERS, TriggerSettings.toStorage(settings))
    }

    fun toggleTrigger(type: TriggerType, enabled: Boolean): TriggerSettings {
        val updated = triggerSettings().withToggle(type, enabled)
        saveTriggerSettings(updated)
        return updated
    }

    fun preferredInputDeviceId(): Int? = storage.getInt(KEY_INPUT_DEVICE)

    fun setPreferredInputDeviceId(id: Int?) {
        storage.putInt(KEY_INPUT_DEVICE, id)
    }

    fun preferredOutputDeviceId(): Int? = storage.getInt(KEY_OUTPUT_DEVICE)

    fun setPreferredOutputDeviceId(id: Int?) {
        storage.putInt(KEY_OUTPUT_DEVICE, id)
    }

    companion object {
        const val PREFS_NAME = "hugin_settings"
        private const val KEY_TRIGGERS = "triggers"
        private const val KEY_INPUT_DEVICE = "preferred_input_device_id"
        private const val KEY_OUTPUT_DEVICE = "preferred_output_device_id"
    }
}
