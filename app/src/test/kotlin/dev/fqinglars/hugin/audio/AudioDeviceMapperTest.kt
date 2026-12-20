package dev.fqinglars.hugin.audio

import android.media.AudioDeviceInfo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AudioDeviceMapperTest {
    @Test
    fun `built-in device uses type label even when product name is present`() {
        val option = AudioDeviceMapper.describe(1, AudioDeviceInfo.TYPE_BUILTIN_MIC, "Pixel Mic")

        assertEquals("Встроенный микрофон", option.name)
        assertEquals("Встроенный микрофон", option.typeLabel)
        assertTrue(option.isBuiltIn)
        assertFalse(option.isBluetooth)
    }

    @Test
    fun `bluetooth device uses product name and is marked bluetooth`() {
        val option = AudioDeviceMapper.describe(7, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, "CMF Headphone Pro")

        assertEquals("CMF Headphone Pro", option.name)
        assertEquals("Bluetooth-гарнитура (SCO)", option.typeLabel)
        assertTrue(option.isBluetooth)
        assertTrue(option.isBluetoothSco)
        assertFalse(option.isBuiltIn)
    }

    @Test
    fun `missing product name falls back to type label`() {
        val option = AudioDeviceMapper.describe(8, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "  ")

        assertEquals("Bluetooth-наушники (A2DP)", option.name)
        assertEquals("Bluetooth-наушники (A2DP)", option.typeLabel)
    }

    @Test
    fun `unknown type has fallback label`() {
        val option = AudioDeviceMapper.describe(99, 10_000, null)

        assertEquals("Аудиоустройство", option.name)
        assertEquals("Аудиоустройство", option.typeLabel)
        assertFalse(option.isBuiltIn)
        assertFalse(option.isBluetooth)
    }

    @Test
    fun `common device types have readable labels`() {
        assertEquals("Динамик", AudioDeviceMapper.typeLabel(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
        assertEquals("Проводные наушники", AudioDeviceMapper.typeLabel(AudioDeviceInfo.TYPE_WIRED_HEADPHONES))
        assertEquals("USB-гарнитура", AudioDeviceMapper.typeLabel(AudioDeviceInfo.TYPE_USB_HEADSET))
        assertEquals("Bluetooth LE гарнитура", AudioDeviceMapper.typeLabel(AudioDeviceInfo.TYPE_BLE_HEADSET))
    }
}
