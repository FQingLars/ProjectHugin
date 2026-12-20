package dev.fqinglars.hugin.agent

import dev.fqinglars.munin.port.Clock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong

class AgentFakeClock(var current: Instant = Instant.parse("2026-12-20T12:00:00Z")) : Clock {
    override fun now(): Instant = current

    fun advance(duration: Duration) {
        current = current.plus(duration)
    }
}

class FakeTtsEngine(private val sampleRate: Int = 16_000) : TtsEngine {
    val synthesized = mutableListOf<String>()

    override suspend fun synthesize(text: String, config: TtsConfig): TtsAudio {
        synthesized += text
        return TtsAudio(pcm = ByteArray(text.length + 2) { 1 }, sampleRate = sampleRate)
    }
}

data class ScriptedLlmTurn(
    val textChunks: List<String> = emptyList(),
    val toolCalls: List<LlmChunk.ToolCall> = emptyList(),
    val error: String? = null,
)

data class CapturedLlmRequest(
    val messages: List<LlmMessage>,
    val tools: List<ToolSpec>,
    val request: LlmRequest,
)

class FakeLlmClient(private val turns: List<ScriptedLlmTurn>) : LlmClient {
    val requests = mutableListOf<CapturedLlmRequest>()
    var calls = 0

    override fun stream(
        messages: List<LlmMessage>,
        tools: List<ToolSpec>,
        request: LlmRequest,
    ): Flow<LlmChunk> = flow {
        requests += CapturedLlmRequest(messages.toList(), tools.toList(), request)
        val turn = turns.getOrNull(calls) ?: throw IllegalStateException("No scripted LLM turn #" + calls)
        calls++
        turn.error?.let { throw LlmException(it) }
        for (chunk in turn.textChunks) emit(LlmChunk.Text(chunk))
        for (call in turn.toolCalls) emit(call)
        emit(LlmChunk.Done("stop"))
    }
}

class FakeSttEngine(
    private val partials: List<String>,
    private val finalText: String,
) : SttEngine {
    val receivedBytes = AtomicLong(0)

    override fun transcribe(audio: Flow<ByteArray>, config: SttConfig): Flow<SttEvent> = flow {
        audio.collect { receivedBytes.addAndGet(it.size.toLong()) }
        partials.forEach { emit(SttEvent.Partial(it)) }
        emit(SttEvent.Final(finalText))
    }
}
