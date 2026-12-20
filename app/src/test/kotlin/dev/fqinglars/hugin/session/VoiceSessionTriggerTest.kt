package dev.fqinglars.hugin.session

import dev.fqinglars.hugin.settings.TriggerSettings
import dev.fqinglars.hugin.settings.TriggerType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class VoiceSessionTriggerTest {
    @Test
    fun `trigger names round-trip through intent extras`() {
        VoiceTrigger.entries.forEach { trigger ->
            assertEquals(trigger, VoiceTrigger.fromName(trigger.name))
        }
        assertNull(VoiceTrigger.fromName(null))
        assertNull(VoiceTrigger.fromName("UNKNOWN"))
    }

    @Test
    fun `trigger gate allows only enabled triggers`() {
        val settings = TriggerSettings(setOf(TriggerType.IN_APP_BUTTON, TriggerType.QUICK_SETTINGS_TILE))

        assertTrue(TriggerGate.allows(VoiceTrigger.IN_APP_BUTTON, settings))
        assertTrue(TriggerGate.allows(VoiceTrigger.QUICK_SETTINGS_TILE, settings))
        assertFalse(TriggerGate.allows(VoiceTrigger.HEADSET_BUTTON, settings))
    }
}
