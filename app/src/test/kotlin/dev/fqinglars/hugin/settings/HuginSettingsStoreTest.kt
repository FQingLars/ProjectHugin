package dev.fqinglars.hugin.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HuginSettingsStoreTest {
    private class InMemorySettingsStorage : SettingsStorage {
        private val strings = mutableMapOf<String, Set<String>>()
        private val ints = mutableMapOf<String, Int>()

        override fun getStringSet(key: String): Set<String>? = strings[key]

        override fun putStringSet(key: String, values: Set<String>) {
            strings[key] = values.toSet()
        }

        override fun getInt(key: String): Int? = ints[key]

        override fun putInt(key: String, value: Int?) {
            if (value == null) ints.remove(key) else ints[key] = value
        }
    }

    private val storage = InMemorySettingsStorage()
    private val store = HuginSettingsStore(storage)

    @Test
    fun `defaults enable only in-app trigger and auto audio devices`() {
        assertEquals(setOf(TriggerType.IN_APP_BUTTON), store.triggerSettings().enabled)
        assertNull(store.preferredInputDeviceId())
        assertNull(store.preferredOutputDeviceId())
    }

    @Test
    fun `trigger toggles persist across store instances`() {
        store.toggleTrigger(TriggerType.QUICK_SETTINGS_TILE, true)
        store.toggleTrigger(TriggerType.HEADSET_BUTTON, true)

        val reloaded = HuginSettingsStore(storage)
        assertEquals(
            setOf(TriggerType.IN_APP_BUTTON, TriggerType.QUICK_SETTINGS_TILE, TriggerType.HEADSET_BUTTON),
            reloaded.triggerSettings().enabled,
        )

        reloaded.toggleTrigger(TriggerType.IN_APP_BUTTON, false)
        assertEquals(
            setOf(TriggerType.QUICK_SETTINGS_TILE, TriggerType.HEADSET_BUTTON),
            HuginSettingsStore(storage).triggerSettings().enabled,
        )
    }

    @Test
    fun `cannot disable the last enabled trigger`() {
        assertThrows(IllegalArgumentException::class.java) {
            store.toggleTrigger(TriggerType.IN_APP_BUTTON, false)
        }
        assertTrue(store.triggerSettings().isEnabled(TriggerType.IN_APP_BUTTON))
        assertEquals(setOf(TriggerType.IN_APP_BUTTON), HuginSettingsStore(storage).triggerSettings().enabled)
    }

    @Test
    fun `unknown or empty stored trigger names fall back to default`() {
        storage.putStringSet("triggers", setOf("unknown"))
        assertEquals(TriggerSettings.DEFAULT, store.triggerSettings())

        storage.putStringSet("triggers", emptySet())
        assertEquals(TriggerSettings.DEFAULT, store.triggerSettings())

        storage.putStringSet("triggers", setOf("quick_settings_tile", "unknown"))
        assertEquals(TriggerSettings(setOf(TriggerType.QUICK_SETTINGS_TILE)), store.triggerSettings())
    }

    @Test
    fun `preferred input and output device ids persist and can be cleared`() {
        store.setPreferredInputDeviceId(11)
        store.setPreferredOutputDeviceId(22)

        val reloaded = HuginSettingsStore(storage)
        assertEquals(11, reloaded.preferredInputDeviceId())
        assertEquals(22, reloaded.preferredOutputDeviceId())

        reloaded.setPreferredInputDeviceId(null)
        reloaded.setPreferredOutputDeviceId(null)
        assertNull(reloaded.preferredInputDeviceId())
        assertNull(reloaded.preferredOutputDeviceId())
        assertNull(storage.getInt("preferred_input_device_id"))
        assertNull(storage.getInt("preferred_output_device_id"))
    }

    @Test
    fun `saving settings replaces the enabled set`() {
        store.saveTriggerSettings(TriggerSettings(setOf(TriggerType.QUICK_SETTINGS_TILE)))
        assertEquals(setOf(TriggerType.QUICK_SETTINGS_TILE), store.triggerSettings().enabled)

        assertThrows(IllegalArgumentException::class.java) { TriggerSettings(emptySet()) }
    }
}
