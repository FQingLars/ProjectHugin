package dev.fqinglars.hugin.stt

object TOneCtcDecoder {
    const val LABELS = "абвгдеёжзийклмнопрстуфхцчшщъыьэюя "
    const val CLASS_COUNT = 35

    fun greedyDecode(frames: List<FloatArray>): String {
        if (frames.isEmpty()) return ""
        val builder = StringBuilder()
        var previous = -1
        for (frame in frames) {
            require(frame.size == CLASS_COUNT) { "Expected " + CLASS_COUNT + " classes, got " + frame.size }
            var best = 0
            for (i in 1 until frame.size) {
                if (frame[i] > frame[best]) best = i
            }
            if (best != previous) {
                if (best < LABELS.length) builder.append(LABELS[best])
                previous = best
            }
        }
        return builder.toString().trim()
    }
}
