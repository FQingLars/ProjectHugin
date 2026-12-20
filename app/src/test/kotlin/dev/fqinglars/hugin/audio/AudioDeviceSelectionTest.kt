package dev.fqinglars.hugin.audio

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class AudioDeviceSelectionTest {
    private val devices = listOf(
        AudioDeviceOption(id = 1, name = "Встроенный микрофон", typeLabel = "Встроенный микрофон", isBuiltIn = true),
        AudioDeviceOption(id = 2, name = "CMF Headphone Pro", typeLabel = "Bluetooth-гарнитура (SCO)", isBluetooth = true),
    )

    @Test
    fun `connected preference is kept`() {
        assertEquals(2, AudioDeviceSelection.effectiveId(2, devices))
        assertEquals(2, AudioDeviceSelection.reconcile(2, devices))
    }

    @Test
    fun `disconnected preference falls back to auto`() {
        assertNull(AudioDeviceSelection.effectiveId(42, devices))
        assertNull(AudioDeviceSelection.reconcile(42, devices))
    }

    @Test
    fun `auto stays auto`() {
        assertNull(AudioDeviceSelection.effectiveId(null, devices))
        assertNull(AudioDeviceSelection.reconcile(null, devices))
    }
}
