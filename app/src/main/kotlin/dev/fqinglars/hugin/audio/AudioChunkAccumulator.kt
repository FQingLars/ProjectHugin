package dev.fqinglars.hugin.audio

class AudioChunkAccumulator(private val chunkBytes: Int) {
    private var buffer = ByteArray(chunkBytes)
    private var filled = 0

    init {
        require(chunkBytes > 0) { "chunkBytes must be positive" }
    }

    val bufferedBytes: Int
        get() = filled

    fun append(source: ByteArray, offset: Int = 0, length: Int = source.size - offset): List<ByteArray> {
        require(offset >= 0 && length >= 0 && offset + length <= source.size) { "Invalid source range" }
        val chunks = ArrayList<ByteArray>()
        var position = offset
        var remaining = length
        while (remaining > 0) {
            val take = minOf(remaining, chunkBytes - filled)
            System.arraycopy(source, position, buffer, filled, take)
            filled += take
            position += take
            remaining -= take
            if (filled == chunkBytes) {
                chunks.add(buffer)
                buffer = ByteArray(chunkBytes)
                filled = 0
            }
        }
        return chunks
    }
}
