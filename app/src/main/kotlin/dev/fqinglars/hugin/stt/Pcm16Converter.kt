package dev.fqinglars.hugin.stt

object Pcm16Converter {
    fun toFloatArray(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset): FloatArray {
        val count = length / 2
        if (count <= 0) return FloatArray(0)
        val result = FloatArray(count)
        var index = offset
        for (i in 0 until count) {
            val low = bytes[index].toInt() and 0xFF
            val high = bytes[index + 1].toInt()
            val sample = (low or (high shl 8)).toShort()
            result[i] = sample / 32768f
            index += 2
        }
        return result
    }
}
