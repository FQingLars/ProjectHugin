package dev.fqinglars.hugin.agent

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PromptBuilderTest {
    @Test
    fun `builds system and user messages with memory context`() {
        val messages = PromptBuilder().buildMessages(
            contextText = "[User profile]\n- fact language: ru",
            userTranscript = "Что нового?",
        )

        assertEquals(listOf(LlmRole.SYSTEM, LlmRole.USER), messages.map { it.role })
        assertTrue(messages[0].content.contains("Ты — Hugin"))
        assertTrue(messages[0].content.contains("# Контекст пользователя"))
        assertTrue(messages[0].content.contains("- fact language: ru"))
        assertEquals("Что нового?", messages[1].content)
    }

    @Test
    fun `omits context section when context is blank`() {
        val messages = PromptBuilder("custom system").buildMessages("   ", "Привет")

        assertEquals("custom system", messages[0].content)
        assertFalse(messages[0].content.contains("Контекст"))
        assertEquals("Привет", messages[1].content)
    }
}
