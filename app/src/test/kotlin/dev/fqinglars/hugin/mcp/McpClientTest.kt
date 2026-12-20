package dev.fqinglars.hugin.mcp

import dev.fqinglars.hugin.agent.ToolCallResult
import dev.fqinglars.hugin.agent.ToolHandler
import dev.fqinglars.hugin.agent.ToolRegistry
import dev.fqinglars.hugin.agent.ToolSpec
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException

class McpClientTest {
    private class FakeTransport(private val handler: suspend (JsonObject) -> JsonObject) : McpTransport {
        val exchanges = mutableListOf<JsonObject>()
        val notifications = mutableListOf<JsonObject>()
        var closed = false

        override suspend fun exchange(payload: JsonObject): JsonObject {
            exchanges += payload
            return handler(payload)
        }

        override suspend fun notify(payload: JsonObject) {
            notifications += payload
        }

        override fun close() {
            closed = true
        }
    }

    private fun ok(id: JsonPrimitive?, result: JsonObject): JsonObject = buildJsonObject {
        put("jsonrpc", "2.0")
        if (id != null) put("id", id)
        put("result", result)
    }

    private fun rpcError(id: JsonPrimitive?, code: Int, message: String): JsonObject = buildJsonObject {
        put("jsonrpc", "2.0")
        if (id != null) put("id", id)
        putJsonObject("error") {
            put("code", code)
            put("message", message)
        }
    }

    private fun JsonObject.method(): String = this["method"]!!.jsonPrimitive.content
    private fun JsonObject.idContent(): String? = (this["id"] as? JsonPrimitive)?.contentOrNull

    private fun initResult() = buildJsonObject {
        put("protocolVersion", "2025-06-18")
        putJsonObject("serverInfo") {
            put("name", "fake-server")
            put("version", "1.0")
        }
        putJsonObject("capabilities") {
            putJsonObject("tools") { }
        }
    }

    private fun toolsResult(vararg names: String, nextCursor: String? = null) = buildJsonObject {
        putJsonArray("tools") {
            for (name in names) {
                add(buildJsonObject {
                    put("name", name)
                    put("description", "desc-" + name)
                    putJsonObject("inputSchema") {
                        put("type", "object")
                    }
                })
            }
        }
        if (nextCursor != null) put("nextCursor", nextCursor)
    }

    @Test
    fun `performs initialize paginates tools and calls tools`() = runBlocking {
        val transport = FakeTransport { payload ->
            val id = payload["id"] as? JsonPrimitive
            when (payload.method()) {
                "initialize" -> ok(id, initResult())
                "tools/list" -> {
                    val cursor = payload["params"]?.jsonObject?.get("cursor")?.jsonPrimitive?.contentOrNull
                    if (cursor == null) ok(id, toolsResult("first", nextCursor = "page-2"))
                    else ok(id, toolsResult("second"))
                }
                "tools/call" -> {
                    val name = payload["params"]!!.jsonObject["name"]!!.jsonPrimitive.content
                    when (name) {
                        "echo" -> ok(id, buildJsonObject {
                            putJsonArray("content") {
                                add(buildJsonObject { put("type", "text"); put("text", "привет") })
                                add(buildJsonObject { put("type", "text"); put("text", "мир") })
                            }
                            put("isError", false)
                        })
                        "fail" -> ok(id, buildJsonObject {
                            putJsonArray("content") { add(buildJsonObject { put("type", "text"); put("text", "boom") }) }
                            put("isError", true)
                        })
                        else -> rpcError(id, -32000, "tool exploded")
                    }
                }
                else -> rpcError(id, -32601, "Method not found")
            }
        }
        val client = McpClient({ transport })

        client.connect()
        assertEquals("fake-server", client.serverInfo!!["name"]!!.jsonPrimitive.content)
        assertTrue(client.serverCapabilities!!.containsKey("tools"))
        assertEquals(1, transport.notifications.size)
        assertEquals("notifications/initialized", transport.notifications[0].method())
        assertFalse(transport.notifications[0].containsKey("id"))
        assertEquals("2025-06-18", transport.exchanges[0]["params"]!!.jsonObject["protocolVersion"]!!.jsonPrimitive.content)

        val tools = client.listTools()
        assertEquals(listOf("first", "second"), tools.map { it.name })
        assertEquals("desc-first", tools[0].description)
        assertEquals("object", tools[0].inputSchema["type"]!!.jsonPrimitive.content)
        val listRequests = transport.exchanges.filter { it.method() == "tools/list" }
        assertEquals(2, listRequests.size)
        assertEquals("page-2", listRequests[1]["params"]!!.jsonObject["cursor"]!!.jsonPrimitive.content)

        assertEquals(ToolCallResult.Success("привет\nмир"), client.callTool("echo", buildJsonObject { put("x", 1) }))
        assertEquals(ToolCallResult.Failure("boom"), client.callTool("fail", buildJsonObject { }))
        val callRequest = transport.exchanges.last { it.method() == "tools/call" }
        assertEquals("fail", callRequest["params"]!!.jsonObject["name"]!!.jsonPrimitive.content)

        val error = assertThrows(McpException::class.java) {
            runBlocking { client.callTool("broken", buildJsonObject { }) }
        }
        assertTrue(error.message!!.contains("-32000"))
        assertTrue(error.message!!.contains("tool exploded"))
        client.close()
        assertTrue(transport.closed)
    }

