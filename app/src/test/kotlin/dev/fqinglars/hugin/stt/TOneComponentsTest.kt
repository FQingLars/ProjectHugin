package dev.fqinglars.hugin.stt

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TOneComponentsTest {
    private fun pcm(vararg samples: Int): ByteArray {
        val bytes = ByteArray(samples.size * 2)
        samples.forEachIndexed { index, value ->
            bytes[index * 2] = (value and 0xFF).toByte()
            bytes[index * 2 + 1] = ((value shr 8) and 0xFF).toByte()
        }
        return bytes
    }

    @Test
    fun `downsampler averages sample pairs across chunk boundaries`() {
        val downsampler = Pcm16To8kDownsampler()
        val bytes = pcm(100, 201, -100, 0, 1000)
        val first = downsampler.feed(bytes, 0, 5)
        val second = downsampler.feed(bytes, 5, bytes.size - 5)
        val tail = downsampler.flush()
        val output = first.toList() + second.toList() + tail.toList()
        assertEquals(listOf(150, -50, 1000), output)
        assertTrue(downsampler.flush().isEmpty())
    }

    @Test
    fun `greedy ctc decoder collapses repeats and drops blank`() {
        fun frame(token: Int) = FloatArray(TOneCtcDecoder.CLASS_COUNT) { if (it == token) 1f else 0f }
        val frames = listOf(
            frame(0), // а
            frame(0),
            frame(34), // blank
            frame(1), // б
            frame(33), // space
            frame(2), // в
            frame(2),
            frame(34),
        )
        assertEquals("аб в", TOneCtcDecoder.greedyDecode(frames))
        assertEquals("", TOneCtcDecoder.greedyDecode(emptyList()))
    }

    private fun speechFrame() = FloatArray(35) { if (it == 34) -5f else -10f }
    private fun silenceFrame() = FloatArray(35) { if (it == 34) 0f else -10f }

    @Test
    fun `splitter emits phrase after a long silence and keeps trailing speech`() {
        val splitter = TOneLogprobSplitter()
        val firstSpeech = List(30) { speechFrame() }
        val silence = List(25) { silenceFrame() }
        val secondSpeech = List(30) { speechFrame() }

        val first = splitter.push(firstSpeech + silence + secondSpeech, isLast = false)
        assertEquals(1, first.size)
        assertEquals(0, first[0].startFrame)
        assertEquals(30, first[0].endFrame)

        val second = splitter.push(List(25) { silenceFrame() }, isLast = true)
        assertEquals(1, second.size)
        assertTrue(second[0].frames.isNotEmpty())
    }

    @Test
    fun `splitter does not emit unfinished speech before stream end`() {
        val splitter = TOneLogprobSplitter()
        val result = splitter.push(List(30) { speechFrame() }, isLast = false)
        assertTrue(result.isEmpty())
        val final = splitter.push(emptyList(), isLast = true)
        assertEquals(1, final.size)
    }

    @Test
    fun `splitter forces long speech into max size phrases`() {
        val splitter = TOneLogprobSplitter(maxPhraseFrames = 100)
        val phrases = splitter.push(List(250) { speechFrame() } + List(25) { silenceFrame() }, isLast = false)
        assertTrue(phrases.size >= 2)
        assertTrue(phrases.all { it.endFrame > it.startFrame })
    }
}
