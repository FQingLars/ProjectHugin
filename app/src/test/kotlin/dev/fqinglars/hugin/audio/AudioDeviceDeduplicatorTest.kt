package dev.fqinglars.hugin.audio

import android.media.AudioDeviceInfo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class AudioDeviceDeduplicatorTest {
    @Test
    fun `collapses duplicate entries with different ids`() {
        val devices = listOf(
            AudioDeviceMapper.describe(1, AudioDeviceInfo.TYPE_BUILTIN_MIC, "Mic"),
            AudioDeviceMapper.describe(2, AudioDeviceInfo.TYPE_BUILTIN_MIC, "Mic"),
            AudioDeviceMapper.describe(5, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, "A069"),
            AudioDeviceMapper.describe(6, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, "A069"),
            AudioDeviceMapper.describe(9, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, null),
        )

        val deduped = AudioDeviceDeduplicator.dedupe(devices)

        assertEquals(listOf(1, 5, 9), deduped.map { it.id })
    }

    @Test
    fun `keeps distinct devices of the same type with different names`() {
        val devices = listOf(
            AudioDeviceMapper.describe(1, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Headphones A"),
            AudioDeviceMapper.describe(2, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Headphones B"),
            AudioDeviceMapper.describe(3, 10_000, "USB DAC A"),
            AudioDeviceMapper.describe(4, 10_001, "USB DAC B"),
        )

        val deduped = AudioDeviceDeduplicator.dedupe(devices)

        assertEquals(listOf(1, 2, 3, 4), deduped.map { it.id })
    }
}
