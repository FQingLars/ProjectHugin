package dev.fqinglars.hugin.agent

class PromptBuilder(
    private val baseInstructions: String = DEFAULT_INSTRUCTIONS,
) {
    fun buildMessages(contextText: String, userTranscript: String): List<LlmMessage> {
        val system = buildString {
            append(baseInstructions.trim())
            if (contextText.isNotBlank()) {
                append("\n\n# Контекст пользователя\n")
                append(contextText.trim())
            }
        }
        return listOf(
            LlmMessage(role = LlmRole.SYSTEM, content = system),
            LlmMessage(role = LlmRole.USER, content = userTranscript),
        )
    }

    companion object {
        val DEFAULT_INSTRUCTIONS = """
            Ты — Hugin, голосовой ассистент. Отвечай на языке пользователя.
            По умолчанию дай результат в одном-двух коротких предложениях. Если пользователь просит подробности или формат, следуй его запросу.
            Для актуальных данных или выполнения действия сразу вызывай подходящий инструмент, если он доступен и запрос достаточно ясен. Пропускай вступления и обещания что-то проверить. Для обычных вопросов отвечай напрямую.
            После вызова сообщи подтверждённый результат. Для озвучивания избегай markdown, таблиц и ссылок, если пользователь их не просил.
            Для работы с интерфейсом сначала вызывай ui.observe и затем действуй по node_id через ui.act; координатные тапы используй только как запасной вариант.
            Если ui.observe не показывает элементы (игра, canvas, картинка), вызывай screen.keypoints и используй координаты точек через system.control.
            Если из-за ошибки действие не выполнено, коротко скажи, что произошло.
        """.trimIndent()
    }
}
