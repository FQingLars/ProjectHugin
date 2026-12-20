package dev.fqinglars.hugin.audio

import android.media.AudioDeviceInfo

object AudioDeviceMapper {
    fun fromInfo(device: AudioDeviceInfo): AudioDeviceOption =
        describe(device.id, device.type, device.productName?.toString())

    fun describe(id: Int, type: Int, productName: String?): AudioDeviceOption {
        val typeLabel = typeLabel(type)
        val builtIn = isBuiltIn(type)
        val product = productName?.trim().orEmpty()
        val name = if (builtIn || product.isEmpty() || product.equals("null", ignoreCase = true)) typeLabel else product
        return AudioDeviceOption(
            id = id,
            name = name,
            typeLabel = typeLabel,
            isBuiltIn = builtIn,
            isBluetooth = isBluetooth(type),
            isBluetoothSco = type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        )
    }

    fun typeLabel(type: Int): String = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Встроенный микрофон"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Динамик"
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Телефонная трубка"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Проводная гарнитура"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Проводные наушники"
        AudioDeviceInfo.TYPE_USB_HEADSET -> "USB-гарнитура"
        AudioDeviceInfo.TYPE_USB_DEVICE -> "USB-аудио"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth-гарнитура (SCO)"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth-наушники (A2DP)"
        AudioDeviceInfo.TYPE_BLE_HEADSET -> "Bluetooth LE гарнитура"
        AudioDeviceInfo.TYPE_BLE_SPEAKER -> "Bluetooth LE динамик"
        AudioDeviceInfo.TYPE_BLE_BROADCAST -> "Bluetooth LE трансляция"
        AudioDeviceInfo.TYPE_HDMI -> "HDMI"
        AudioDeviceInfo.TYPE_LINE_ANALOG -> "Линейный вход"
        AudioDeviceInfo.TYPE_AUX_LINE -> "AUX"
        else -> "Аудиоустройство"
    }

    private fun isBuiltIn(type: Int): Boolean =
        type == AudioDeviceInfo.TYPE_BUILTIN_MIC ||
            type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER ||
            type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE

    private fun isBluetooth(type: Int): Boolean =
        type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
            type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
            type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
            type == AudioDeviceInfo.TYPE_BLE_BROADCAST
}
