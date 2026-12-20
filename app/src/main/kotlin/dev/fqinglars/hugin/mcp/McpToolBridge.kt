package dev.fqinglars.hugin.mcp

import dev.fqinglars.hugin.agent.ToolHandler
import dev.fqinglars.hugin.agent.ToolRegistry
import dev.fqinglars.hugin.agent.ToolSpec

/**
 * Fetches the server's tools and registers them in the local registry under `namespace`
 * (for example namespace "arxiv" exposes `arxiv.fetch_and_rank`).
 */
suspend fun McpClient.registerTools(registry: ToolRegistry, namespace: String = "") {
    val prefix = namespace.trim().trimEnd('.')
    for (tool in listTools()) {
        val registeredName = if (prefix.isEmpty()) tool.name else prefix + "." + tool.name
        val remoteName = tool.name
        registry.register(
            ToolSpec(registeredName, tool.description, tool.inputSchema),
            ToolHandler { arguments -> callTool(remoteName, arguments) },
        )
    }
}
