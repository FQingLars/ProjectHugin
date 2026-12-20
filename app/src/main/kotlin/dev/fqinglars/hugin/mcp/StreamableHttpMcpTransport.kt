package dev.fqinglars.hugin.mcp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException

class StreamableHttpMcpTransport(
    endpoint: String,
    private val httpClient: OkHttpClient = OkHttpClient(),
    private val extraHeaders: Map<String, String> = emptyMap(),
    private val timeoutMillis: Long = 30_000L,
) : McpTransport {
    private val url: HttpUrl = endpoint.toHttpUrl()
    private val json = Json { ignoreUnknownKeys = true }
    @Volatile
    private var sessionId: String? = null

    override suspend fun exchange(payload: JsonObject): JsonObject = withContext(Dispatchers.IO) {
        val call = httpClient.newCall(buildRequest(payload))
        try {
            call.execute().use { response ->
                captureSession(response)
                if (!response.isSuccessful) {
                    throw McpException(
                        "HTTP " + response.code + " from MCP server: " + response.body?.string().orEmpty().take(300),
                    )
                }
                val contentType = response.header("Content-Type").orEmpty()
                val body = response.body ?: throw McpException("Empty MCP response")
                if (contentType.contains("text/event-stream", ignoreCase = true)) {
                    readSseResponse(body.source(), payload["id"])
                } else {
                    val text = body.string()
                    if (text.isBlank()) throw McpException("Empty MCP response")
                    try {
                        json.parseToJsonElement(text) as? JsonObject ?: throw McpException("MCP response is not a JSON object")
                    } catch (e: SerializationException) {
                        throw McpException("Invalid MCP JSON: " + e.message, e)
                    }
                }
            }
        } catch (e: IOException) {
            throw McpException("MCP HTTP request failed: " + e.message, e)
        }
    }

    override suspend fun notify(payload: JsonObject) {
        withContext(Dispatchers.IO) {
            val call = httpClient.newCall(buildRequest(payload))
            try {
                call.execute().use { response ->
                    captureSession(response)
                    if (!response.isSuccessful) {
                        throw McpException(
                            "HTTP " + response.code + " from MCP server: " + response.body?.string().orEmpty().take(300),
                        )
                    }
                    response.body?.close()
                }
            } catch (e: IOException) {
                throw McpException("MCP HTTP notification failed: " + e.message, e)
            }
        }
    }

    override fun close() {
        sessionId = null
    }

    private fun buildRequest(payload: JsonObject): Request {
        val builder = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
        sessionId?.let { builder.header("Mcp-Session-Id", it) }
        extraHeaders.forEach { (name, value) -> builder.header(name, value) }
        return builder.build()
    }

    private fun captureSession(response: Response) {
        response.header("Mcp-Session-Id")?.takeIf { it.isNotBlank() }?.let { sessionId = it }
    }

    private fun readSseResponse(source: okio.BufferedSource, expectedId: kotlinx.serialization.json.JsonElement?): JsonObject {
        val dataLines = ArrayList<String>()
        fun takeResponse(): JsonObject? {
            if (dataLines.isEmpty()) return null
            val data = dataLines.joinToString("\n").trim()
            dataLines.clear()
            if (data.isEmpty()) return null
            val parsed = json.parseToJsonElement(data) as? JsonObject ?: return null
            val id = parsed["id"]
            if (id == null || id is JsonNull) return null
            val expected = (expectedId as? JsonPrimitive)?.contentOrNull
            val actual = (id as? JsonPrimitive)?.contentOrNull
            return if (expected != null && actual == expected) parsed else null
        }
        while (true) {
            val line = source.readUtf8Line() ?: break
            when {
                line.isEmpty() -> takeResponse()?.let { return it }
                line.startsWith("data:") -> dataLines.add(line.removePrefix("data:").removePrefix(" "))
                else -> Unit
            }
        }
        return takeResponse() ?: throw McpException("No JSON-RPC response with id " + expectedId + " in SSE stream")
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
