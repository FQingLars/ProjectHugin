package dev.fqinglars.hugin.tts

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SupertonicTextNormalizerTest {
    @Test
    fun `wraps text with language tags and normalizes punctuation`() {
        assertEquals("<ru>привет.</ru>", SupertonicTextNormalizer.preprocess("привет", "ru"))
        assertEquals(
            "<ru>Привет - мир!</ru>",
            SupertonicTextNormalizer.preprocess("Привет — мир! 😀", "ru"),
        )
        assertEquals(
            "<en>for example, 3.14 at home.</en>",
            SupertonicTextNormalizer.preprocess("e.g., 3.14 @ home", "en"),
        )
    }

    @Test
    fun `rejects invalid language`() {
        assertThrows(IllegalArgumentException::class.java) {
            SupertonicTextNormalizer.preprocess("привет", "xx")
        }
    }

    @Test
    fun `detects language by cyrillic`() {
        assertEquals("ru", SupertonicTextNormalizer.detectLanguage("Привет"))
        assertEquals("en", SupertonicTextNormalizer.detectLanguage("Hello world"))
    }

    @Test
    fun `chunks long text without exceeding max length`() {
        val text = "Первое предложение. Второе предложение! Третье предложение?"
        val chunks = SupertonicTextNormalizer.chunkText(text, maxLen = 25)
        assertTrue(chunks.size >= 2)
        assertTrue(chunks.all { it.length <= 25 })
        assertEquals(text, chunks.joinToString(" "))
        assertEquals(listOf("Короткий текст."), SupertonicTextNormalizer.chunkText("Короткий текст.", 300))
    }
}
