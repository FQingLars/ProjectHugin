package dev.fqinglars.hugin.audio

object AudioDeviceDeduplicator {
    fun dedupe(devices: List<AudioDeviceOption>): List<AudioDeviceOption> {
        val seen = HashSet<String>()
        return devices.filter { seen.add(key(it)) }
    }

    fun key(device: AudioDeviceOption): String {
        val normalizedName = device.name.trim().lowercase()
        if (device.isBuiltIn) return "builtin|" + device.typeLabel.lowercase()
        return listOf(
            normalizedName,
            device.typeLabel.trim().lowercase(),
            device.isBluetooth.toString(),
            device.isBluetoothSco.toString(),
        ).joinToString("|")
    }
}
