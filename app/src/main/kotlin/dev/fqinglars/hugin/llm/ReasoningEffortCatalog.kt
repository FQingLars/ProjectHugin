package dev.fqinglars.hugin.llm

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

internal class ReasoningEffortCatalog(json: String) {
    private val providers = Json.parseToJsonElement(json) as JsonObject

    fun levels(providerId: String, modelId: String): List<String>? =
        (providers[providerId] as? JsonObject)?.get(modelId).effortValues()
}

internal fun JsonElement?.effortValues(): List<String>? =
    (this as? JsonArray)?.mapNotNull { value ->
        (value as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
            ?.trim()?.takeIf { it.isNotEmpty() }
    }?.distinct()
