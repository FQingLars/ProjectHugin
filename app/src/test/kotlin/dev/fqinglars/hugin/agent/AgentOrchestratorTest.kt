package dev.fqinglars.hugin.agent

import dev.fqinglars.munin.memory.ContextAssembler
import dev.fqinglars.munin.memory.HashingEmbeddingProvider
import dev.fqinglars.munin.memory.HybridMemoryRetriever
import dev.fqinglars.munin.memory.InMemoryEpisodicStore
import dev.fqinglars.munin.memory.InMemoryPersonaStore
import dev.fqinglars.munin.memory.InMemoryVectorIndex
import dev.fqinglars.munin.memory.InMemoryWorkingContextStore
import dev.fqinglars.munin.model.MemoryItem
import dev.fqinglars.munin.model.MemoryKind
import dev.fqinglars.munin.model.TurnRole
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

class AgentOrchestratorTest {
    private class Harness(
        turns: List<ScriptedLlmTurn>,
        val tts: FakeTtsEngine = FakeTtsEngine(),
        val memory: AgentMemoryRecorder? = null,
        recordMemory: Boolean = true,
        maxToolIterations: Int = 4,
        val tools: ToolRegistry = ToolRegistry(),
        useTts: Boolean = true,
    ) {
        val clock = AgentFakeClock()
        val personaStore = InMemoryPersonaStore(clock)
        val episodicStore = InMemoryEpisodicStore()
        val vectorIndex = InMemoryVectorIndex()
        val embedder = HashingEmbeddingProvider(32)
        val workingContext = InMemoryWorkingContextStore(clock, ttl = Duration.ofMinutes(15), maxTurns = 20)
        val assembler = ContextAssembler(
            personaStore,
            workingContext,
            HybridMemoryRetriever(episodicStore, vectorIndex, embedder),
        )
        val llm = FakeLlmClient(turns)
        val orchestrator = AgentOrchestrator(
            llmClient = llm,
            toolRegistry = tools,
            contextAssembler = assembler,
            workingContext = workingContext,
            ttsEngine = if (useTts) tts else null,
            memoryRecorder = memory,
            clock = clock,
            config = AgentConfig(maxToolIterations = maxToolIterations, recordMemory = recordMemory),
        )

        fun run(sessionId: String, text: String): List<AgentEvent> = runBlocking {
            orchestrator.run(sessionId, text).toList()
        }

        fun saveMemory(id: String, content: String) {
            val item = MemoryItem(id = id, kind = MemoryKind.FACT, content = content, createdAt = clock.now())
            episodicStore.save(item)
            vectorIndex.upsert(id, embedder.embed(content))
        }
    }

    @Test
    fun `streams text splits sentences synthesizes speech and updates working context`() {
        val harness = Harness(listOf(ScriptedLlmTurn(textChunks = listOf("Привет! ", "Как ", "дела?"))))
        harness.personaStore.update { it.copy(facts = mapOf("language" to "ru")) }

        val events = harness.run("s1", "Здравствуй")

        assertEquals("Привет! ", events.filterIsInstance<AgentEvent.TextDelta>().first().delta)
        assertEquals(listOf("Привет!", "Как дела?"), events.filterIsInstance<AgentEvent.Sentence>().map { it.text })
        assertEquals(listOf("Привет!", "Как дела?"), harness.tts.synthesized)
        val speech = events.filterIsInstance<AgentEvent.Speech>()
        assertEquals(listOf("Привет!", "Как дела?"), speech.map { it.sentence })
        assertTrue(speech.all { it.pcm.isNotEmpty() && it.sampleRate == 16_000 })
        assertEquals("Привет! Как дела?", events.filterIsInstance<AgentEvent.Completed>().single().text)

        val turns = harness.workingContext.recent("s1")
        assertEquals(listOf(TurnRole.USER, TurnRole.ASSISTANT), turns.map { it.role })
        assertEquals(listOf("Здравствуй", "Привет! Как дела?"), turns.map { it.text })

        val request = harness.llm.requests.single()
        assertEquals(listOf(LlmRole.SYSTEM, LlmRole.USER), request.messages.map { it.role })
        assertTrue(request.messages[0].content.contains("- fact language: ru"))
        assertFalse(request.messages[0].content.contains("Здравствуй"))
        assertEquals("Здравствуй", request.messages[1].content)
        assertTrue(request.tools.isEmpty())
        assertEquals("s1", request.request.sessionId)
    }

