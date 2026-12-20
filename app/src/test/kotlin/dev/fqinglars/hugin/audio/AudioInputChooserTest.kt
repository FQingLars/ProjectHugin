package dev.fqinglars.hugin.audio

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AudioInputChooserTest {
    private val inputs = listOf(
        AudioDeviceOption(id = 1, name = "Встроенный микрофон", typeLabel = "Встроенный микрофон", isBuiltIn = true),
        AudioDeviceOption(
            id = 2,
            name = "CMF Headphone Pro",
            typeLabel = "Bluetooth-гарнитура (SCO)",
            isBluetooth = true,
            isBluetoothSco = true,
        ),
    )

    @Test
    fun `preferred connected device is selected`() {
        val choice = AudioInputChooser.choose(2, inputs)

        assertEquals(2, choice.deviceId)
        assertTrue(choice.isBluetoothSco)
    }

    @Test
    fun `auto or disconnected preference falls back to system default`() {
        val auto = AudioInputChooser.choose(null, inputs)
        assertNull(auto.deviceId)
        assertFalse(auto.isBluetoothSco)

        val disconnected = AudioInputChooser.choose(42, inputs)
        assertNull(disconnected.deviceId)
        assertFalse(disconnected.isBluetoothSco)
    }

    @Test
    fun `non sco device is not marked as bluetooth sco`() {
        val choice = AudioInputChooser.choose(1, inputs)

        assertEquals(1, choice.deviceId)
        assertFalse(choice.isBluetoothSco)
    }
}
