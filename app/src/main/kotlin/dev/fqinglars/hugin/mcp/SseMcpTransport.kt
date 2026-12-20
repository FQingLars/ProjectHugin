package dev.fqinglars.hugin.mcp

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Legacy MCP SSE transport: opens a GET SSE stream, waits for the `endpoint` event,
 * posts JSON-RPC payloads to that endpoint and receives responses as `message` SSE events.
 */
class SseMcpTransport(
    endpoint: String,
    private val httpClient: OkHttpClient = OkHttpClient(),
    private val extraHeaders: Map<String, String> = emptyMap(),
    private val requestTimeoutMillis: Long = 30_000L,
) : McpTransport {
    private val url: HttpUrl = endpoint.toHttpUrl()
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JsonObject>>()
    private val endpointReady = CompletableDeferred<HttpUrl>()
    private val lock = Any()
    private var started = false
    @Volatile
    private var closed = false
    @Volatile
    private var messageEndpoint: HttpUrl? = null
    @Volatile
    private var eventCall: Call? = null

    override suspend fun exchange(payload: JsonObject): JsonObject {
        ensureStarted()
        val id = (payload["id"] as? JsonPrimitive)?.contentOrNull
            ?: throw McpException("JSON-RPC request is missing id")
        val deferred = CompletableDeferred<JsonObject>()
        pending[id] = deferred
        try {
            post(payload, "message")
            return withTimeout(requestTimeoutMillis) { deferred.await() }
        } finally {
            pending.remove(id)
        }
    }

    override suspend fun notify(payload: JsonObject) {
        ensureStarted()
        post(payload, "notification")
    }

    override fun close() {
        closed = true
        eventCall?.cancel()
        scope.cancel()
        val error = McpException("MCP SSE transport closed")
        endpointReady.completeExceptionally(error)
        pending.values.forEach { it.completeExceptionally(error) }
        pending.clear()
        messageEndpoint = null
    }

    private suspend fun ensureStarted() {
        if (closed) throw McpException("MCP SSE transport is closed")
        synchronized(lock) {
            if (!started) {
                started = true
                startReader()
            }
        }
        try {
            withTimeout(requestTimeoutMillis) { endpointReady.await() }
        } catch (e: Exception) {
            throw McpException("MCP SSE endpoint was not announced: " + (e.message ?: "timeout"), e)
        }
    }

    private fun startReader() {
        val builder = Request.Builder().url(url).header("Accept", "text/event-stream").get()
        extraHeaders.forEach { (name, value) -> builder.header(name, value) }
        val call = httpClient.newCall(builder.build())
        eventCall = call
        scope.launch {
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        val error = McpException("MCP SSE HTTP " + response.code)
                        endpointReady.completeExceptionally(error)
                        failPending(error)
                        return@use
                    }
                    val source = response.body?.source()
                    if (source == null) {
                        val error = McpException("Empty MCP SSE response")
                        endpointReady.completeExceptionally(error)
                        failPending(error)
                        return@use
                    }
                    var eventName = "message"
                    val dataLines = ArrayList<String>()
                    fun dispatch() {
                        if (dataLines.isEmpty()) {
                            eventName = "message"
                            return
                        }
                        val data = dataLines.joinToString("\n").trim()
                        dataLines.clear()
                        val name = eventName
                        eventName = "message"
                        if (data.isEmpty()) return
                        when (name) {
                            "endpoint" -> {
                                val resolved = url.resolve(data)
                                if (resolved == null) {
                                    endpointReady.completeExceptionally(McpException("Invalid SSE endpoint: " + data))
                                } else {
                                    messageEndpoint = resolved
                                    endpointReady.complete(resolved)
                                }
                            }
                            "message" -> {
                                val parsed = try {
                                    json.parseToJsonElement(data) as? JsonObject
                                } catch (_: Exception) {
                                    null
                                }
                                val id = (parsed?.get("id") as? JsonPrimitive)?.contentOrNull
                                if (parsed != null && id != null) {
                                    pending.remove(id)?.complete(parsed)
                                }
                            }
                            else -> Unit
                        }
                    }
                    while (true) {
                        val line = source.readUtf8Line() ?: break
                        when {
                            line.isEmpty() -> dispatch()
                            line.startsWith("event:") -> eventName = line.removePrefix("event:").trim()
                            line.startsWith("data:") -> dataLines.add(line.removePrefix("data:").removePrefix(" "))
                            line.startsWith(":") -> Unit
                            else -> Unit
                        }
                    }
                    dispatch()
                    if (!closed) {
                        val error = McpException("MCP SSE stream ended")
                        endpointReady.completeExceptionally(error)
                        failPending(error)
                    }
                }
            } catch (e: Exception) {
                if (!closed) {
                    val error = McpException("MCP SSE stream failed: " + (e.message ?: e::class.simpleName), e)
                    endpointReady.completeExceptionally(error)
                    failPending(error)
                }
            }
        }
    }

    private fun failPending(error: McpException) {
        pending.values.forEach { it.completeExceptionally(error) }
        pending.clear()
    }

    private suspend fun post(payload: JsonObject, kind: String) {
        val target = messageEndpoint ?: throw McpException("MCP SSE endpoint is not ready")
        val builder = Request.Builder()
            .url(target)
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
        extraHeaders.forEach { (name, value) -> builder.header(name, value) }
        withContext(Dispatchers.IO) {
            try {
                httpClient.newCall(builder.build()).execute().use { response ->
                    if (!response.isSuccessful) {
                        val text = response.body?.string().orEmpty().take(300)
                        val error = McpException("MCP SSE " + kind + " HTTP " + response.code + ": " + text)
                        val id = (payload["id"] as? JsonPrimitive)?.contentOrNull
                        if (id != null) pending.remove(id)?.completeExceptionally(error)
                        throw error
                    }
                    response.body?.close()
                }
            } catch (e: IOException) {
                val error = McpException("MCP SSE " + kind + " failed: " + e.message, e)
                val id = (payload["id"] as? JsonPrimitive)?.contentOrNull
                if (id != null) pending.remove(id)?.completeExceptionally(error)
                throw error
            }
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
