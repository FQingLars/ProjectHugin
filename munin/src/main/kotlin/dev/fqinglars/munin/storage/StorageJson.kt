package dev.fqinglars.munin.storage

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

internal object StorageJson {
    fun encodeStringMap(map: Map<String, String>): String =
        buildJsonObject { map.forEach { (key, value) -> put(key, value) } }.toString()

    fun decodeStringMap(json: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        parseObject(json).forEach { (key, value) -> result[key] = requireString(value, "string map", key) }
        return result
    }

    fun encodeStringListMap(map: Map<String, List<String>>): String =
        buildJsonObject {
            map.forEach { (key, values) ->
                put(key, buildJsonArray { values.forEach { add(it) } })
            }
        }.toString()

    fun decodeStringListMap(json: String): Map<String, List<String>> {
        val result = LinkedHashMap<String, List<String>>()
        parseObject(json).forEach { (key, value) ->
            val array = value as? JsonArray ?: throw IllegalStateException("Invalid list map value for '" + key + "'")
            result[key] = array.mapIndexed { index, item -> requireString(item, "list '" + key + "'", index.toString()) }
        }
        return result
    }

    fun encodeStringList(list: List<String>): String =
        buildJsonArray { list.forEach { add(it) } }.toString()

    fun decodeStringList(json: String): List<String> =
        parse(json).jsonArray.mapIndexed { index, item -> requireString(item, "list", index.toString()) }

    fun encodeStringSet(values: Set<String>): String =
        buildJsonArray { values.sorted().forEach { add(it) } }.toString()

    fun decodeStringSet(json: String): Set<String> =
        parse(json).jsonArray.mapIndexed { index, item -> requireString(item, "set", index.toString()) }.toSet()

    private fun parse(json: String): JsonElement = Json.parseToJsonElement(json)

    private fun parseObject(json: String): JsonObject =
        parse(json) as? JsonObject ?: throw IllegalStateException("Expected JSON object, got: " + json)

    private fun requireString(element: JsonElement, context: String, key: String): String {
        val primitive = element as? JsonPrimitive
        if (primitive == null || !primitive.isString) {
            throw IllegalStateException("Invalid " + context + " value for '" + key + "'")
        }
        return primitive.content
    }
}
