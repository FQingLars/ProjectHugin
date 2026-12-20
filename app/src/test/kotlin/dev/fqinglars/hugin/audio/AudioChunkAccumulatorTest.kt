package dev.fqinglars.hugin.audio

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class AudioChunkAccumulatorTest {
    @Test
    fun `emits chunks only when full and carries remainder`() {
        val accumulator = AudioChunkAccumulator(4)

        assertEquals(emptyList<ByteArray>(), accumulator.append(byteArrayOf(1, 2, 3)))
        assertEquals(3, accumulator.bufferedBytes)

        val chunks = accumulator.append(byteArrayOf(4, 5))
        assertEquals(1, chunks.size)
        assertEquals(listOf<Byte>(1, 2, 3, 4), chunks[0].toList())
        assertEquals(1, accumulator.bufferedBytes)

        val next = accumulator.append(byteArrayOf(6, 7, 8))
        assertEquals(1, next.size)
        assertEquals(listOf<Byte>(5, 6, 7, 8), next[0].toList())
        assertEquals(0, accumulator.bufferedBytes)
    }

    @Test
    fun `large append yields multiple chunks`() {
        val accumulator = AudioChunkAccumulator(3)

        val chunks = accumulator.append(byteArrayOf(1, 2, 3, 4, 5, 6, 7))

        assertEquals(2, chunks.size)
        assertEquals(listOf<Byte>(1, 2, 3), chunks[0].toList())
        assertEquals(listOf<Byte>(4, 5, 6), chunks[1].toList())
        assertEquals(1, accumulator.bufferedBytes)
    }

    @Test
    fun `single byte appends accumulate correctly`() {
        val accumulator = AudioChunkAccumulator(2)
        val emitted = mutableListOf<List<Byte>>()
        for (value in 1..5) {
            accumulator.append(byteArrayOf(value.toByte())).forEach { emitted.add(it.toList()) }
        }

        assertEquals(listOf(listOf<Byte>(1, 2), listOf<Byte>(3, 4)), emitted)
        assertEquals(1, accumulator.bufferedBytes)
    }

    @Test
    fun `rejects invalid configuration and ranges`() {
        assertThrows(IllegalArgumentException::class.java) { AudioChunkAccumulator(0) }
        val accumulator = AudioChunkAccumulator(4)
        assertThrows(IllegalArgumentException::class.java) { accumulator.append(byteArrayOf(1), offset = 1, length = 1) }
        assertThrows(IllegalArgumentException::class.java) { accumulator.append(byteArrayOf(1), offset = -1, length = 1) }
    }
}
