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
            Ответ должен быть кратким и естественным для озвучивания: без markdown, таблиц, ссылок и списков, если пользователь прямо не попросил.
            Используй инструменты, когда они помогают ответить или выполнить действие, и не выдумывай результаты инструментов.
            Для работы с интерфейсом сначала вызывай ui.observe и затем действуй по node_id через ui.act; координатные тапы используй только как запасной вариант.
            Если ui.observe не показывает элементы (игра, canvas, картинка), вызывай screen.keypoints и используй координаты точек через system.control.
            Если инструмент вернул ошибку, честно скажи об этом.
        """.trimIndent()
    }
}
