package dev.fqinglars.munin.tools

import dev.fqinglars.munin.memory.SystemClock
import dev.fqinglars.munin.memory.UuidIdGenerator
import dev.fqinglars.munin.model.MemoryItem
import dev.fqinglars.munin.model.MemoryKind
import dev.fqinglars.munin.model.MemoryQuery
import dev.fqinglars.munin.port.Clock
import dev.fqinglars.munin.port.EmbeddingProvider
import dev.fqinglars.munin.port.EpisodicStore
import dev.fqinglars.munin.port.IdGenerator
import dev.fqinglars.munin.port.MemoryRetriever
import dev.fqinglars.munin.port.PersonaStore
import dev.fqinglars.munin.port.VectorIndex
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

class MemoryToolCatalog(
    private val personaStore: PersonaStore,
    private val episodicStore: EpisodicStore,
    private val vectorIndex: VectorIndex,
    private val embeddingProvider: EmbeddingProvider,
    private val memoryRetriever: MemoryRetriever,
    private val clock: Clock = SystemClock,
    private val idGenerator: IdGenerator = UuidIdGenerator,
) {
    val tools: List<ToolDefinition> = listOf(
        ToolDefinition(REMEMBER, "Store a new memory.", rememberSchema(), ::remember),
        ToolDefinition(RECALL, "Search memories relevant to a query.", recallSchema(), ::recall),
        ToolDefinition(
            UPDATE_PROFILE,
            "Update the user persona. Facts and lists are merged by key; an empty list removes the key; rules replace the rules list.",
            updateProfileSchema(),
            ::updateProfile,
        ),
        ToolDefinition(FORGET, "Delete a memory by id.", forgetSchema(), ::forget),
    )
    private val byName = tools.associateBy { it.name }

    fun tool(name: String): ToolDefinition? = byName[name]

    fun call(name: String, arguments: JsonObject): ToolResult {
        val tool = byName[name] ?: return ToolResult.Failure("Unknown tool: " + name)
        return try {
            tool.handler(arguments)
        } catch (e: IllegalArgumentException) {
            ToolResult.Failure(e.message ?: "Invalid arguments")
        } catch (e: NoSuchElementException) {
            ToolResult.Failure(e.message ?: "Not found")
        }
    }

    private fun remember(args: JsonObject): ToolResult {
        requireKnownArgs(args, setOf("content", "kind", "tags", "importance", "metadata"))
        val content = args.requiredString("content")
        val kind = args["kind"]?.let { element ->
            val raw = element.asString("kind")
            MemoryKind.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
                ?: throw IllegalArgumentException("Unknown memory kind: " + raw)
        } ?: MemoryKind.EPISODE
        val tags = args["tags"]?.let { element ->
            if (element !is JsonArray) throw IllegalArgumentException("Argument 'tags' must be an array of strings")
            element.map { it.asString("tags") }.toSet()
        } ?: emptySet()
        val importance = args["importance"]?.let { element ->
            val value = element.asDouble("importance")
            if (value !in 0.0..1.0) throw IllegalArgumentException("Argument 'importance' must be between 0 and 1")
            value
        } ?: 0.5
        val metadata = args["metadata"]?.let { element ->
            if (element !is JsonObject) throw IllegalArgumentException("Argument 'metadata' must be an object of strings")
            element.mapValues { (key, value) ->
                if (value !is JsonPrimitive || !value.isString) {
                    throw IllegalArgumentException("Metadata value for '" + key + "' must be a string")
                }
                value.content
            }
        } ?: emptyMap()

        val item = MemoryItem(
            id = idGenerator.next(),
            kind = kind,
            content = content,
            metadata = metadata,
            tags = tags,
            importance = importance,
            createdAt = clock.now(),
        )
        episodicStore.save(item)
        val vector = embeddingProvider.embed(item.content)
        if (vector.isNotEmpty()) vectorIndex.upsert(item.id, vector)

        return ToolResult.Success(
            buildJsonObject {
                put("id", item.id)
                put("kind", item.kind.name.lowercase())
                put("createdAt", item.createdAt.toString())
            }.toString(),
        )
    }

    private fun recall(args: JsonObject): ToolResult {
        requireKnownArgs(args, setOf("query", "limit"))
        val query = args.requiredString("query")
        val limit = args.optionalInt("limit", default = 5, min = 1, max = 50)
        val memories = memoryRetriever.retrieve(MemoryQuery(query, limit))

        val payload = buildJsonObject {
            putJsonArray("memories") {
                memories.forEach { scored ->
                    add(
                        buildJsonObject {
                            put("id", scored.item.id)
                            put("kind", scored.item.kind.name.lowercase())
                            put("content", scored.item.content)
                            put("score", scored.score)
                            put("importance", scored.item.importance)
                            put("createdAt", scored.item.createdAt.toString())
                            putJsonArray("tags") { scored.item.tags.sorted().forEach { add(it) } }
                        },
                    )
                }
            }
        }
        return ToolResult.Success(payload.toString())
    }

    private fun updateProfile(args: JsonObject): ToolResult {
        requireKnownArgs(args, setOf("facts", "lists", "rules"))
        if (args.isEmpty()) throw IllegalArgumentException("No profile changes provided")

        val facts: Map<String, String>? = args["facts"]?.let { element ->
            if (element !is JsonObject) throw IllegalArgumentException("Argument 'facts' must be an object of strings")
            element.mapValues { (key, value) ->
                if (value !is JsonPrimitive || !value.isString) {
                    throw IllegalArgumentException("Argument 'facts' must be an object of strings; value for '" + key + "' is not a string")
                }
                value.content
            }
        }
        val lists: Map<String, List<String>>? = args["lists"]?.let { element ->
            if (element !is JsonObject) throw IllegalArgumentException("Argument 'lists' must be an object of string arrays")
            element.mapValues { (key, value) ->
                if (value !is JsonArray) {
                    throw IllegalArgumentException("Argument 'lists' must be an object of string arrays; value for '" + key + "' is not an array")
                }
                value.map { item ->
                    if (item !is JsonPrimitive || !item.isString) {
                        throw IllegalArgumentException("Argument 'lists' must be an object of string arrays; value for '" + key + "' contains a non-string")
                    }
                    item.content
                }
            }
        }
        val rules: List<String>? = args["rules"]?.let { element ->
            if (element !is JsonArray) throw IllegalArgumentException("Argument 'rules' must be an array of strings")
            element.map { item ->
                if (item !is JsonPrimitive || !item.isString) {
                    throw IllegalArgumentException("Argument 'rules' must be an array of strings")
                }
                item.content
            }
        }

        val updated = personaStore.update { current ->
            val mergedLists = current.lists.toMutableMap()
            lists?.forEach { (key, values) ->
                if (values.isEmpty()) mergedLists.remove(key) else mergedLists[key] = values
            }
            current.copy(
                facts = if (facts != null) current.facts + facts else current.facts,
                lists = mergedLists,
                rules = rules ?: current.rules,
            )
        }
        return ToolResult.Success(
            buildJsonObject {
                put("version", updated.version)
                put("updatedAt", updated.updatedAt.toString())
            }.toString(),
        )
    }

    private fun forget(args: JsonObject): ToolResult {
        requireKnownArgs(args, setOf("id"))
        val id = args.requiredString("id")
        if (!episodicStore.delete(id)) throw NoSuchElementException("Memory not found: " + id)
        vectorIndex.remove(id)
        return ToolResult.Success(
            buildJsonObject {
                put("removed", true)
                put("id", id)
            }.toString(),
        )
    }

    private fun rememberSchema(): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("content") {
                put("type", "string")
                put("description", "Text to remember.")
            }
            putJsonObject("kind") {
                put("type", "string")
                putJsonArray("enum") { MemoryKind.entries.forEach { add(it.name.lowercase()) } }
                put("default", "episode")
            }
            putJsonObject("tags") {
                put("type", "array")
                putJsonObject("items") { put("type", "string") }
            }
            putJsonObject("importance") {
                put("type", "number")
                put("minimum", 0.0)
                put("maximum", 1.0)
                put("default", 0.5)
            }
            putJsonObject("metadata") {
                put("type", "object")
                putJsonObject("additionalProperties") { put("type", "string") }
            }
        }
        putJsonArray("required") { add("content") }
        put("additionalProperties", false)
    }

    private fun recallSchema(): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("query") { put("type", "string") }
            putJsonObject("limit") {
                put("type", "integer")
                put("minimum", 1)
                put("maximum", 50)
                put("default", 5)
            }
        }
        putJsonArray("required") { add("query") }
        put("additionalProperties", false)
    }

    private fun updateProfileSchema(): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("facts") {
                put("type", "object")
                putJsonObject("additionalProperties") { put("type", "string") }
            }
            putJsonObject("lists") {
                put("type", "object")
                putJsonObject("additionalProperties") {
                    put("type", "array")
                    putJsonObject("items") { put("type", "string") }
                }
            }
            putJsonObject("rules") {
                put("type", "array")
                putJsonObject("items") { put("type", "string") }
            }
        }
        put("additionalProperties", false)
    }

    private fun forgetSchema(): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("id") { put("type", "string") }
        }
        putJsonArray("required") { add("id") }
        put("additionalProperties", false)
    }

    private fun requireKnownArgs(args: JsonObject, allowed: Set<String>) {
        val unknown = args.keys.filter { it !in allowed }
        if (unknown.isNotEmpty()) throw IllegalArgumentException("Unknown argument(s): " + unknown.joinToString(", "))
    }

    private fun JsonObject.requiredString(name: String): String {
        val element = this[name] ?: throw IllegalArgumentException("Missing required argument: " + name)
        val value = element.asString(name)
        if (value.isBlank()) throw IllegalArgumentException("Argument '" + name + "' must not be blank")
        return value
    }

    private fun JsonObject.optionalInt(name: String, default: Int, min: Int, max: Int): Int {
        val element = this[name] ?: return default
        val value = element.asInt(name)
        if (value !in min..max) throw IllegalArgumentException("Argument '" + name + "' must be between " + min + " and " + max)
        return value
    }

    private fun JsonElement.asString(name: String): String {
        if (this !is JsonPrimitive || !isString) throw IllegalArgumentException("Argument '" + name + "' must be a string")
        return content
    }

    private fun JsonElement.asDouble(name: String): Double {
        if (this !is JsonPrimitive || isString) throw IllegalArgumentException("Argument '" + name + "' must be a number")
        return doubleOrNull ?: throw IllegalArgumentException("Argument '" + name + "' must be a number")
    }

    private fun JsonElement.asInt(name: String): Int {
        if (this !is JsonPrimitive || isString) throw IllegalArgumentException("Argument '" + name + "' must be an integer")
        return intOrNull ?: throw IllegalArgumentException("Argument '" + name + "' must be an integer")
    }

    companion object {
        const val REMEMBER = "munin.remember"
        const val RECALL = "munin.recall"
        const val UPDATE_PROFILE = "munin.update_profile"
        const val FORGET = "munin.forget"
    }
}
