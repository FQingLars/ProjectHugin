package dev.fqinglars.hugin.tts

import java.text.Normalizer

object SupertonicTextNormalizer {
    val AVAILABLE_LANGS = setOf(
        "en", "ko", "ja", "ar", "bg", "cs", "da", "de", "el", "es", "et", "fi", "fr",
        "hi", "hr", "hu", "id", "it", "lt", "lv", "nl", "pl", "pt", "ro", "ru", "sk",
        "sl", "sv", "tr", "uk", "vi", "na",
    )

    private val replacements = mapOf(
        "–" to "-",
        "‑" to "-",
        "—" to "-",
        "_" to " ",
        "\u201c" to "\"",
        "\u201d" to "\"",
        "\u2018" to "'",
        "\u2019" to "'",
        "´" to "'",
        "`" to "'",
        "[" to " ",
        "]" to " ",
        "|" to " ",
        "/" to " ",
        "#" to " ",
        "→" to " ",
        "←" to " ",
    )

    private val specialSymbols = setOf('♥', '☆', '♡', '©', '\\')
    private val whitespace = Regex("""\s+""")
    private val paragraphBreak = Regex("""\n\s*\n+""")
    private val sentenceBreak = Regex("""(?<=[.!?])\s+""")
    private val wordBreak = Regex("""\s+""")
    private val finalPunctuation = Regex("""[.!?;:,'")\]}…。」』】〉》›»]$""")
    private val cyrillic = Regex("""[а-яёА-ЯЁ]""")

    fun preprocess(text: String, lang: String): String {
        var value = Normalizer.normalize(text, Normalizer.Form.NFKD)
        value = removeEmojis(value)
        for ((from, to) in replacements) value = value.replace(from, to)
        value = value.filterNot { it in specialSymbols }
        value = value.replace("@", " at ")
            .replace("e.g.,", "for example, ")
            .replace("i.e.,", "that is, ")
        value = value.replace(" ,", ",")
            .replace(" .", ".")
            .replace(" !", "!")
            .replace(" ?", "?")
            .replace(" ;", ";")
            .replace(" :", ":")
            .replace(" '", "'")
        while (value.contains("\"\"")) value = value.replace("\"\"", "\"")
        while (value.contains("''")) value = value.replace("''", "'")
        while (value.contains("``")) value = value.replace("``", "`")
        value = whitespace.replace(value, " ").trim()
        if (!finalPunctuation.containsMatchIn(value)) value += "."
        require(lang in AVAILABLE_LANGS) { "Invalid language: " + lang }
        return "<" + lang + ">" + value + "</" + lang + ">"
    }

    fun detectLanguage(text: String): String = if (cyrillic.containsMatchIn(text)) "ru" else "en"

    fun chunkText(text: String, maxLen: Int = 300): List<String> {
        val chunks = ArrayList<String>()
        for (paragraph in paragraphBreak.split(text.trim())) {
            val trimmedParagraph = paragraph.trim()
            if (trimmedParagraph.isEmpty()) continue
            var current = StringBuilder()
            for (sentence in sentenceBreak.split(trimmedParagraph)) {
                val trimmedSentence = sentence.trim()
                if (trimmedSentence.isEmpty()) continue
                if (current.length + trimmedSentence.length + 1 <= maxLen) {
                    if (current.isNotEmpty()) current.append(' ')
                    current.append(trimmedSentence)
                } else {
                    if (current.isNotEmpty()) {
                        chunks.add(current.toString())
                        current = StringBuilder()
                    }
                    if (trimmedSentence.length <= maxLen) {
                        current.append(trimmedSentence)
                    } else {
                        var part = StringBuilder()
                        for (word in wordBreak.split(trimmedSentence)) {
                            if (part.isNotEmpty() && part.length + word.length + 1 > maxLen) {
                                chunks.add(part.toString())
                                part = StringBuilder()
                            }
                            if (part.isNotEmpty()) part.append(' ')
                            part.append(word)
                        }
                        current = part
                    }
                }
            }
            if (current.isNotEmpty()) chunks.add(current.toString())
        }
        return if (chunks.isEmpty()) listOf(text.trim()) else chunks
    }

    private fun removeEmojis(text: String): String {
        val builder = StringBuilder(text.length)
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            if (!isEmoji(codePoint)) builder.appendCodePoint(codePoint)
            index += Character.charCount(codePoint)
        }
        return builder.toString()
    }

    private fun isEmoji(codePoint: Int): Boolean =
        codePoint in 0x1F600..0x1F64F ||
            codePoint in 0x1F300..0x1F5FF ||
            codePoint in 0x1F680..0x1F6FF ||
            codePoint in 0x1F700..0x1F77F ||
            codePoint in 0x1F780..0x1F7FF ||
            codePoint in 0x1F800..0x1F8FF ||
            codePoint in 0x1F900..0x1F9FF ||
            codePoint in 0x1FA00..0x1FA6F ||
            codePoint in 0x1FA70..0x1FAFF ||
            codePoint in 0x2600..0x26FF ||
            codePoint in 0x2700..0x27BF ||
            codePoint in 0x1F1E6..0x1F1FF
}
