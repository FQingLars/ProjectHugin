package dev.fqinglars.hugin.agent

import dev.fqinglars.munin.tools.MemoryToolCatalog
import dev.fqinglars.munin.tools.ToolResult as MuninToolResult

fun MemoryToolCatalog.registerIn(registry: ToolRegistry) {
    val catalog = this
    tools.forEach { tool ->
        registry.register(
            ToolSpec(
                name = tool.name,
                description = tool.description,
                inputSchema = tool.inputSchema,
            ),
            ToolHandler { arguments ->
                when (val result = catalog.call(tool.name, arguments)) {
                    is MuninToolResult.Success -> ToolCallResult.Success(result.content)
                    is MuninToolResult.Failure -> ToolCallResult.Failure(result.error)
                }
            },
        )
    }
}
