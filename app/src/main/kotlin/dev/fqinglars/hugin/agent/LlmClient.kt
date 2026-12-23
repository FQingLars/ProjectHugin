package dev.fqinglars.hugin.agent

import kotlinx.coroutines.flow.Flow

enum class LlmRole { SYSTEM, USER, ASSISTANT, TOOL }

data class LlmToolCall(
    val id: String,
    val name: String,
    val arguments: String,
)

data class LlmMessage(
    val role: LlmRole,
    val content: String = "",
    val toolCalls: List<LlmToolCall> = emptyList(),
    val toolCallId: String? = null,
    val name: String? = null,
)

data class LlmRequest(
    val model: String? = null,
    val temperature: Double? = null,
    val maxTokens: Int? = null,
    val sessionId: String? = null,
    val reasoningEffort: String? = null,
)

sealed interface LlmChunk {
    data class Text(val delta: String) : LlmChunk
    /** A complete function/tool call; SSE clients aggregate deltas before emitting it. */
    data class ToolCall(val id: String, val name: String, val arguments: String) : LlmChunk
    data class Done(val finishReason: String? = null) : LlmChunk
}

class LlmException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

interface LlmClient {
    fun stream(
        messages: List<LlmMessage>,
        tools: List<ToolSpec>,
        request: LlmRequest = LlmRequest(),
    ): Flow<LlmChunk>
}
