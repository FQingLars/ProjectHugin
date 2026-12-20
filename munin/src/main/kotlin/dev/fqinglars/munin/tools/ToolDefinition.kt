package dev.fqinglars.munin.tools

import kotlinx.serialization.json.JsonObject

data class ToolDefinition(
    val name: String,
    val description: String,
    val inputSchema: JsonObject,
    val handler: (JsonObject) -> ToolResult,
)

sealed interface ToolResult {
    data class Success(val content: String) : ToolResult
    data class Failure(val error: String) : ToolResult
}