    @Test
    fun `later turns include working context and relevant memories`() {
        val harness = Harness(
            listOf(
                ScriptedLlmTurn(textChunks = listOf("Первый ответ. ")),
                ScriptedLlmTurn(textChunks = listOf("Второй ответ. ")),
            ),
        )
        harness.personaStore.update { it.copy(rules = listOf("be brief")) }
        harness.saveMemory("m1", "Статья про квантование нейросетей")

        harness.run("s1", "Привет")
        val events = harness.run("s1", "Расскажи про квантование")

        val secondRequest = harness.llm.requests[1]
        val system = secondRequest.messages[0].content
        assertTrue(system.contains("- rule: be brief"))
        assertTrue(system.contains("user: Привет"))
        assertTrue(system.contains("assistant: Первый ответ."))
        assertTrue(system.contains("Статья про квантование нейросетей"))
        assertFalse(system.contains("Расскажи про квантование"))
        assertEquals("Расскажи про квантование", secondRequest.messages[1].content)
        assertEquals("Второй ответ.", events.filterIsInstance<AgentEvent.Completed>().single().text)
    }

    @Test
    fun `executes tool calls and feeds results back to the LLM`() {
        val tools = ToolRegistry()
        val tts = FakeTtsEngine()
        val received = mutableListOf<JsonObject>()
        tools.register(
            ToolSpec("weather", "Current weather", buildJsonObject {}),
            ToolHandler { arguments ->
                assertTrue(tts.synthesized.isEmpty())
                received += arguments
                ToolCallResult.Success("sunny, +5")
            },
        )
        val harness = Harness(
            turns = listOf(
                ScriptedLlmTurn(
                    textChunks = listOf("Сейчас проверю. "),
                    toolCalls = listOf(LlmChunk.ToolCall("call-1", "weather", """{"city":"Минск"}""")),
                ),
                ScriptedLlmTurn(textChunks = listOf("В Минске солнечно.")),
            ),
            tts = tts,
            tools = tools,
        )

        val events = harness.run("s1", "Какая погода в Минске?")

        assertEquals(1, received.size)
        assertEquals("Минск", received.single()["city"]?.toString()?.trim('"'))
        val finished = events.filterIsInstance<AgentEvent.ToolCallFinished>().single()
        assertTrue(finished.success)
        assertEquals("sunny, +5", finished.content)
        assertEquals(
            listOf("В Минске солнечно."),
            harness.tts.synthesized,
        )
        assertEquals(
            "В Минске солнечно.",
            events.filterIsInstance<AgentEvent.Completed>().single().text,
        )
        assertEquals(
            listOf("В Минске солнечно."),
            events.filterIsInstance<AgentEvent.TextDelta>().map { it.delta },
        )

        assertEquals(2, harness.llm.requests.size)
        assertEquals(listOf("s1", "s1"), harness.llm.requests.map { it.request.sessionId })
        assertEquals(listOf("weather"), harness.llm.requests[0].tools.map { it.name })
        val secondMessages = harness.llm.requests[1].messages
        assertEquals(
            listOf(LlmRole.SYSTEM, LlmRole.USER, LlmRole.ASSISTANT, LlmRole.TOOL),
            secondMessages.map { it.role },
        )
        val assistant = secondMessages[2]
        assertEquals("Сейчас проверю. ", assistant.content)
        assertEquals("call-1", assistant.toolCalls.single().id)
        assertEquals("weather", assistant.toolCalls.single().name)
        val toolMessage = secondMessages[3]
        assertEquals("call-1", toolMessage.toolCallId)
        assertEquals("sunny, +5", toolMessage.content)
        assertEquals(2, harness.workingContext.recent("s1").size)
        assertEquals("В Минске солнечно.", harness.workingContext.recent("s1").last().text)
    }

