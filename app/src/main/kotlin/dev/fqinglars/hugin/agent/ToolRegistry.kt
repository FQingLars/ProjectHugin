package dev.fqinglars.hugin.agent

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject

data class ToolSpec(
    val name: String,
    val description: String,
    val inputSchema: JsonObject,
)

sealed interface ToolCallResult {
    data class Success(val content: String) : ToolCallResult
    data class Failure(val error: String) : ToolCallResult
}

fun interface ToolHandler {
    suspend fun invoke(arguments: JsonObject): ToolCallResult
}

class ToolRegistry {
    private data class Entry(val spec: ToolSpec, val handler: ToolHandler)

    private val entries = LinkedHashMap<String, Entry>()

    @Synchronized
    fun register(spec: ToolSpec, handler: ToolHandler) {
        require(spec.name.isNotBlank()) { "Tool name must not be blank" }
        require(spec.name !in entries) { "Tool already registered: " + spec.name }
        entries[spec.name] = Entry(spec, handler)
    }

    @Synchronized
    fun specs(): List<ToolSpec> = entries.values.map { it.spec }

    @Synchronized
    fun contains(name: String): Boolean = name in entries

    suspend fun call(name: String, arguments: JsonObject): ToolCallResult {
        val entry = synchronized(entries) { entries[name] } ?: return ToolCallResult.Failure("Unknown tool: " + name)
        return try {
            entry.handler.invoke(arguments)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalArgumentException) {
            ToolCallResult.Failure(e.message ?: "Invalid arguments")
        } catch (e: NoSuchElementException) {
            ToolCallResult.Failure(e.message ?: "Not found")
        } catch (e: RuntimeException) {
            ToolCallResult.Failure("Tool '" + name + "' failed: " + (e.message ?: e::class.simpleName))
        }
    }
}
