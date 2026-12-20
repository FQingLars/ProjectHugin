package dev.fqinglars.hugin.audio

data class AudioDeviceOption(
    val id: Int,
    val name: String,
    val typeLabel: String,
    val isBuiltIn: Boolean = false,
    val isBluetooth: Boolean = false,
    val isBluetoothSco: Boolean = false,
)

object AudioDeviceSelection {
    fun effectiveId(preferredId: Int?, devices: List<AudioDeviceOption>): Int? =
        preferredId?.takeIf { id -> devices.any { it.id == id } }

    fun reconcile(preferredId: Int?, devices: List<AudioDeviceOption>): Int? =
        effectiveId(preferredId, devices)
}

data class AudioInputChoice(
    val deviceId: Int?,
    val isBluetoothSco: Boolean,
)

object AudioInputChooser {
    fun choose(preferredId: Int?, inputs: List<AudioDeviceOption>): AudioInputChoice {
        val id = AudioDeviceSelection.effectiveId(preferredId, inputs) ?: return AudioInputChoice(null, false)
        val device = inputs.first { it.id == id }
        return AudioInputChoice(id, device.isBluetoothSco)
    }
}
