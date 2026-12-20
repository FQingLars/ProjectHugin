package dev.fqinglars.hugin.agent

class SentenceSplitter {
    private val buffer = StringBuilder()
    private val closers = setOf('"', '\'', ')', ']', '»', '”', '’')

    fun push(delta: String): List<String> {
        if (delta.isEmpty()) return emptyList()
        buffer.append(delta)
        val sentences = ArrayList<String>()
        while (true) {
            val boundary = findBoundary() ?: break
            val sentence = buffer.substring(0, boundary).trim()
            buffer.delete(0, boundary)
            if (sentence.isNotEmpty()) sentences.add(sentence)
        }
        return sentences
    }

    fun flush(): List<String> {
        val remaining = buffer.toString().trim()
        buffer.setLength(0)
        return if (remaining.isEmpty()) emptyList() else listOf(remaining)
    }

    private fun findBoundary(): Int? {
        var index = 0
        while (index < buffer.length) {
            val ch = buffer[index]
            if (ch == '\n') return index + 1
            if (ch == '.' || ch == '!' || ch == '?' || ch == '…') {
                var afterPunctuation = index + 1
                while (afterPunctuation < buffer.length && isSentencePunctuation(buffer[afterPunctuation])) {
                    afterPunctuation++
                }
                var afterClosers = afterPunctuation
                while (afterClosers < buffer.length && buffer[afterClosers] in closers) {
                    afterClosers++
                }
                if (afterClosers >= buffer.length) return null
                if (!buffer[afterClosers].isWhitespace()) {
                    index = afterPunctuation
                    continue
                }
                if (ch == '.' && isAbbreviation(index)) {
                    index = afterPunctuation
                    continue
                }
                return afterClosers
            }
            index++
        }
        return null
    }

    private fun isSentencePunctuation(ch: Char): Boolean = ch == '.' || ch == '!' || ch == '?' || ch == '…'

    private fun isAbbreviation(dotIndex: Int): Boolean {
        var start = dotIndex - 1
        while (start >= 0 && !buffer[start].isWhitespace()) start--
        val token = buffer.substring(start + 1, dotIndex).lowercase()
        return token.isNotEmpty() && token in abbreviations
    }

    companion object {
        private val abbreviations = setOf(
            "mr", "mrs", "ms", "dr", "prof", "st", "vs", "etc", "e.g", "i.e",
            "т.е", "т.д", "т.п", "г", "гг", "им", "ул", "д", "стр", "рис", "см",
        )
    }
}
