package dev.fqinglars.hugin.audio

data class AudioDeviceOption(
    val id: Int,
    val name: String,
    val typeLabel: String,
    val isBuiltIn: Boolean = false,
    val isBluetooth: Boolean = false,
)

object AudioDeviceSelection {
    fun effectiveId(preferredId: Int?, devices: List<AudioDeviceOption>): Int? =
        preferredId?.takeIf { id -> devices.any { it.id == id } }

    fun reconcile(preferredId: Int?, devices: List<AudioDeviceOption>): Int? =
        effectiveId(preferredId, devices)
}
