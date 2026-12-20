package dev.fqinglars.hugin.agent

import dev.fqinglars.munin.memory.ContextAssembler
import dev.fqinglars.munin.memory.SystemClock
import dev.fqinglars.munin.model.ContextRequest
import dev.fqinglars.munin.model.ConversationTurn
import dev.fqinglars.munin.model.TurnRole
import dev.fqinglars.munin.port.Clock
import dev.fqinglars.munin.port.WorkingContextStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

class AgentOrchestrator(
    private val llmClient: LlmClient,
    private val toolRegistry: ToolRegistry,
    private val contextAssembler: ContextAssembler,
    private val workingContext: WorkingContextStore,
    private val ttsEngine: TtsEngine? = null,
    private val promptBuilder: PromptBuilder = PromptBuilder(),
    private val memoryRecorder: AgentMemoryRecorder? = null,
    private val clock: Clock = SystemClock,
    private val config: AgentConfig = AgentConfig(),
) {
    fun run(sessionId: String, userText: String): Flow<AgentEvent> = flow {
        val transcript = userText.trim()
        if (transcript.isEmpty()) {
            emit(AgentEvent.Failed("Empty transcript"))
            return@flow
        }

        val context = contextAssembler.assemble(
            ContextRequest(
                sessionId = sessionId,
                transcript = transcript,
                maxChars = config.contextMaxChars,
            ),
        )
        workingContext.append(sessionId, ConversationTurn(TurnRole.USER, transcript, clock.now()))
        val messages = promptBuilder.buildMessages(context.text, transcript).toMutableList()
        val llmRequest = config.llmRequest.copy(sessionId = sessionId)
        val splitter = SentenceSplitter()
        val spokenTurns = ArrayList<String>()
        var toolRounds = 0

        try {
            while (true) {
                val turnText = StringBuilder()
                val toolCalls = ArrayList<LlmToolCall>()
                llmClient.stream(messages, toolRegistry.specs(), llmRequest).collect { chunk ->
                    when (chunk) {
                        is LlmChunk.Text -> {
                            turnText.append(chunk.delta)
                            emit(AgentEvent.TextDelta(chunk.delta))
                            emitSentences(splitter.push(chunk.delta))
                        }
                        is LlmChunk.ToolCall -> toolCalls += LlmToolCall(chunk.id, chunk.name, chunk.arguments)
                        is LlmChunk.Done -> Unit
                    }
                }

                if (toolCalls.isEmpty()) {
                    emitSentences(splitter.flush())
                    if (turnText.isNotBlank()) spokenTurns += turnText.toString().trim()
                    break
                }

                emitSentences(splitter.flush())
                if (turnText.isNotBlank()) spokenTurns += turnText.toString().trim()
                if (toolRounds >= config.maxToolIterations) {
                    emit(AgentEvent.Failed("Maximum tool iterations exceeded (" + config.maxToolIterations + ")"))
                    return@flow
                }
                toolRounds++
                messages += LlmMessage(
                    role = LlmRole.ASSISTANT,
                    content = turnText.toString(),
                    toolCalls = toolCalls,
                )
                for (call in toolCalls) {
                    emit(AgentEvent.ToolCallStarted(call.id, call.name))
                    val arguments = parseArguments(call.arguments)
                    val result = if (arguments == null) {
                        ToolCallResult.Failure("Invalid JSON arguments for tool " + call.name)
                    } else {
                        toolRegistry.call(call.name, arguments)
                    }
                    val success = result is ToolCallResult.Success
                    val content = when (result) {
                        is ToolCallResult.Success -> result.content
                        is ToolCallResult.Failure -> "Error: " + result.error
                    }
                    emit(AgentEvent.ToolCallFinished(call.id, call.name, success, content))
                    messages += LlmMessage(
                        role = LlmRole.TOOL,
                        content = content,
                        toolCallId = call.id,
                        name = call.name,
                    )
                }
            }

            val finalText = spokenTurns.joinToString(" ").trim()
            if (finalText.isNotEmpty()) {
                workingContext.append(sessionId, ConversationTurn(TurnRole.ASSISTANT, finalText, clock.now()))
                if (config.recordMemory) memoryRecorder?.rememberExchange(sessionId, transcript, finalText)
            }
            emit(AgentEvent.Completed(finalText))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emit(AgentEvent.Failed(e.message ?: "Agent failed"))
        }
    }

    private suspend fun FlowCollector<AgentEvent>.emitSentences(sentences: List<String>) {
        for (sentence in sentences) {
            emit(AgentEvent.Sentence(sentence))
            val engine = ttsEngine ?: continue
            val audio = engine.synthesize(sentence, config.ttsConfig)
            emit(AgentEvent.Speech(sentence, audio.pcm, audio.sampleRate))
        }
    }

    private fun parseArguments(raw: String): JsonObject? {
        val text = raw.trim()
        if (text.isEmpty()) return JsonObject(emptyMap())
        return try {
            Json.parseToJsonElement(text) as? JsonObject
        } catch (_: Exception) {
            null
        }
    }
}
