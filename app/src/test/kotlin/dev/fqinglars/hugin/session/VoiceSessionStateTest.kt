package dev.fqinglars.hugin.session

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class VoiceSessionStateTest {
    @Test
    fun `triggers have human-readable display names`() {
        assertEquals("кнопка в приложении", VoiceTrigger.IN_APP_BUTTON.displayName)
        assertEquals("плитка", VoiceTrigger.QUICK_SETTINGS_TILE.displayName)
        assertEquals("кнопка гарнитуры", VoiceTrigger.HEADSET_BUTTON.displayName)
    }
}
