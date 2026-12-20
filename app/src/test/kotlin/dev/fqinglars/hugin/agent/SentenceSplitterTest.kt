package dev.fqinglars.hugin.agent

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SentenceSplitterTest {
    @Test
    fun `splits multiple sentences and trims whitespace`() {
        val splitter = SentenceSplitter()

        val sentences = splitter.push("Привет, мир! Как дела? Отлично. ")

        assertEquals(listOf("Привет, мир!", "Как дела?", "Отлично."), sentences)
        assertTrue(splitter.flush().isEmpty())
    }

    @Test
    fun `handles sentence boundaries split across chunks`() {
        val splitter = SentenceSplitter()

        assertTrue(splitter.push("Привет").isEmpty())
        assertTrue(splitter.push(", мир").isEmpty())
        assertEquals(listOf("Привет, мир!"), splitter.push("! Как"))
        assertTrue(splitter.push(" дела?").isEmpty())
        assertEquals(listOf("Как дела?"), splitter.flush())
    }

    @Test
    fun `does not split decimals or abbreviations`() {
        val splitter = SentenceSplitter()

        assertTrue(splitter.push("Число 3.14 и Mr. Smith").isEmpty())
        assertEquals(listOf("Число 3.14 и Mr. Smith"), splitter.flush())

        val second = SentenceSplitter()
        assertEquals(listOf("Это т.е. пример."), second.push("Это т.е. пример. "))
    }

    @Test
    fun `keeps closing quotes and brackets with the sentence`() {
        val splitter = SentenceSplitter()

        val sentences = splitter.push("Он сказал: \"Привет!\" Потом ушёл. ")

        assertEquals(listOf("Он сказал: \"Привет!\"", "Потом ушёл."), sentences)
    }

    @Test
    fun `splits on newlines and ellipsis`() {
        val splitter = SentenceSplitter()

        assertEquals(listOf("Первая строка"), splitter.push("Первая строка\nВторая"))
        assertEquals(listOf("Вторая строка...", "И ещё."), splitter.push(" строка... И ещё. "))
        assertTrue(splitter.flush().isEmpty())
    }

    @Test
    fun `flush returns remaining text or nothing`() {
        val empty = SentenceSplitter()
        assertTrue(empty.flush().isEmpty())

        val splitter = SentenceSplitter()
        splitter.push("Без знака препинания")
        assertEquals(listOf("Без знака препинания"), splitter.flush())
        assertTrue(splitter.flush().isEmpty())
    }
}
