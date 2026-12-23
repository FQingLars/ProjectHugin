package dev.fqinglars.hugin.agent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.TreeMap
import java.util.concurrent.TimeUnit

data class LlmProviderConfig(
    val id: String,
    val baseUrl: String,
    val model: String,
    val apiKey: String = "",
    val extraHeaders: Map<String, String> = emptyMap(),
    val timeoutSeconds: Long = 30,
    val sessionHeaderName: String? = null,
    val reasoningEffortInObject: Boolean = false,
) {
    init {
        require(id.isNotBlank()) { "Provider id must not be blank" }
        require(baseUrl.isNotBlank()) { "Provider baseUrl must not be blank" }
        require(model.isNotBlank()) { "Provider model must not be blank" }
        require(timeoutSeconds > 0) { "timeoutSeconds must be positive" }
    }

    fun chatCompletionsUrl(): String = baseUrl.trimEnd('/') + "/chat/completions"
}

class LlmRouter(
    private val providers: List<LlmProviderConfig>,
    baseHttpClient: OkHttpClient = OkHttpClient(),
) : LlmClient {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val clients: Map<String, OkHttpClient> = providers.associate { provider ->
        provider.id to baseHttpClient.newBuilder()
            .connectTimeout(provider.timeoutSeconds, TimeUnit.SECONDS)
            .readTimeout(provider.timeoutSeconds, TimeUnit.SECONDS)
            .writeTimeout(provider.timeoutSeconds, TimeUnit.SECONDS)
            .build()
    }

    init {
        require(providers.isNotEmpty()) { "At least one LLM provider must be configured" }
        require(providers.map { it.id }.distinct().size == providers.size) { "Provider ids must be unique" }
    }

    override fun stream(
        messages: List<LlmMessage>,
        tools: List<ToolSpec>,
        request: LlmRequest,
    ): Flow<LlmChunk> = channelFlow {
        val errors = ArrayList<String>()
        val toolNames = apiToolNames(messages, tools)
        val internalNames = toolNames.entries.associate { (internal, api) -> api to internal }
        for (provider in providers) {
            var emittedAny = false
            try {
                streamProvider(provider, messages, tools, request, toolNames).collect { chunk ->
                    emittedAny = true
                    val decoded = if (chunk is LlmChunk.ToolCall) {
                        chunk.copy(name = internalNames[chunk.name] ?: chunk.name)
                    } else {
                        chunk
                    }
                    send(decoded)
                }
                close()
                return@channelFlow
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (emittedAny) {
                    close(
                        LlmException(
                            "LLM provider '" + provider.id + "' failed mid-stream: " + (e.message ?: e::class.simpleName),
                            e,
                        ),
                    )
                    return@channelFlow
                }
                errors += provider.id + ": " + (e.message ?: e::class.simpleName)
            }
        }
        close(LlmException("All LLM providers failed: " + errors.joinToString("; ")))
    }

    private fun streamProvider(
        provider: LlmProviderConfig,
        messages: List<LlmMessage>,
        tools: List<ToolSpec>,
        request: LlmRequest,
        toolNames: Map<String, String>,
    ): Flow<LlmChunk> = channelFlow {
        val body = buildRequestBody(provider, messages, tools, request, toolNames).toString()
        val requestBuilder = Request.Builder()
            .url(provider.chatCompletionsUrl().toHttpUrl())
            .header("Accept", "text/event-stream")
            .header("Content-Type", "application/json")
            .header("User-Agent", USER_AGENT)
            .post(body.toRequestBody(JSON_MEDIA_TYPE))
        if (provider.apiKey.isNotBlank()) {
            requestBuilder.header("Authorization", "Bearer " + provider.apiKey)
        }
        provider.extraHeaders.forEach { (name, value) -> requestBuilder.header(name, value) }
        val sessionHeader = provider.sessionHeaderName?.trim().orEmpty()
        val sessionId = request.sessionId?.trim().orEmpty()
        if (sessionHeader.isNotEmpty() && sessionId.isNotEmpty()) {
            requestBuilder.header(sessionHeader, sessionId)
        }
        val call = clients.getValue(provider.id).newCall(requestBuilder.build())

        launch(Dispatchers.IO) {
            val toolCalls = TreeMap<Int, ToolCallBuilder>()
            var finishReason: String? = null
            var done = false
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        val errorBody = response.body?.string().orEmpty().take(500)
                        close(LlmException("HTTP " + response.code + " from " + provider.id + ": " + errorBody))
                        return@launch
                    }
                    val source = response.body?.source()
                    if (source == null) {
                        close(LlmException("Empty response from " + provider.id))
                        return@launch
                    }
                    val dataLines = ArrayList<String>()
                    suspend fun dispatchEvent() {
                        if (dataLines.isEmpty()) return
                        val data = dataLines.joinToString("\n").trim()
                        dataLines.clear()
                        if (data.isEmpty()) return
                        if (data == "[DONE]") {
                            done = true
                            return
                        }
                        val root = json.parseToJsonElement(data) as? JsonObject ?: return
                        val choices = root["choices"] as? kotlinx.serialization.json.JsonArray ?: return
                        for (choice in choices) {
                            val choiceObject = choice as? JsonObject ?: continue
                            val finish = choiceObject["finish_reason"]
                            if (finish is JsonPrimitive && finish.contentOrNull != null) {
                                finishReason = finish.contentOrNull
                            }
                            val delta = choiceObject["delta"] as? JsonObject ?: continue
                            val content = delta["content"]
                            if (content is JsonPrimitive && content.isString) {
                                val text = content.contentOrNull.orEmpty()
                                if (text.isNotEmpty()) send(LlmChunk.Text(text))
                            }
                            val toolCallArray = delta["tool_calls"] as? kotlinx.serialization.json.JsonArray ?: continue
                            for (toolCallElement in toolCallArray) {
                                val toolCallObject = toolCallElement as? JsonObject ?: continue
                                val index = (toolCallObject["index"] as? JsonPrimitive)?.intOrNull ?: 0
                                val builder = toolCalls.getOrPut(index) { ToolCallBuilder() }
                                val id = (toolCallObject["id"] as? JsonPrimitive)?.contentOrNull
                                if (!id.isNullOrEmpty()) builder.id = id
                                val function = toolCallObject["function"] as? JsonObject ?: continue
                                val name = (function["name"] as? JsonPrimitive)?.contentOrNull
                                if (!name.isNullOrEmpty()) builder.name.append(name)
                                val arguments = (function["arguments"] as? JsonPrimitive)?.contentOrNull
                                if (arguments != null) builder.arguments.append(arguments)
                            }
                        }
                    }
                    while (true) {
                        val line = source.readUtf8Line() ?: break
                        when {
                            line.isEmpty() -> {
                                dispatchEvent()
                                if (done) break
                            }
                            line.startsWith("data:") -> dataLines.add(line.removePrefix("data:").removePrefix(" "))
                            line.startsWith(":") -> Unit
                            else -> Unit
                        }
                    }
                    if (!done) dispatchEvent()
                    for ((index, builder) in toolCalls) {
                        val name = builder.name.toString()
                        if (name.isNotBlank()) {
                            val id = builder.id.ifEmpty { "call_" + index }
                            send(LlmChunk.ToolCall(id, name, builder.arguments.toString()))
                        }
                    }
                    send(LlmChunk.Done(finishReason))
                    close()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                if (call.isCanceled()) close() else close(LlmException("Network error with " + provider.id + ": " + e.message, e))
            } catch (e: Exception) {
                close(LlmException("Failed to parse SSE from " + provider.id + ": " + e.message, e))
            }
        }
        awaitClose { call.cancel() }
    }

    private fun apiToolNames(messages: List<LlmMessage>, tools: List<ToolSpec>): Map<String, String> {
        val names = tools.map { it.name }.toMutableSet()
        for (message in messages) {
            message.toolCalls.mapTo(names) { it.name }
            if (message.role == LlmRole.TOOL) message.name?.let { names.add(it) }
        }
        val reserved = names.filterTo(mutableSetOf(), API_TOOL_NAME::matches)
        return names.sorted().associateWith { name ->
            if (API_TOOL_NAME.matches(name)) {
                name
            } else {
                val base = INVALID_TOOL_NAME_CHAR.replace(name, "_").take(MAX_TOOL_NAME_LENGTH).ifEmpty { "tool" }
                var alias = base
                var next = 2
                while (!reserved.add(alias)) {
                    val suffix = "_" + next++
                    alias = base.take(MAX_TOOL_NAME_LENGTH - suffix.length) + suffix
                }
                alias
            }
        }
    }

    private fun buildRequestBody(
        provider: LlmProviderConfig,
        messages: List<LlmMessage>,
        tools: List<ToolSpec>,
        request: LlmRequest,
        toolNames: Map<String, String>,
    ): JsonObject {
        val messagesArray = buildJsonArray {
            for (message in messages) {
                add(
                    buildJsonObject {
                        put("role", message.role.name.lowercase())
                        if (message.role == LlmRole.ASSISTANT && message.toolCalls.isNotEmpty()) {
                            if (message.content.isBlank()) put("content", JsonNull) else put("content", message.content)
                            putJsonArray("tool_calls") {
                                message.toolCalls.forEach { call ->
                                    add(
                                        buildJsonObject {
                                            put("id", call.id)
                                            put("type", "function")
                                            putJsonObject("function") {
                                                put("name", toolNames.getValue(call.name))
                                                put("arguments", call.arguments)
                                            }
                                        },
                                    )
                                }
                            }
                        } else {
                            put("content", message.content)
                        }
                        if (message.role == LlmRole.TOOL) {
                            message.toolCallId?.let { put("tool_call_id", it) }
                            message.name?.let { put("name", toolNames.getValue(it)) }
                        }
                    },
                )
            }
        }
        return buildJsonObject {
            put("model", request.model ?: provider.model)
            put("stream", true)
            put("messages", messagesArray)
            request.temperature?.let { put("temperature", it) }
            request.maxTokens?.let { put("max_tokens", it) }
            request.reasoningEffort?.let { effort ->
                if (provider.reasoningEffortInObject) {
                    putJsonObject("reasoning") { put("effort", effort) }
                } else {
                    put("reasoning_effort", effort)
                }
            }
            if (tools.isNotEmpty()) {
                putJsonArray("tools") {
                    tools.forEach { spec ->
                        val name = toolNames.getValue(spec.name)
                        add(
                            buildJsonObject {
                                put("type", "function")
                                putJsonObject("function") {
                                    put("name", name)
                                    val description = if (name == spec.name) {
                                        spec.description
                                    } else {
                                        (spec.name + ". " + spec.description).trimEnd()
                                    }
                                    put("description", description)
                                    put("parameters", spec.inputSchema)
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    private class ToolCallBuilder {
        var id: String = ""
        val name = StringBuilder()
        val arguments = StringBuilder()
    }

    companion object {
        const val USER_AGENT = "Hugin/0.1.0"
        private const val MAX_TOOL_NAME_LENGTH = 64
        private val API_TOOL_NAME = Regex("[A-Za-z0-9_-]{1,$MAX_TOOL_NAME_LENGTH}")
        private val INVALID_TOOL_NAME_CHAR = Regex("[^A-Za-z0-9_-]")
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