    @Test
    fun `tool failures invalid arguments and unknown tools are reported back to the LLM`() {
        val tools = ToolRegistry()
        tools.register(
            ToolSpec("weather", "Current weather", buildJsonObject {}),
            ToolHandler { ToolCallResult.Failure("service down") },
        )
        val harness = Harness(
            turns = listOf(
                ScriptedLlmTurn(
                    toolCalls = listOf(
                        LlmChunk.ToolCall("c1", "missing", "{}"),
                        LlmChunk.ToolCall("c2", "weather", "{not-json"),
                        LlmChunk.ToolCall("c3", "weather", "{}"),
                    ),
                ),
                ScriptedLlmTurn(textChunks = listOf("Не получилось. ")),
            ),
            tools = tools,
        )

        val events = harness.run("s1", "Проверь погоду")

        val finished = events.filterIsInstance<AgentEvent.ToolCallFinished>()
        assertEquals(listOf("c1", "c2", "c3"), finished.map { it.id })
        assertTrue(finished.all { !it.success })
        assertTrue(finished[0].content.contains("Unknown tool: missing"))
        assertTrue(finished[1].content.contains("Invalid JSON arguments"))
        assertEquals("Error: service down", finished[2].content)
        val toolMessages = harness.llm.requests[1].messages.filter { it.role == LlmRole.TOOL }
        assertEquals(listOf("c1", "c2", "c3"), toolMessages.map { it.toolCallId })
        assertTrue(toolMessages[0].content.contains("Unknown tool"))
        assertTrue(toolMessages[1].content.contains("Invalid JSON arguments"))
        assertEquals("Error: service down", toolMessages[2].content)
        assertEquals("Не получилось.", events.filterIsInstance<AgentEvent.Completed>().single().text)
    }

    @Test
    fun `when tool iterations exceed the limit asks for a final answer without tools`() {
        val tools = ToolRegistry()
        var invocations = 0
        tools.register(
            ToolSpec("ping", "Ping", buildJsonObject {}),
            ToolHandler {
                invocations++
                ToolCallResult.Success("pong")
            },
        )
        val harness = Harness(
            turns = listOf(
                ScriptedLlmTurn(toolCalls = listOf(LlmChunk.ToolCall("c1", "ping", "{}"))),
                ScriptedLlmTurn(toolCalls = listOf(LlmChunk.ToolCall("c2", "ping", "{}"))),
                ScriptedLlmTurn(textChunks = listOf("Готово. ")),
            ),
            tools = tools,
            maxToolIterations = 1,
        )

        val events = harness.run("s1", "Пингуй")

        assertEquals(1, invocations)
        assertEquals(3, harness.llm.calls)
        assertTrue(harness.llm.requests[2].tools.isEmpty())
        val finished = events.filterIsInstance<AgentEvent.ToolCallFinished>()
        assertEquals(listOf("c1", "c2"), finished.map { it.id })
        assertTrue(finished[1].content.contains("Tool budget exhausted"))
        assertTrue(events.none { it is AgentEvent.Failed })
        assertEquals("Готово.", events.filterIsInstance<AgentEvent.Completed>().single().text)
    }

    @Test
    fun `emits failure when the LLM throws`() {
        val harness = Harness(listOf(ScriptedLlmTurn(error = "network down")))

        val events = harness.run("s1", "Привет")

        assertEquals("network down", events.filterIsInstance<AgentEvent.Failed>().single().message)
        assertTrue(events.none { it is AgentEvent.Completed })
        assertTrue(harness.tts.synthesized.isEmpty())
        assertEquals(listOf(TurnRole.USER), harness.workingContext.recent("s1").map { it.role })
    }

