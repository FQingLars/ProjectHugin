package dev.fqinglars.hugin.agent

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class LlmRouterTest {
    private lateinit var server: MockWebServer

    @BeforeEach
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @AfterEach
    fun tearDown() {
        server.shutdown()
    }

    private fun sseBody(vararg events: String): String = events.joinToString("\n\n") { "data: " + it } + "\n\n"

    private fun provider(id: String = "p1", path: String = "/v1") = LlmProviderConfig(
        id = id,
        baseUrl = server.url(path).toString(),
        model = "test-model",
        apiKey = "secret",
    )

    private fun sseResponse(vararg events: String) = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "text/event-stream")
        .setBody(sseBody(*events))

    @Test
    fun `streams text deltas and parses request`() {
        server.enqueue(
            sseResponse(
                """{"choices":[{"delta":{"content":"Привет"},"finish_reason":null}]}""",
                """{"choices":[{"delta":{"content":" мир"},"finish_reason":"stop"}]}""",
                "[DONE]",
            ),
        )
        val router = LlmRouter(listOf(provider()))

        val chunks = runBlocking {
            router.stream(listOf(LlmMessage(LlmRole.USER, "hi")), emptyList()).toList()
        }

        assertEquals(
            listOf(LlmChunk.Text("Привет"), LlmChunk.Text(" мир"), LlmChunk.Done("stop")),
            chunks,
        )
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/v1/chat/completions", request.path)
        assertEquals("Bearer secret", request.getHeader("Authorization"))
        assertEquals("text/event-stream", request.getHeader("Accept"))
        assertEquals("Hugin/0.1.0", request.getHeader("User-Agent"))
        assertEquals(null, request.getHeader("x-opencode-session"))
        val body = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
        assertEquals("test-model", body["model"]!!.jsonPrimitive.content)
        assertTrue(body["stream"]!!.jsonPrimitive.boolean)
        val messages = body["messages"]!!.jsonArray
        assertEquals("user", messages[0].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("hi", messages[0].jsonObject["content"]!!.jsonPrimitive.content)
    }

    @Test
    fun `assembles streamed tool calls and sends tool schema`() {
        server.enqueue(
            sseResponse(
                """{"choices":[{"delta":{"content":"Сейчас проверю. "},"finish_reason":null}]}""",
                """{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_1","type":"function","function":{"name":"weather","arguments":""}}]}}]}""",
                """{"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"{\"city\":"}}]}}]}""",
                """{"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"\"Минск\"}"}}]},"finish_reason":"tool_calls"}]}""",
                "[DONE]",
            ),
        )
        val router = LlmRouter(listOf(provider()))
        val tool = ToolSpec("weather", "Current weather", buildJsonObject { put("type", "object") })
        val messages = listOf(
            LlmMessage(LlmRole.SYSTEM, "system"),
            LlmMessage(LlmRole.USER, "Какая погода?"),
            LlmMessage(
                LlmRole.ASSISTANT,
                "",
                toolCalls = listOf(LlmToolCall("call_0", "weather", "{}")),
            ),
            LlmMessage(LlmRole.TOOL, "sunny", toolCallId = "call_0", name = "weather"),
        )

        val chunks = runBlocking { router.stream(messages, listOf(tool)).toList() }

        assertEquals(LlmChunk.Text("Сейчас проверю. "), chunks[0])
        assertEquals(LlmChunk.ToolCall("call_1", "weather", """{"city":"Минск"}"""), chunks[1])
        assertEquals(LlmChunk.Done("tool_calls"), chunks[2])

        val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        val requestTools = body["tools"]!!.jsonArray
        val function = requestTools[0].jsonObject["function"]!!.jsonObject
        assertEquals("weather", function["name"]!!.jsonPrimitive.content)
        assertEquals("object", function["parameters"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        val sentMessages = body["messages"]!!.jsonArray
        val assistant = sentMessages[2].jsonObject
        assertEquals("call_0", assistant["tool_calls"]!!.jsonArray[0].jsonObject["id"]!!.jsonPrimitive.content)
        assertEquals("weather", assistant["tool_calls"]!!.jsonArray[0].jsonObject["function"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        val toolMessage = sentMessages[3].jsonObject
        assertEquals("tool", toolMessage["role"]!!.jsonPrimitive.content)
        assertEquals("call_0", toolMessage["tool_call_id"]!!.jsonPrimitive.content)
        assertEquals("sunny", toolMessage["content"]!!.jsonPrimitive.content)
    }

    @Test
    fun `maps namespaced tool names consistently without colliding with existing names`() = runBlocking {
        server.enqueue(
            sseResponse(
                """{"choices":[{"delta":{"tool_calls":[{"id":"call_1","function":{"name":"arxiv_search_2","arguments":"{}"}}]},"finish_reason":"tool_calls"}]}""",
                "[DONE]",
            ),
        )
        val router = LlmRouter(listOf(provider()))
        val schema = buildJsonObject { put("type", "object") }
        val tools = listOf(
            ToolSpec("arxiv.search", "Search papers", schema),
            ToolSpec("arxiv_search", "Another search", schema),
            ToolSpec("arxiv." + "a".repeat(80), "Long name", schema),
        )
        val messages = listOf(
            LlmMessage(LlmRole.USER, "Найди статью"),
            LlmMessage(LlmRole.ASSISTANT, toolCalls = listOf(LlmToolCall("call_0", "arxiv.search", "{}"))),
            LlmMessage(LlmRole.TOOL, "Paper", toolCallId = "call_0", name = "arxiv.search"),
        )

        assertEquals(LlmChunk.ToolCall("call_1", "arxiv.search", "{}"), router.stream(messages, tools).toList().first())
        val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        val names = body["tools"]!!.jsonArray.map { it.jsonObject["function"]!!.jsonObject["name"]!!.jsonPrimitive.content }
        assertEquals(listOf("arxiv_search_2", "arxiv_search"), names.take(2))
        assertTrue(names.all { it.matches(Regex("[A-Za-z0-9_-]{1,64}")) })
        val sent = body["messages"]!!.jsonArray
        val toolCall = sent[1].jsonObject["tool_calls"]!!.jsonArray.single().jsonObject
        assertEquals(names.first(), toolCall["function"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals(names.first(), sent[2].jsonObject["name"]!!.jsonPrimitive.content)
    }

    @Test
    fun `falls back to the next provider when the first fails before output`() {
        server.enqueue(MockResponse().setResponseCode(503).setBody("overloaded"))
        server.enqueue(sseResponse("""{"choices":[{"delta":{"content":"ok"},"finish_reason":"stop"}]}""", "[DONE]"))
        val router = LlmRouter(listOf(provider("p1", "/v1"), provider("p2", "/v2")))

        val chunks = runBlocking {
            router.stream(listOf(LlmMessage(LlmRole.USER, "hi")), emptyList()).toList()
        }

        assertEquals(listOf(LlmChunk.Text("ok"), LlmChunk.Done("stop")), chunks)
        assertEquals("/v1/chat/completions", server.takeRequest().path)
        assertEquals("/v2/chat/completions", server.takeRequest().path)
    }

    @Test
    fun `throws when all providers fail`() {
        server.enqueue(MockResponse().setResponseCode(500).setBody("boom-1"))
        server.enqueue(MockResponse().setResponseCode(502).setBody("boom-2"))
        val router = LlmRouter(listOf(provider("p1", "/v1"), provider("p2", "/v2")))

        val error = assertThrows(LlmException::class.java) {
            runBlocking { router.stream(listOf(LlmMessage(LlmRole.USER, "hi")), emptyList()).toList() }
        }
        assertTrue(error.message!!.contains("p1"))
        assertTrue(error.message!!.contains("p2"))
    }

    @Test
    fun `sends stable session header only for providers that need it`() {
        server.enqueue(sseResponse("""{"choices":[{"delta":{"content":"ok"},"finish_reason":"stop"}]}""", "[DONE]"))
        val opencode = LlmProviderConfig(
            id = "opencode",
            baseUrl = server.url("/v1").toString(),
            model = "test-model",
            sessionHeaderName = "x-opencode-session",
        )
        val router = LlmRouter(listOf(opencode))
        val chunks = runBlocking {
            router.stream(
                listOf(LlmMessage(LlmRole.USER, "hi")),
                emptyList(),
                LlmRequest(sessionId = "session-abc-123"),
            ).toList()
        }
        assertEquals(listOf(LlmChunk.Text("ok"), LlmChunk.Done("stop")), chunks)
        val request = server.takeRequest()
        assertEquals("session-abc-123", request.getHeader("x-opencode-session"))
        assertEquals("Hugin/0.1.0", request.getHeader("User-Agent"))
    }

    @Test
    fun `omits session header when request has no session id`() {
        server.enqueue(sseResponse("""{"choices":[{"delta":{"content":"ok"},"finish_reason":"stop"}]}""", "[DONE]"))
        val opencode = LlmProviderConfig(
            id = "opencode",
            baseUrl = server.url("/v1").toString(),
            model = "test-model",
            sessionHeaderName = "x-opencode-session",
        )
        val router = LlmRouter(listOf(opencode))
        runBlocking { router.stream(listOf(LlmMessage(LlmRole.USER, "hi")), emptyList()).toList() }
        assertEquals(null, server.takeRequest().getHeader("x-opencode-session"))
    }

    @Test
    fun `encodes effort per provider and omits the provider default`() = runBlocking {
        repeat(3) { server.enqueue(sseResponse("[DONE]")) }
        val messages = listOf(LlmMessage(LlmRole.USER, "hi"))
        val router = LlmRouter(listOf(provider()))
        router.stream(messages, emptyList(), LlmRequest(reasoningEffort = "max")).toList()
        val generic = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals("max", generic["reasoning_effort"]!!.jsonPrimitive.content)

        val openRouter = LlmRouter(listOf(provider().copy(reasoningEffortInObject = true)))
        openRouter.stream(messages, emptyList(), LlmRequest(reasoningEffort = "low")).toList()
        val nested = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals("low", nested["reasoning"]!!.jsonObject["effort"]!!.jsonPrimitive.content)
        assertEquals(null, nested["reasoning_effort"])

        router.stream(messages, emptyList()).toList()
        val default = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals(null, default["reasoning_effort"])
        assertEquals(null, default["reasoning"])
    }

    @Test
    fun `validates provider configuration and joins urls`() {
        assertThrows(IllegalArgumentException::class.java) { LlmRouter(emptyList()) }
        assertThrows(IllegalArgumentException::class.java) {
            LlmRouter(listOf(provider("same", "/v1"), provider("same", "/v2")))
        }
        assertEquals(
            "https://example.test/v1/chat/completions",
            LlmProviderConfig(id = "x", baseUrl = "https://example.test/v1/", model = "m").chatCompletionsUrl(),
        )
    }
}
