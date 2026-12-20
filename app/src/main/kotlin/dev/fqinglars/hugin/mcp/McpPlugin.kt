package dev.fqinglars.hugin.mcp

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class McpPluginManifest(
    val id: String,
    val name: String,
    val description: String = "",
    val namespace: String,
    val url: String,
    val requiresToken: Boolean = false,
)

@Serializable
data class InstalledMcpPlugin(
    val id: String,
    val name: String,
    val description: String = "",
    val namespace: String,
    val url: String,
    val authToken: String = "",
    val enabled: Boolean = true,
    val requiresToken: Boolean = false,
)

fun McpPluginManifest.installed(enabled: Boolean = true): InstalledMcpPlugin = InstalledMcpPlugin(
    id = id,
    name = name,
    description = description,
    namespace = namespace,
    url = url,
    enabled = enabled,
    requiresToken = requiresToken,
)

object McpPluginCatalog {
    private val json = Json { ignoreUnknownKeys = true }

    fun load(context: Context, assetName: String = "mcp-plugins.json"): List<McpPluginManifest> {
        val raw = runCatching {
            context.assets.open(assetName).bufferedReader().use { it.readText() }
        }.getOrNull() ?: return emptyList()
        return parse(raw)
    }

    fun parse(raw: String): List<McpPluginManifest> = try {
        json.decodeFromString<List<McpPluginManifest>>(raw)
    } catch (_: Exception) {
        emptyList()
    }
}

object McpPluginCodec {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(plugins: List<InstalledMcpPlugin>): String = json.encodeToString(plugins)

    fun decode(raw: String?): List<InstalledMcpPlugin> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            json.decodeFromString<List<InstalledMcpPlugin>>(raw)
        } catch (_: Exception) {
            emptyList()
        }
    }
}
