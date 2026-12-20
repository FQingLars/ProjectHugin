package dev.fqinglars.hugin.session

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class VoiceSessionStateTest {
    @Test
    fun `formats short and long durations`() {
        assertEquals("0.0 с", formatDuration(0))
        assertEquals("0.0 с", formatDuration(-100))
        assertEquals("1.5 с", formatDuration(1500))
        assertEquals("59.9 с", formatDuration(59_900))
        assertEquals("1:05", formatDuration(65_000))
        assertEquals("2:00", formatDuration(120_000))
    }

    @Test
    fun `saved recording exposes duration label`() {
        val saved = SavedRecording(
            fileName = "hugin-test.wav",
            absolutePath = "/tmp/hugin-test.wav",
            sizeBytes = 32_044,
            durationMs = 1000,
        )
        assertEquals("1.0 с", saved.durationLabel)
    }

    @Test
    fun `triggers have human-readable display names`() {
        assertEquals("кнопка в приложении", VoiceTrigger.IN_APP_BUTTON.displayName)
        assertEquals("плитка", VoiceTrigger.QUICK_SETTINGS_TILE.displayName)
        assertEquals("кнопка гарнитуры", VoiceTrigger.HEADSET_BUTTON.displayName)
    }
}