    @Test
    fun `records exchange in Munin when memory recorder is configured`() {
        val clock = AgentFakeClock()
        val episodicStore = InMemoryEpisodicStore()
        val vectorIndex = InMemoryVectorIndex()
        val embedder = HashingEmbeddingProvider(32)
        var nextId = 0
        val recorder = MuninAgentMemory(
            episodicStore = episodicStore,
            vectorIndex = vectorIndex,
            embeddingProvider = embedder,
            clock = clock,
            idGenerator = { "mem-" + (++nextId) },
        )
        val harness = Harness(
            turns = listOf(ScriptedLlmTurn(textChunks = listOf("Запомнил. "))),
            memory = recorder,
        )

        harness.run("s1", "Запомни это")

        val saved = episodicStore.list().single()
        assertEquals(MemoryKind.EPISODE, saved.kind)
        assertEquals(setOf("conversation"), saved.tags)
        assertEquals("s1", saved.metadata["sessionId"])
        assertTrue(saved.content.contains("Запомни это"))
        assertTrue(saved.content.contains("Запомнил."))
        assertEquals(listOf(saved.id), vectorIndex.search(embedder.embed(saved.content), 5).map { it.id })
    }

    @Test
    fun `does not write memory when recording is disabled`() {
        val episodicStore = InMemoryEpisodicStore()
        val recorder = AgentMemoryRecorder { _, _, _ -> episodicStore.save(MemoryItem(id = "x", content = "should not happen", createdAt = AgentFakeClock().now())) }
        val harness = Harness(
            turns = listOf(ScriptedLlmTurn(textChunks = listOf("Ответ. "))),
            memory = recorder,
            recordMemory = false,
        )

        harness.run("s1", "Привет")

        assertTrue(episodicStore.list().isEmpty())
    }

    @Test
    fun `rejects empty transcript and emits sentence events without TTS when engine is absent`() {
        val harness = Harness(listOf(ScriptedLlmTurn(textChunks = listOf("Ответ. "))), useTts = false)

        val emptyEvents = harness.run("s1", "   ")
        assertEquals("Empty transcript", emptyEvents.filterIsInstance<AgentEvent.Failed>().single().message)
        assertEquals(0, harness.llm.calls)
        assertTrue(harness.workingContext.recent("s1").isEmpty())

        val events = harness.run("s1", "Привет")
        assertEquals(listOf("Ответ."), events.filterIsInstance<AgentEvent.Sentence>().map { it.text })
        assertTrue(events.none { it is AgentEvent.Speech })
        assertEquals("Ответ.", events.filterIsInstance<AgentEvent.Completed>().single().text)
    }

    @Test
    fun `cancellation stops the loop without completing or writing assistant turn`() = runBlocking {
        val clock = AgentFakeClock()
        val personaStore = InMemoryPersonaStore(clock)
        val episodicStore = InMemoryEpisodicStore()
        val vectorIndex = InMemoryVectorIndex()
        val embedder = HashingEmbeddingProvider(32)
        val workingContext = InMemoryWorkingContextStore(clock, ttl = Duration.ofMinutes(15), maxTurns = 20)
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val blockingClient = object : LlmClient {
            override fun stream(messages: List<LlmMessage>, tools: List<ToolSpec>, request: LlmRequest): Flow<LlmChunk> = flow {
                emit(LlmChunk.Text("Привет"))
                started.complete(Unit)
                gate.await()
                emit(LlmChunk.Text(" мир. "))
                emit(LlmChunk.Done())
            }
        }
        val tts = FakeTtsEngine()
        val orchestrator = AgentOrchestrator(
            llmClient = blockingClient,
            toolRegistry = ToolRegistry(),
            contextAssembler = ContextAssembler(
                personaStore,
                workingContext,
                HybridMemoryRetriever(episodicStore, vectorIndex, embedder),
            ),
            workingContext = workingContext,
            ttsEngine = tts,
            clock = clock,
        )
        val events = CopyOnWriteArrayList<AgentEvent>()

        val job = launch { orchestrator.run("s1", "привет").collect { events.add(it) } }
        withTimeout(2_000) { started.await() }
        job.cancelAndJoin()

        assertTrue(job.isCancelled)
        assertTrue(events.none { it is AgentEvent.Completed })
        assertTrue(events.none { it is AgentEvent.Failed })
        assertTrue(events.any { it is AgentEvent.TextDelta })
        assertTrue(tts.synthesized.isEmpty())
        assertEquals(listOf(TurnRole.USER), workingContext.recent("s1").map { it.role })
    }
}
