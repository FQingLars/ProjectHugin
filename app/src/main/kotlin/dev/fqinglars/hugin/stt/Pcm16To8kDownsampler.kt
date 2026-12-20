package dev.fqinglars.hugin.stt

class Pcm16To8kDownsampler {
    private var pendingLowByte: Int = -1
    private var pendingSample: Short? = null

    fun feed(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset): IntArray {
        val output = ArrayList<Int>()
        var index = offset
        val end = offset + length
        while (index < end) {
            val sample: Short
            if (pendingLowByte >= 0) {
                val low = pendingLowByte
                pendingLowByte = -1
                val high = bytes[index++].toInt()
                sample = ((low and 0xFF) or (high shl 8)).toShort()
            } else if (index + 1 < end) {
                val low = bytes[index].toInt() and 0xFF
                val high = bytes[index + 1].toInt()
                index += 2
                sample = (low or (high shl 8)).toShort()
            } else {
                pendingLowByte = bytes[index].toInt() and 0xFF
                break
            }
            val previous = pendingSample
            if (previous == null) {
                pendingSample = sample
            } else {
                pendingSample = null
                output.add((previous.toInt() + sample.toInt()) / 2)
            }
        }
        return output.toIntArray()
    }

    fun flush(): IntArray {
        val output = ArrayList<Int>(1)
        pendingSample?.let { output.add(it.toInt()) }
        pendingSample = null
        pendingLowByte = -1
        return output.toIntArray()
    }
}
