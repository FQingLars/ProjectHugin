package dev.fqinglars.hugin.llm

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

data class ModelOption(
    val id: String,
    val label: String = id,
    val reasoningEfforts: List<String>? = null,
)

class ModelCatalogException(message: String) : Exception(message)

class ModelCatalogClient(
    private val httpClient: OkHttpClient = defaultHttpClient(),
) {
    suspend fun listModels(baseUrl: String, apiKey: String = ""): List<ModelOption> = withContext(Dispatchers.IO) {
        val normalized = baseUrl.trim().trimEnd('/')
        if (normalized.isEmpty()) throw ModelCatalogException("Не указан Base URL провайдера")
        val builder = Request.Builder()
            .url(normalized + "/models")
            .header("Accept", "application/json")
            .header("User-Agent", "Hugin/0.1.0")
            .get()
        if (apiKey.isNotBlank()) {
            builder.header("Authorization", "Bearer " + apiKey.trim())
        }
        val response = try {
            httpClient.newCall(builder.build()).execute()
        } catch (e: IOException) {
            throw ModelCatalogException("Не удалось подключиться к провайдеру: " + (e.message ?: "сеть недоступна"))
        }
        response.use { result ->
            val body = result.body?.string().orEmpty()
            if (!result.isSuccessful) {
                throw ModelCatalogException("Провайдер вернул HTTP " + result.code)
            }
            parseModels(body)
        }
    }

    private fun parseModels(body: String): List<ModelOption> {
        val root = try {
            Json.parseToJsonElement(body)
        } catch (_: Exception) {
            throw ModelCatalogException("Ответ провайдера не является JSON")
        }
        val array = when {
            root is JsonObject -> root["data"] as? JsonArray ?: root["models"] as? JsonArray
            root is JsonArray -> root
            else -> null
        } ?: throw ModelCatalogException("В ответе провайдера нет списка моделей")

        val options = array.mapNotNull { element -> toModelOption(element) }
            .distinctBy { it.id }
            .sortedBy { it.id.lowercase() }
        if (options.isEmpty()) throw ModelCatalogException("Провайдер вернул пустой список моделей")
        return options
    }

    private fun toModelOption(element: JsonElement): ModelOption? {
        val obj = element as? JsonObject ?: return null
        val id = obj["id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (id.isEmpty()) return null
        val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        return ModelOption(
            id = id,
            label = if (name.isEmpty()) id else name + " · " + id,
            reasoningEfforts = parseReasoningEfforts(obj),
        )
    }

    private fun parseReasoningEfforts(model: JsonObject): List<String>? {
        model["reasoning_efforts"].effortValues()?.let { return it }
        val effort = model["effort"] as? JsonObject
        effort?.get("supported_levels").effortValues()?.let { return it }
        val reasoning = model["reasoning"] as? JsonObject
        if (reasoning != null) {
            val supported = reasoning["supported_efforts"]
            val values = if (supported == JsonNull) OPENROUTER_EFFORTS else supported.effortValues()
            val mandatory = (reasoning["mandatory"] as? JsonPrimitive)?.booleanOrNull == true
            return values.orEmpty().filterNot { mandatory && it == "none" }
        }
        val options = model["reasoning_options"] as? JsonArray ?: return null
        val entry = options.filterIsInstance<JsonObject>()
            .firstOrNull { (it["type"] as? JsonPrimitive)?.contentOrNull == "effort" }
        return entry?.get("values").effortValues().orEmpty()
    }

    companion object {
        private val OPENROUTER_EFFORTS = listOf("max", "xhigh", "high", "medium", "low", "minimal", "none")

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
