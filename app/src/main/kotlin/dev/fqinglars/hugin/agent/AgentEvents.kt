package dev.fqinglars.hugin.agent

data class AgentConfig(
    val maxToolIterations: Int = 12,
    val recordMemory: Boolean = true,
    val contextMaxChars: Int? = null,
    val llmRequest: LlmRequest = LlmRequest(),
    val ttsConfig: TtsConfig = TtsConfig(),
) {
    init {
        require(maxToolIterations >= 0) { "maxToolIterations must not be negative" }
    }
}

sealed interface AgentEvent {
    data class TextDelta(val delta: String) : AgentEvent
    data class Sentence(val text: String) : AgentEvent
    data class Speech(val sentence: String, val pcm: ByteArray, val sampleRate: Int) : AgentEvent
    data class ToolCallStarted(val id: String, val name: String) : AgentEvent
    data class ToolCallFinished(
        val id: String,
        val name: String,
        val success: Boolean,
        val content: String,
    ) : AgentEvent
    data class Completed(val text: String) : AgentEvent
    data class Failed(val message: String) : AgentEvent
}

fun interface AgentMemoryRecorder {
    suspend fun rememberExchange(sessionId: String, userText: String, assistantText: String)
}
