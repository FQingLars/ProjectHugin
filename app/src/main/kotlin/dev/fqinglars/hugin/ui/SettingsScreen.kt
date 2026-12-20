package dev.fqinglars.hugin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.fqinglars.hugin.audio.AudioDeviceOption
import dev.fqinglars.hugin.audio.AudioDeviceSelection
import dev.fqinglars.hugin.audio.AudioDeviceSource
import dev.fqinglars.hugin.llm.LlmProviderCatalog
import dev.fqinglars.hugin.llm.LlmProviderPreset
import dev.fqinglars.hugin.llm.ModelCatalogClient
import dev.fqinglars.hugin.llm.ModelOption
import dev.fqinglars.hugin.mcp.InstalledMcpPlugin
import dev.fqinglars.hugin.mcp.McpPluginCatalog
import dev.fqinglars.hugin.mcp.McpPluginManifest
import dev.fqinglars.hugin.models.ModelLocator
import dev.fqinglars.hugin.settings.HuginSettingsStore
import dev.fqinglars.hugin.settings.TriggerType
import dev.fqinglars.hugin.settings.TtsEngineKind
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun SettingsScreen(
    settings: HuginSettingsStore,
    audioSource: AudioDeviceSource,
    onBack: () -> Unit,
    onTestOutput: (Int?) -> Unit,
    onOpenAssistantSettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
) {
    val context = LocalContext.current
    var triggers by remember { mutableStateOf(settings.triggerSettings()) }
    var preferredInput by remember { mutableStateOf(settings.preferredInputDeviceId()) }
    var preferredOutput by remember { mutableStateOf(settings.preferredOutputDeviceId()) }
    var inputDevices by remember { mutableStateOf(audioSource.inputDevices()) }
    var outputDevices by remember { mutableStateOf(audioSource.outputDevices()) }

    val pluginCatalog = remember { McpPluginCatalog.load(context) }
    var installedPlugins by remember { mutableStateOf(settings.installedMcpPlugins()) }
    var customName by remember { mutableStateOf("") }
    var customNamespace by remember { mutableStateOf("") }
    var customUrl by remember { mutableStateOf("") }
    var customToken by remember { mutableStateOf("") }

    val initialProviderId = settings.selectedProviderId()
        ?: settings.llmSettings()?.providerId
        ?: LlmProviderCatalog.presets.first().id
    var providerId by remember { mutableStateOf(initialProviderId) }
    val preset = LlmProviderCatalog.byId(providerId) ?: LlmProviderCatalog.presets.first()
    var apiKey by remember(providerId) { mutableStateOf(settings.apiKeyFor(providerId)) }
    var customBaseUrl by remember { mutableStateOf(settings.customBaseUrl()) }
    var selectedModel by remember { mutableStateOf(settings.selectedModel()) }
    var models by remember { mutableStateOf(preset.defaultModels.map { ModelOption(it) }) }
    var modelError by remember { mutableStateOf<String?>(null) }
    var modelLoading by remember { mutableStateOf(false) }
    var modelQuery by remember { mutableStateOf("") }
    var providerExpanded by remember { mutableStateOf(false) }
    var modelExpanded by remember { mutableStateOf(false) }
    var ttsKind by remember { mutableStateOf(settings.ttsEngineKind()) }
    var piperVoice by remember { mutableStateOf(settings.piperVoice()) }
    var ttsVoiceExpanded by remember { mutableStateOf(false) }
    val piperVoices = remember {
        listOf(
            "ru_RU-irina-medium" to "Ирина (женский)",
            "ru_RU-dmitri-medium" to "Дмитрий (мужской)",
        )
    }
    val piperFiles = remember(piperVoice) { ModelLocator.piperModel(context, piperVoice) }
    val modelClient = remember { ModelCatalogClient() }
    val scope = rememberCoroutineScope()

    fun startModelLoad() {
        val baseUrl = (if (preset.isCustom) customBaseUrl.trim() else preset.baseUrl).trim()
        if (baseUrl.isEmpty()) {
            modelError = "Укажите Base URL провайдера"
            return
        }
        if (modelLoading) return
        modelLoading = true
        modelError = null
        val key = apiKey.trim()
        val requestedProvider = providerId
        scope.launch {
            try {
                val loaded = modelClient.listModels(baseUrl, key)
                if (providerId == requestedProvider) models = loaded
            } catch (e: Exception) {
                if (providerId == requestedProvider) {
                    modelError = e.message ?: "Не удалось загрузить список моделей"
                    if (models.isEmpty()) {
                        models = preset.defaultModels.map { ModelOption(it) }
                    }
                }
            } finally {
                if (providerId == requestedProvider) modelLoading = false
            }
        }
    }

    LaunchedEffect(providerId) {
        models = preset.defaultModels.map { ModelOption(it) }
        modelError = null
        modelQuery = ""
        modelLoading = false
        val key = settings.apiKeyFor(providerId).trim()
        val canAutoLoad = !preset.isCustom && (
            !preset.requiresApiKey || key.isNotBlank() ||
                providerId == "opencode" || providerId == "opencode_go" || providerId == "openrouter"
            )
        if (canAutoLoad) {
            startModelLoad()
        } else if (preset.requiresApiKey && key.isBlank()) {
            modelError = "Введите API-ключ и нажмите «Загрузить модели»"
        }
    }

    DisposableEffect(audioSource) {
        val handle = audioSource.registerListener {
            inputDevices = audioSource.inputDevices()
            outputDevices = audioSource.outputDevices()

            val nextInput = AudioDeviceSelection.reconcile(preferredInput, inputDevices)
            if (nextInput != preferredInput) {
                preferredInput = nextInput
                settings.setPreferredInputDeviceId(nextInput)
            }
            val nextOutput = AudioDeviceSelection.reconcile(preferredOutput, outputDevices)
            if (nextOutput != preferredOutput) {
                preferredOutput = nextOutput
                settings.setPreferredOutputDeviceId(nextOutput)
            }
        }
        onDispose { handle.close() }
    }

    fun toggleTrigger(type: TriggerType, enabled: Boolean) {
        val next = runCatching { triggers.withToggle(type, enabled) }.getOrNull() ?: return
        triggers = next
        settings.saveTriggerSettings(next)
    }

    fun selectInput(id: Int?) {
        val next = AudioDeviceSelection.effectiveId(id, inputDevices)
        preferredInput = next
        settings.setPreferredInputDeviceId(next)
    }

    fun selectOutput(id: Int?) {
        val next = AudioDeviceSelection.effectiveId(id, outputDevices)
        preferredOutput = next
        settings.setPreferredOutputDeviceId(next)
    }

    fun selectProvider(id: String) {
        providerExpanded = false
        if (id == providerId) return
        providerId = id
        settings.saveLlmProvider(id)
        selectedModel = null
        settings.saveLlmModel(null)
        modelExpanded = false
        models = emptyList()
        modelQuery = ""
        modelError = null
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "‹ Назад",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(onClick = onBack)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
            Spacer(Modifier.fillMaxWidth(0.05f))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "НАСТРОЙКИ",
                    style = MaterialTheme.typography.titleLarge,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 3.sp,
                )
                Text(
                    text = "LLM, MCP-плагины, триггеры и звук",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(4.dp))
        SectionTitle("ПРОВАЙДЕР LLM")

        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { providerExpanded = true },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Провайдер",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(text = preset.name, style = MaterialTheme.typography.bodyLarge)
                }
                Text("▾", style = MaterialTheme.typography.bodyLarge)
            }
            DropdownMenu(
                expanded = providerExpanded,
                onDismissRequest = { providerExpanded = false },
                modifier = Modifier.heightIn(max = 420.dp),
            ) {
                LlmProviderCatalog.presets.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.name) },
                        onClick = { selectProvider(option.id) },
                    )
                }
            }
        }
        if (preset.hint.isNotBlank()) {
            DeviceHint(preset.hint)
        }

        if (preset.isCustom) {
            OutlinedTextField(
                value = customBaseUrl,
                onValueChange = {
                    customBaseUrl = it
                    settings.saveCustomBaseUrl(it)
                },
                label = { Text("Base URL (OpenAI-совместимый)") },
                placeholder = { Text("https://host/v1") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (preset.requiresApiKey || preset.isCustom) {
            OutlinedTextField(
                value = apiKey,
                onValueChange = {
                    apiKey = it
                    settings.saveApiKey(providerId, it)
                },
                label = { Text("API-ключ") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Модель",
                style = MaterialTheme.typography.labelLarge,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                onClick = { startModelLoad() },
                enabled = !modelLoading,
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(if (modelLoading) "Загрузка…" else "Загрузить модели")
            }
        }

        if (models.size > 8) {
            OutlinedTextField(
                value = modelQuery,
                onValueChange = { modelQuery = it },
                label = { Text("Поиск модели") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        val filteredModels = if (modelQuery.isBlank()) {
            models
        } else {
            models.filter {
                it.id.contains(modelQuery.trim(), ignoreCase = true) ||
                    it.label.contains(modelQuery.trim(), ignoreCase = true)
            }
        }
        val visibleModels = filteredModels.take(150)
        val selectedLabel = models.firstOrNull { it.id == selectedModel }?.label
            ?: selectedModel
            ?: "Выберите модель"

        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { if (visibleModels.isNotEmpty()) modelExpanded = true },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(
                    text = selectedLabel,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                Text("▾", style = MaterialTheme.typography.bodyLarge)
            }
            DropdownMenu(
                expanded = modelExpanded,
                onDismissRequest = { modelExpanded = false },
                modifier = Modifier.heightIn(max = 360.dp),
            ) {
                if (visibleModels.isEmpty()) {
                    DropdownMenuItem(
                        text = { Text("Нет доступных моделей") },
                        onClick = {},
                        enabled = false,
                    )
                } else {
                    visibleModels.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option.label) },
                            onClick = {
                                selectedModel = option.id
                                settings.saveLlmModel(option.id)
                                modelExpanded = false
                            },
                        )
                    }
                    if (filteredModels.size > visibleModels.size) {
                        DropdownMenuItem(
                            text = { Text("Уточните поиск: ещё " + (filteredModels.size - visibleModels.size)) },
                            onClick = {},
                            enabled = false,
                        )
                    }
                }
            }
        }

        if (preset.isCustom) {
            OutlinedTextField(
                value = selectedModel.orEmpty(),
                onValueChange = {
                    selectedModel = it.trim().takeIf { value -> value.isNotEmpty() }
                    settings.saveLlmModel(it)
                },
                label = { Text("Модель вручную (если /models недоступен)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        modelError?.let { error ->
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary,
            )
        }
        val resolved = settings.llmSettings()
        Text(
            text = if (resolved != null) {
                "Готово: " + resolved.model + " · " + resolved.baseUrl
            } else if (selectedModel == null) {
                "Выберите модель, чтобы включить голосовой цикл. Без LLM сессия только записывает звук."
            } else {
                "Укажите Base URL и API-ключ, чтобы включить голосовой цикл."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(8.dp))
        SectionTitle("ОЗВУЧКА (TTS)")
        DeviceHint("Piper — лёгкий быстрый русский голос (модель ~63 МБ, 22 кГц). Supertonic — запасной вариант (380 МБ).")
        TtsEngineKind.entries.forEach { kind ->
            DeviceRow(
                title = kind.label,
                subtitle = "",
                selected = ttsKind == kind,
                onClick = {
                    ttsKind = kind
                    settings.saveTtsEngineKind(kind)
                },
            )
        }
        if (ttsKind != TtsEngineKind.SUPERTONIC) {
            val selectedVoiceLabel = piperVoices.firstOrNull { it.first == piperVoice }?.second ?: piperVoice
            Box(modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { ttsVoiceExpanded = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Голос Piper",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(text = selectedVoiceLabel, style = MaterialTheme.typography.bodyLarge)
                    }
                    Text("▾", style = MaterialTheme.typography.bodyLarge)
                }
                DropdownMenu(
                    expanded = ttsVoiceExpanded,
                    onDismissRequest = { ttsVoiceExpanded = false },
                ) {
                    piperVoices.forEach { (id, label) ->
                        DropdownMenuItem(
                            text = { Text(label) },
                            onClick = {
                                piperVoice = id
                                settings.savePiperVoice(id)
                                ttsVoiceExpanded = false
                            },
                        )
                    }
                }
            }
            DeviceHint(
                if (piperFiles.isAvailable) {
                    "Модель Piper найдена: " + piperFiles.model.name
                } else {
                    "Модель Piper не найдена (" + piperFiles.model.absolutePath + ") — будет использован Supertonic, пока модель не загружена."
                },
            )
        }

        Spacer(Modifier.height(8.dp))
        SectionTitle("MCP-ПЛАГИНЫ")
        DeviceHint("Плагины можно устанавливать и отключать. Инструменты включённых плагинов подключаются к агенту при старте голосовой сессии. Для сервера на компьютере используйте adb reverse или LAN-адрес.")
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

        Spacer(Modifier.height(8.dp))
        SectionTitle("УПРАВЛЕНИЕ ТЕЛЕФОНОМ")
        DeviceHint("Ассистент может выполнять команды через system.shell (mksh) и системные действия через system.control. Для тапов, свайпов, ввода текста и глобальных кнопок включите Hugin в «Специальных возможностях».")
        SecondaryButton(text = "Открыть специальные возможности", onClick = onOpenAccessibilitySettings)

        Spacer(Modifier.height(8.dp))
        SectionTitle("ТРИГГЕРЫ")
        val lastEnabled = triggers.enabled.size == 1
        TriggerRow(
            title = "Кнопка в приложении",
            description = "Запуск голосовой сессии с главного экрана Hugin.",
            checked = triggers.isEnabled(TriggerType.IN_APP_BUTTON),
            toggleEnabled = !(lastEnabled && triggers.isEnabled(TriggerType.IN_APP_BUTTON)),
            onCheckedChange = { checked -> toggleTrigger(TriggerType.IN_APP_BUTTON, checked) },
        )
        TriggerRow(
            title = "Плитка в быстрых настройках",
            description = "Запуск из шторки уведомлений. Плитку «Hugin» нужно добавить вручную.",
            checked = triggers.isEnabled(TriggerType.QUICK_SETTINGS_TILE),
            toggleEnabled = !(lastEnabled && triggers.isEnabled(TriggerType.QUICK_SETTINGS_TILE)),
            onCheckedChange = { checked -> toggleTrigger(TriggerType.QUICK_SETTINGS_TILE, checked) },
        )
        TriggerRow(
            title = "Кнопка гарнитуры (роль ассистента)",
            description = "Кнопка на подключённых наушниках открывает Hugin, если он выбран ассистентом по умолчанию.",
            checked = triggers.isEnabled(TriggerType.HEADSET_BUTTON),
            toggleEnabled = !(lastEnabled && triggers.isEnabled(TriggerType.HEADSET_BUTTON)),
            onCheckedChange = { checked -> toggleTrigger(TriggerType.HEADSET_BUTTON, checked) },
        )
        if (triggers.isEnabled(TriggerType.HEADSET_BUTTON)) {
            SecondaryButton(text = "Открыть настройки ассистента", onClick = onOpenAssistantSettings)
        }

        Spacer(Modifier.height(8.dp))
        SectionTitle("УСТРОЙСТВА ВВОДА ЗВУКА")
        DeviceHint("Если выбрано «Авто», используется системное устройство; подключённая гарнитура учитывается по возможности.")
        DeviceList(
            devices = inputDevices,
            selectedId = preferredInput,
            onSelect = ::selectInput,
        )

        Spacer(Modifier.height(8.dp))
        SectionTitle("УСТРОЙСТВА ВЫВОДА ЗВУКА")
        DeviceHint("Выбор сохраняется и применяется при следующей голосовой сессии.")
        DeviceList(
            devices = outputDevices,
            selectedId = preferredOutput,
            onSelect = ::selectOutput,
        )
        Button(
            onClick = { onTestOutput(preferredOutput) },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
        ) {
            Text("Проверить вывод звука (тон 440 Гц)")
        }

        Spacer(Modifier.height(16.dp))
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

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        letterSpacing = 2.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun DeviceHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun TriggerRow(
    title: String,
    description: String,
    checked: Boolean,
    toggleEnabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(enabled = toggleEnabled) { onCheckedChange(!checked) }
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (toggleEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = toggleEnabled)
    }
}

@Composable
private fun SecondaryButton(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.secondary,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
    )
}

@Composable
private fun DeviceList(
    devices: List<AudioDeviceOption>,
    selectedId: Int?,
    onSelect: (Int?) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DeviceRow(
            title = "Авто",
            subtitle = "Система выбирает устройство (гарнитура — если подключена)",
            selected = selectedId == null,
            onClick = { onSelect(null) },
        )
        devices.forEach { device ->
            DeviceRow(
                title = device.name,
                subtitle = device.typeLabel,
                selected = selectedId == device.id,
                onClick = { onSelect(device.id) },
            )
        }
        if (devices.isEmpty()) {
            Text(
                text = "Нет подключённых устройств",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DeviceRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
