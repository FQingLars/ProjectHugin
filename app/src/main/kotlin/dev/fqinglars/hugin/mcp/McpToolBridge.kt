package dev.fqinglars.hugin.mcp

import dev.fqinglars.hugin.agent.ToolHandler
import dev.fqinglars.hugin.agent.ToolRegistry
import dev.fqinglars.hugin.agent.ToolSpec

/**
 * Fetches the server's tools and registers them in the local registry under `namespace`
 * (for example namespace "arxiv" exposes `arxiv.fetch_and_rank`).
 */
suspend fun McpClient.registerTools(registry: ToolRegistry, namespace: String = "") {
    registerTools(registry, namespace, listTools())
}

internal fun McpClient.registerTools(registry: ToolRegistry, namespace: String, tools: List<RemoteMcpTool>) {
    val prefix = namespace.trim().trimEnd('.')
    val names = tools.map { if (prefix.isEmpty()) it.name else prefix + "." + it.name }
    require(names.all { it.isNotBlank() && !registry.contains(it) } && names.toSet().size == names.size) {
        "MCP tools contain blank or duplicate names in namespace " + namespace
    }
    for ((registeredName, tool) in names.zip(tools)) {
        val remoteName = tool.name
        registry.register(
            ToolSpec(registeredName, tool.description, tool.inputSchema),
            ToolHandler { arguments -> callTool(remoteName, arguments) },
        )
    }
}
