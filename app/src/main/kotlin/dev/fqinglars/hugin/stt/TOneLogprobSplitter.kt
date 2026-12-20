package dev.fqinglars.hugin.stt

import kotlin.math.exp

data class TOnePhrase(
    val frames: List<FloatArray>,
    val startFrame: Int,
    val endFrame: Int,
)

class TOneLogprobSplitter(
    private val silenceThreshold: Float = 0.9f,
    private val minSilenceFrames: Int = 20,
    private val speechExpand: Int = 3,
    private val maxPhraseFrames: Int = 2000,
) {
    private val past = ArrayList<FloatArray>()
    private var offset = 0

    fun push(frames: List<FloatArray>, isLast: Boolean = false): List<TOnePhrase> {
        val combined = ArrayList<FloatArray>(past.size + frames.size)
        combined.addAll(past)
        combined.addAll(frames)
        val count = combined.size
        if (count == 0) return emptyList()
        val speech = BooleanArray(count) { index ->
            val frame = combined[index]
            val silenceProbability = exp(frame[frame.size - 2].toDouble()) + exp(frame[frame.size - 1].toDouble())
            silenceProbability <= silenceThreshold
        }

        val phrases = ArrayList<TOnePhrase>()
        var dropUntil = 0
        var scan = 0
        while (scan < count) {
            while (scan < count && !speech[scan]) scan++
            if (scan >= count) {
                dropUntil = count
                break
            }
            val speechStart = scan
            var lastSpeechEnd = scan
            var cursor = scan
            var longSilenceStart = -1
            var longSilenceEnd = -1
            while (cursor < count) {
                if (speech[cursor]) {
                    cursor++
                    lastSpeechEnd = cursor
                    continue
                }
                var end = cursor
                while (end < count && !speech[end]) end++
                if (end - cursor >= minSilenceFrames) {
                    longSilenceStart = cursor
                    longSilenceEnd = end
                    break
                }
                cursor = end
            }
            if (longSilenceEnd > 0) {
                emitPhrases(phrases, combined, speechStart, lastSpeechEnd)
                dropUntil = longSilenceEnd
                scan = longSilenceEnd
            } else if (isLast) {
                emitPhrases(phrases, combined, speechStart, lastSpeechEnd)
                dropUntil = count
                break
            } else {
                dropUntil = speechStart
                break
            }
        }

        val remaining = ArrayList<FloatArray>(count - dropUntil)
        for (i in dropUntil until count) remaining.add(combined[i])
        offset += dropUntil
        past.clear()
        past.addAll(remaining)
        return phrases
    }

    private fun emitPhrases(output: MutableList<TOnePhrase>, combined: List<FloatArray>, start: Int, end: Int) {
        var cursor = start
        while (end - cursor > maxPhraseFrames) {
            emitPhrase(output, combined, cursor, cursor + maxPhraseFrames)
            cursor += maxPhraseFrames
        }
        emitPhrase(output, combined, cursor, end)
    }

    private fun emitPhrase(output: MutableList<TOnePhrase>, combined: List<FloatArray>, start: Int, end: Int) {
        if (end <= start) return
        val from = maxOf(0, start - speechExpand)
        val to = minOf(combined.size, end + speechExpand)
        if (to <= from) return
        output.add(
            TOnePhrase(
                frames = combined.subList(from, to).toList(),
                startFrame = start + offset,
                endFrame = end + offset,
            ),
        )
    }
}
