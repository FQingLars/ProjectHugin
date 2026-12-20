package dev.fqinglars.hugin.mcp

import dev.fqinglars.hugin.agent.ToolCallResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import okio.BufferedSource
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CopyOnWriteArrayList

class McpTransportsTest {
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

    private fun initResponse(id: Long, sessionId: String? = null): MockResponse {
        val body = """{"jsonrpc":"2.0","id":$id,"result":{"protocolVersion":"2025-06-18","serverInfo":{"name":"mock","version":"1"},"capabilities":{"tools":{}}}}"""
        val response = MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody(body)
        if (sessionId != null) response.setHeader("Mcp-Session-Id", sessionId)
        return response
    }

    @Test
    fun `streamable http sends session id and parses json responses`() = runBlocking {
        server.enqueue(initResponse(1, "sess-1"))
        server.enqueue(MockResponse().setResponseCode(202))
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody(
            """{"jsonrpc":"2.0","id":2,"result":{"tools":[{"name":"fetch_and_rank","description":"d","inputSchema":{"type":"object"}}]}}"""
        ))
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody(
            """{"jsonrpc":"2.0","id":3,"result":{"content":[{"type":"text","text":"ok"}],"isError":false}}"""
        ))
        val client = McpClient({ StreamableHttpMcpTransport(server.url("/mcp").toString()) })

        client.connect()
        val tools = client.listTools()
        val result = client.callTool("fetch_and_rank", buildJsonObject { put("limit", 1) })

        assertEquals(listOf("fetch_and_rank"), tools.map { it.name })
        assertEquals(ToolCallResult.Success("ok"), result)

        val first = server.takeRequest()
        assertEquals("/mcp", first.path)
        assertNull(first.getHeader("Mcp-Session-Id"))
        val firstBody = Json.parseToJsonElement(first.body.readUtf8()).jsonObject
        assertEquals("initialize", firstBody["method"]!!.jsonPrimitive.content)
        assertEquals("1", firstBody["id"]!!.jsonPrimitive.content)

        val second = server.takeRequest()
        val secondBody = Json.parseToJsonElement(second.body.readUtf8()).jsonObject
        assertEquals("notifications/initialized", secondBody["method"]!!.jsonPrimitive.content)
        assertEquals("sess-1", second.getHeader("Mcp-Session-Id"))
        assertFalse(secondBody.containsKey("id"))

        val third = server.takeRequest()
        assertEquals("sess-1", third.getHeader("Mcp-Session-Id"))
        assertEquals("2", Json.parseToJsonElement(third.body.readUtf8()).jsonObject["id"]!!.jsonPrimitive.content)

        val fourth = server.takeRequest()
        assertEquals("3", Json.parseToJsonElement(fourth.body.readUtf8()).jsonObject["id"]!!.jsonPrimitive.content)
        client.close()
    }

    @Test
    fun `streamable http parses sse response to a post request`() = runBlocking {
        server.enqueue(initResponse(1, "sess-2"))
        server.enqueue(MockResponse().setResponseCode(202))
        val sse = "event: message\n" +
            "data: {\"jsonrpc\":\"2.0\",\"method\":\"notifications/progress\",\"params\":{}}\n\n" +
            "data: {\"jsonrpc\":\"2.0\",\"id\":2,\"result\":{\"content\":[{\"type\":\"text\",\"text\":\"sse-ok\"}],\"isError\":false}}\n\n"
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "text/event-stream").setBody(sse))
        val client = McpClient({ StreamableHttpMcpTransport(server.url("/mcp").toString()) })

        client.connect()
        val result = client.callTool("echo", buildJsonObject { })

        assertEquals(ToolCallResult.Success("sse-ok"), result)
        client.close()
    }

    @Test
    fun `streamable http reports http errors and rpc errors`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500).setBody("server down"))
        val failing = McpClient({ StreamableHttpMcpTransport(server.url("/mcp").toString()) })
        val httpError = assertThrows(McpException::class.java) { runBlocking { failing.connect() } }
        assertTrue(httpError.message!!.contains("HTTP 500"))
        assertTrue(httpError.message!!.contains("server down"))

        server.enqueue(initResponse(1, "sess-3"))
        server.enqueue(MockResponse().setResponseCode(202))
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody(
            """{"jsonrpc":"2.0","id":2,"error":{"code":-32602,"message":"bad args"}}"""
        ))
        val client = McpClient({ StreamableHttpMcpTransport(server.url("/mcp").toString()) })
        client.connect()
        val rpcError = assertThrows(McpException::class.java) {
            runBlocking { client.callTool("x", buildJsonObject { }) }
        }
        assertTrue(rpcError.message!!.contains("-32602"))
        assertTrue(rpcError.message!!.contains("bad args"))
        client.close()
    }

    @Test
    fun `legacy sse transport announces endpoint and correlates responses`() = runBlocking {
        val pipeIn = PipedInputStream()
        val pipeOut = PipedOutputStream(pipeIn)
        val posted = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            if (request.url.encodedPath == "/sse") {
                val source = object : Source {
                    override fun timeout(): Timeout = Timeout.NONE
                    override fun read(sink: Buffer, byteCount: Long): Long {
                        val bytes = ByteArray(minOf(byteCount, 4096L).toInt())
                        val read = pipeIn.read(bytes)
                        if (read == -1) return -1L
                        sink.write(bytes, 0, read)
                        return read.toLong()
                    }
                    override fun close() {
                        pipeIn.close()
                    }
                }
                val body = ResponseBody.create("text/event-stream".toMediaType(), -1L, source.buffer())
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "text/event-stream")
                    .body(body)
                    .build()
            } else {
                val buffer = Buffer()
                request.body?.writeTo(buffer)
                posted += request.url.toString() + "|" + buffer.readUtf8()
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(202)
                    .message("Accepted")
                    .body("".toResponseBody("application/json".toMediaType()))
                    .build()
            }
        }.build()
        pipeOut.write("event: endpoint\ndata: /messages?sessionId=abc\n\n".toByteArray())
        pipeOut.flush()
        val transport = SseMcpTransport("https://mcp.test/sse", client, requestTimeoutMillis = 5_000L)

        val deferred = async(Dispatchers.IO) {
            transport.exchange(buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", 1)
                put("method", "initialize")
                put("params", buildJsonObject { })
            })
        }
        withTimeout(3_000) {
            while (posted.isEmpty()) delay(10)
        }
        assertTrue(posted[0].startsWith("https://mcp.test/messages?sessionId=abc|"))
        assertTrue(posted[0].contains("\"initialize\""))
        pipeOut.write("event: message\ndata: {\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{\"ok\":true}}\n\n".toByteArray())
        pipeOut.flush()
        val response = withTimeout(3_000) { deferred.await() }
        assertEquals("1", response["id"]!!.jsonPrimitive.content)
        assertTrue(response["result"]!!.jsonObject["ok"]!!.jsonPrimitive.content.toBoolean())

        transport.notify(buildJsonObject {
            put("jsonrpc", "2.0")
            put("method", "notifications/initialized")
        })
        assertEquals(2, posted.size)
        assertTrue(posted[1].contains("notifications/initialized"))
        transport.close()
        pipeOut.close()
    }
}