    @Test
    fun `reconnects once on transport failure`() = runBlocking {
        val transports = mutableListOf<FakeTransport>()
        var created = 0
        val client = McpClient(
            transportFactory = {
                created++
                val attempt = created
                FakeTransport { payload ->
                    val id = payload["id"] as? JsonPrimitive
                    when (payload.method()) {
                        "initialize" -> ok(id, initResult())
                        "tools/list" -> {
                            if (attempt == 1) throw IOException("connection reset")
                            ok(id, toolsResult("after-reconnect"))
                        }
                        else -> rpcError(id, -32601, "Method not found")
                    }
                }.also { transports += it }
            },
        )

        val tools = client.listTools()

        assertEquals(listOf("after-reconnect"), tools.map { it.name })
        assertEquals(2, created)
        assertTrue(transports[0].closed)
        assertEquals(1, transports[1].exchanges.count { it.method() == "initialize" })
        assertEquals(1, transports[1].notifications.count { it.method() == "notifications/initialized" })
        assertEquals(listOf("initialize", "tools/list"), transports[0].exchanges.map { it.method() })
        assertEquals(listOf("initialize", "tools/list"), transports[1].exchanges.map { it.method() })
        client.close()
    }

    @Test
    fun `registers namespaced tools into the registry`() = runBlocking {
        val calls = mutableListOf<String>()
        val transport = FakeTransport { payload ->
            val id = payload["id"] as? JsonPrimitive
            when (payload.method()) {
                "initialize" -> ok(id, initResult())
                "tools/list" -> ok(id, toolsResult("fetch_and_rank"))
                "tools/call" -> {
                    val params = payload["params"]!!.jsonObject
                    val name = params["name"]!!.jsonPrimitive.content
                    calls += name
                    if (name == "fetch_and_rank") {
                        ok(id, buildJsonObject {
                            putJsonArray("content") { add(buildJsonObject { put("type", "text"); put("text", "ranked-result") }) }
                            put("isError", false)
                        })
                    } else {
                        ok(id, buildJsonObject {
                            putJsonArray("content") { add(buildJsonObject { put("type", "text"); put("text", "bad request") }) }
                            put("isError", true)
                        })
                    }
                }
                else -> rpcError(id, -32601, "Method not found")
            }
        }
        val client = McpClient({ transport })
        val registry = ToolRegistry()
        registry.register(ToolSpec("local", "local tool", buildJsonObject { }), ToolHandler { ToolCallResult.Success("local") })

        client.registerTools(registry, "arxiv")

        assertTrue(registry.contains("arxiv.fetch_and_rank"))
        val spec = registry.specs().first { it.name == "arxiv.fetch_and_rank" }
        assertEquals("desc-fetch_and_rank", spec.description)
        val result = registry.call("arxiv.fetch_and_rank", buildJsonObject { put("categories", "cs.LG") })
        assertEquals(ToolCallResult.Success("ranked-result"), result)
        assertEquals(listOf("fetch_and_rank"), calls)
        assertEquals("local", (registry.call("local", buildJsonObject { }) as ToolCallResult.Success).content)
        client.close()
    }
}
