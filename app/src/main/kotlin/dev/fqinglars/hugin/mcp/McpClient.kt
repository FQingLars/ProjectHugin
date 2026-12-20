package dev.fqinglars.hugin.mcp

import dev.fqinglars.hugin.agent.ToolCallResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.Closeable

data class RemoteMcpTool(
    val name: String,
    val description: String,
    val inputSchema: JsonObject,
)

class McpClient(
    private val transportFactory: () -> McpTransport,
    private val protocolVersion: String = "2025-06-18",
    private val clientName: String = "hugin",
    private val clientVersion: String = "0.1.0",
) : Closeable {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val mutex = Mutex()
    private var transport: McpTransport? = null
    private var initialized = false
    private var nextId = 1L

    var serverInfo: JsonObject? = null
        private set
    var serverCapabilities: JsonObject? = null
        private set

    suspend fun connect() = mutex.withLock { connectLocked() }

    suspend fun listTools(): List<RemoteMcpTool> = mutex.withLock {
        val tools = ArrayList<RemoteMcpTool>()
        var cursor: String? = null
        do {
            val params = buildJsonObject {
                if (!cursor.isNullOrBlank()) put("cursor", cursor)
            }
            val result = requestLocked("tools/list", params)
            val array = result["tools"] as? JsonArray ?: JsonArray(emptyList())
            for (element in array) {
                val tool = element as? JsonObject ?: continue
                val name = (tool["name"] as? JsonPrimitive)?.contentOrNull ?: continue
                val description = (tool["description"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val schema = tool["inputSchema"] as? JsonObject ?: JsonObject(emptyMap())
                tools += RemoteMcpTool(name, description, schema)
            }
            cursor = (result["nextCursor"] as? JsonPrimitive)?.contentOrNull
        } while (!cursor.isNullOrBlank())
        tools
    }

    suspend fun callTool(name: String, arguments: JsonObject): ToolCallResult = mutex.withLock {
        val result = requestLocked(
            "tools/call",
            buildJsonObject {
                put("name", name)
                put("arguments", arguments)
            },
        )
        val isError = (result["isError"] as? JsonPrimitive)?.booleanOrNull == true
        val content = result["content"] as? JsonArray
        val textParts = content?.mapNotNull { element ->
            val part = element as? JsonObject ?: return@mapNotNull null
            val type = (part["type"] as? JsonPrimitive)?.contentOrNull
            if (type == "text") (part["text"] as? JsonPrimitive)?.contentOrNull else null
        }.orEmpty()
        val text = if (textParts.isNotEmpty()) textParts.joinToString("\n") else result.toString()
        if (isError) ToolCallResult.Failure(text) else ToolCallResult.Success(text)
    }

    override fun close() {
        runCatching { transport?.close() }
        transport = null
        initialized = false
    }

    private suspend fun connectLocked() {
        if (initialized) return
        val current = transport ?: transportFactory().also { transport = it }
        try {
            val params = buildJsonObject {
                put("protocolVersion", protocolVersion)
                putJsonObject("capabilities") { }
                putJsonObject("clientInfo") {
                    put("name", clientName)
                    put("version", clientVersion)
                }
            }
            val response = current.exchange(requestEnvelope(nextId++, "initialize", params))
            val result = extractResult(response)
            serverInfo = result["serverInfo"] as? JsonObject
            serverCapabilities = result["capabilities"] as? JsonObject
            current.notify(notificationEnvelope("notifications/initialized", null))
            initialized = true
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            runCatching { current.close() }
            transport = null
            initialized = false
            throw e
        }
    }

    private suspend fun requestLocked(method: String, params: JsonObject?): JsonObject {
        connectLocked()
        val response = exchangeWithReconnect(method, params)
        return extractResult(response)
    }

    private suspend fun exchangeWithReconnect(method: String, params: JsonObject?): JsonObject {
        val id = nextId++
        return try {
            transport!!.exchange(requestEnvelope(id, method, params))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Reconnect once and retry the request on a fresh transport only for transport failures.
            runCatching { transport?.close() }
            transport = null
            initialized = false
            connectLocked()
            val retryId = nextId++
            transport!!.exchange(requestEnvelope(retryId, method, params))
        }
    }

    private fun requestEnvelope(id: Long, method: String, params: JsonObject?): JsonObject = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        put("method", method)
        if (params != null) put("params", params)
    }

    private fun notificationEnvelope(method: String, params: JsonObject?): JsonObject = buildJsonObject {
        put("jsonrpc", "2.0")
        put("method", method)
        if (params != null) put("params", params)
    }

    private fun extractResult(response: JsonObject): JsonObject {
        val error = response["error"]
        if (error is JsonObject) {
            val code = (error["code"] as? JsonPrimitive)?.contentOrNull ?: "?"
            val message = (error["message"] as? JsonPrimitive)?.contentOrNull ?: "Unknown error"
            val data = (error["data"] as? JsonPrimitive)?.contentOrNull
            throw McpException("MCP error " + code + ": " + message + (if (data != null) " (" + data + ")" else ""))
        }
        return response["result"] as? JsonObject ?: JsonObject(emptyMap())
    }
}
