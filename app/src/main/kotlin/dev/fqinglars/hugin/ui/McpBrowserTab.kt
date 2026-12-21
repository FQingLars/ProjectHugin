package dev.fqinglars.hugin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.fqinglars.hugin.mcp.InstalledMcpPlugin
import dev.fqinglars.hugin.mcp.McpPluginCatalog
import dev.fqinglars.hugin.mcp.McpPluginManifest
import dev.fqinglars.hugin.settings.HuginSettingsStore
import java.util.UUID

@Composable
internal fun McpBrowserTab(settings: HuginSettingsStore) {
    val context = LocalContext.current
    val pluginCatalog = remember { McpPluginCatalog.load(context) }
    var installedPlugins by remember { mutableStateOf(settings.installedMcpPlugins()) }
    var customName by remember { mutableStateOf("") }
    var customNamespace by remember { mutableStateOf("") }
    var customUrl by remember { mutableStateOf("") }
    var customToken by remember { mutableStateOf("") }

    SectionTitle("MCP-ПЛАГИНЫ")
    DeviceHint(
        "Плагины можно устанавливать и отключать. Инструменты включённых плагинов подключаются к агенту при старте " +
            "голосовой сессии. Для сервера на компьютере используйте adb reverse или LAN-адрес.",
    )
    if (installedPlugins.isEmpty()) {
        DeviceHint("Установленных MCP-плагинов пока нет — доступны только инструменты памяти Munin.")
    }
    installedPlugins.forEach { plugin ->
        key(plugin.id) {
            InstalledPluginCard(
                plugin = plugin,
                onToggle = { enabled ->
                    installedPlugins = settings.setMcpPluginEnabled(plugin.id, enabled)
                },
                onUrlChange = { url ->
                    installedPlugins = settings.updateMcpPlugin(plugin.copy(url = url))
                },
                onTokenChange = { token ->
                    installedPlugins = settings.updateMcpPlugin(plugin.copy(authToken = token))
                },
                onRemove = {
                    installedPlugins = settings.uninstallMcpPlugin(plugin.id)
                },
            )
        }
    }
    pluginCatalog.forEach { manifest ->
        val installed = installedPlugins.any { it.id == manifest.id }
        if (!installed) {
            AvailablePluginCard(
                manifest = manifest,
                onInstall = { installedPlugins = settings.installMcpPlugin(manifest) },
            )
        }
    }

    SectionTitle("СВОЙ MCP-ПЛАГИН")
    DeviceHint("Дополнить набор: укажите Streamable HTTP URL сервера MCP и неймспейс инструментов.")
    OutlinedTextField(
        value = customName,
        onValueChange = { customName = it },
        label = { Text("Название") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = customNamespace,
        onValueChange = { customNamespace = it },
        label = { Text("Неймспейс инструментов") },
        placeholder = { Text("например, papers") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = customUrl,
        onValueChange = { customUrl = it },
        label = { Text("URL MCP (Streamable HTTP)") },
        placeholder = { Text("http://host:8765/mcp") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = customToken,
        onValueChange = { customToken = it },
        label = { Text("Токен (необязательно)") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        onClick = {
            val plugin = InstalledMcpPlugin(
                id = "custom-" + UUID.randomUUID().toString().take(8),
                name = customName.trim(),
                description = "Пользовательский MCP-сервер",
                namespace = customNamespace.trim(),
                url = customUrl.trim(),
                authToken = customToken.trim(),
                enabled = true,
                requiresToken = true,
            )
            installedPlugins = settings.updateMcpPlugin(plugin)
            customName = ""
            customNamespace = ""
            customUrl = ""
            customToken = ""
        },
        enabled = customName.isNotBlank() && customNamespace.isNotBlank() && customUrl.isNotBlank(),
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
    ) {
        Text("Установить MCP-плагин")
    }
}

@Composable
private fun InstalledPluginCard(
    plugin: InstalledMcpPlugin,
    onToggle: (Boolean) -> Unit,
    onUrlChange: (String) -> Unit,
    onTokenChange: (String) -> Unit,
    onRemove: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = plugin.name, style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = "Неймспейс: " + plugin.namespace,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = plugin.enabled, onCheckedChange = onToggle)
        }
        if (plugin.description.isNotBlank()) {
            Text(
                text = plugin.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedTextField(
            value = plugin.url,
            onValueChange = onUrlChange,
            label = { Text("URL MCP (Streamable HTTP)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (plugin.requiresToken || plugin.authToken.isNotBlank()) {
            OutlinedTextField(
                value = plugin.authToken,
                onValueChange = onTokenChange,
                label = { Text("Токен (необязательно)") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            SecondaryButton(text = "Удалить плагин", onClick = onRemove)
        }
    }
}

@Composable
private fun AvailablePluginCard(
    manifest: McpPluginManifest,
    onInstall: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text = manifest.name, style = MaterialTheme.typography.bodyLarge)
        if (manifest.description.isNotBlank()) {
            Text(
                text = manifest.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = "Неймспейс: " + manifest.namespace + " · по умолчанию " + manifest.url,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = onInstall,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
        ) {
            Text("Установить")
        }
    }
}
