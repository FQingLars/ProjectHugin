package dev.fqinglars.hugin.ui

import android.content.Context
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.fqinglars.hugin.audio.AudioDeviceSelection
import dev.fqinglars.hugin.audio.AudioDeviceSource
import dev.fqinglars.hugin.llm.LlmProviderCatalog
import dev.fqinglars.hugin.llm.ModelCatalogClient
import dev.fqinglars.hugin.llm.ModelOption
import dev.fqinglars.hugin.llm.ReasoningEffortCatalog
import dev.fqinglars.hugin.models.ModelDownloader
import dev.fqinglars.hugin.models.ModelLocator
import dev.fqinglars.hugin.settings.HuginSettingsStore
import dev.fqinglars.hugin.settings.SttEngineKind
import dev.fqinglars.hugin.settings.TriggerType
import dev.fqinglars.hugin.settings.TtsEngineKind
import dev.fqinglars.hugin.stt.SttModelCatalog
import dev.fqinglars.hugin.stt.SttModelLocator
import dev.fqinglars.hugin.stt.SttModelOption
import dev.fqinglars.hugin.tts.TtsModelCatalog
import dev.fqinglars.hugin.tts.TtsModelOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class SettingsTab { GENERAL, MCP }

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
    var activeTabName by rememberSaveable { mutableStateOf(SettingsTab.GENERAL.name) }
    val activeTab = SettingsTab.entries.firstOrNull { it.name == activeTabName } ?: SettingsTab.GENERAL
    val scrollState = rememberScrollState()

    var triggers by remember { mutableStateOf(settings.triggerSettings()) }
    var preferredInput by remember { mutableStateOf(settings.preferredInputDeviceId()) }
    var preferredOutput by remember { mutableStateOf(settings.preferredOutputDeviceId()) }
    var inputDevices by remember { mutableStateOf(audioSource.inputDevices()) }
    var outputDevices by remember { mutableStateOf(audioSource.outputDevices()) }

    val initialProviderId = settings.selectedProviderId()
        ?: settings.llmSettings()?.providerId
        ?: LlmProviderCatalog.presets.first().id
    var providerId by remember { mutableStateOf(initialProviderId) }
    val preset = LlmProviderCatalog.byId(providerId) ?: LlmProviderCatalog.presets.first()
    var apiKey by remember(providerId) { mutableStateOf(settings.apiKeyFor(providerId)) }
    var customBaseUrl by remember {
        mutableStateOf(settings.customBaseUrl().ifEmpty {
            settings.llmSettings()?.takeIf { it.providerId == LlmProviderCatalog.CUSTOM_ID }?.baseUrl.orEmpty()
        })
    }
    val catalogBaseUrl = if (preset.isCustom) customBaseUrl.trim().trimEnd('/') else preset.baseUrl
    var selectedModel by remember { mutableStateOf(settings.selectedModel()) }
    var models by remember(providerId, catalogBaseUrl) { mutableStateOf(preset.defaultModels.map { ModelOption(it) }) }
    var modelError by remember(providerId, catalogBaseUrl) { mutableStateOf<String?>(null) }
    var modelLoading by remember(providerId, catalogBaseUrl) { mutableStateOf(false) }
    var modelQuery by remember { mutableStateOf("") }
    var providerExpanded by remember { mutableStateOf(false) }
    var modelExpanded by remember { mutableStateOf(false) }
    var lastProvider by remember { mutableStateOf(providerId) }
    var customCatalogRequest by remember(catalogBaseUrl, apiKey, providerId) { mutableStateOf(0) }
    var effortExpanded by remember(providerId, selectedModel, catalogBaseUrl) { mutableStateOf(false) }
    var selectedEffort by remember(providerId, selectedModel, catalogBaseUrl) {
        mutableStateOf(selectedModel?.let { settings.reasoningEffort(providerId, it, catalogBaseUrl) })
    }
    val effortCatalog = remember {
        ReasoningEffortCatalog(context.assets.open("llm-reasoning-efforts.json").bufferedReader().use { it.readText() })
    }
    val reportedEfforts = models.firstOrNull { it.id == selectedModel }?.reasoningEfforts
    val bundledEfforts = selectedModel?.let { effortCatalog.levels(providerId, it) }.orEmpty()
    val efforts = reportedEfforts ?: (bundledEfforts + listOfNotNull(selectedEffort)).distinct()

    val storedPiperVoice = settings.piperVoice()
    var ttsKind by remember { mutableStateOf(settings.ttsEngineKind()) }
    var piperVoice by remember {
        mutableStateOf(TtsModelCatalog.byId(storedPiperVoice)?.id ?: ModelLocator.DEFAULT_PIPER_VOICE)
    }
    var ttsEngineExpanded by remember { mutableStateOf(false) }
    var ttsModelExpanded by remember { mutableStateOf(false) }
    var downloadingModelId by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableStateOf<Float?>(null) }
    var downloadError by remember { mutableStateOf<String?>(null) }
    var installedVersion by remember { mutableStateOf(0) }

    val initialSttKind = settings.sttEngineKind()
    var sttKind by remember { mutableStateOf(initialSttKind) }
    var sttModelId by remember {
        val configured = settings.sttModelId(initialSttKind)
            ?.takeIf { SttModelCatalog.byId(it)?.engine == initialSttKind }
        mutableStateOf(configured ?: SttModelCatalog.defaultFor(initialSttKind)?.id.orEmpty())
    }
    var sttEngineExpanded by remember { mutableStateOf(false) }
    var sttModelExpanded by remember { mutableStateOf(false) }
    var downloadingSttModelId by remember { mutableStateOf<String?>(null) }
    var sttDownloadProgress by remember { mutableStateOf<Float?>(null) }
    var sttDownloadError by remember { mutableStateOf<String?>(null) }
    var sttInstalledVersion by remember { mutableStateOf(0) }

    val downloader = remember { ModelDownloader() }
    val modelClient = remember { ModelCatalogClient() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(activeTab) {
        scrollState.scrollTo(0)
    }

    LaunchedEffect(providerId, apiKey, catalogBaseUrl, customCatalogRequest) {
        val providerChanged = lastProvider != providerId
        if (providerChanged) {
            lastProvider = providerId
            models = preset.defaultModels.map { ModelOption(it) }
            modelError = null
            modelQuery = ""
            modelExpanded = false
            modelLoading = false
        }
        if (preset.isCustom && (customCatalogRequest == 0 || catalogBaseUrl.isEmpty())) {
            models = emptyList()
            modelLoading = false
            return@LaunchedEffect
        }
        val key = apiKey.trim()
        if (preset.requiresApiKey && key.isEmpty()) {
            modelError = "Введите API-ключ — модели загрузятся автоматически"
            modelLoading = false
            return@LaunchedEffect
        }
        if (!providerChanged && !preset.isCustom) delay(600)
        modelLoading = true
        modelError = null
        try {
            models = modelClient.listModels(catalogBaseUrl, key)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            modelError = e.message ?: "Не удалось загрузить список моделей"
            if (models.isEmpty()) {
                models = preset.defaultModels.map { ModelOption(it) }
            }
        } finally {
            modelLoading = false
        }
    }

    fun selectEffort(effort: String?) {
        val model = selectedModel ?: return
        settings.saveReasoningEffort(providerId, model, effort, catalogBaseUrl)
        selectedEffort = effort
        effortExpanded = false
    }

    LaunchedEffect(providerId, selectedModel, catalogBaseUrl, reportedEfforts, selectedEffort) {
        if (reportedEfforts != null && selectedEffort != null && selectedEffort !in reportedEfforts) {
            selectEffort(null)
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

    val ttsModels = remember(ttsKind) { TtsModelCatalog.forEngine(ttsKind) }
    val selectedTtsModel = remember(ttsKind, piperVoice) {
        when (ttsKind) {
            TtsEngineKind.PIPER -> TtsModelCatalog.byId(piperVoice)
                ?: TtsModelCatalog.defaultFor(TtsEngineKind.PIPER)
            TtsEngineKind.SUPERTONIC -> TtsModelCatalog.defaultFor(TtsEngineKind.SUPERTONIC)
            TtsEngineKind.NONE -> null
        }
    }
    val selectedModelInstalled = remember(selectedTtsModel?.id, ttsKind, installedVersion) {
        selectedTtsModel?.let { isModelInstalled(context, it) } ?: false
    }
    val sttModels = remember(sttKind) { SttModelCatalog.forEngine(sttKind) }
    val selectedSttModel = remember(sttKind, sttModelId) {
        SttModelCatalog.byId(sttModelId)?.takeIf { it.engine == sttKind }
            ?: SttModelCatalog.defaultFor(sttKind)
    }
    val selectedSttInstalled = remember(selectedSttModel?.id, sttKind, sttInstalledVersion) {
        selectedSttModel?.let { SttModelLocator.isInstalled(context, it) } ?: false
    }
    val anyDownloading = downloadingModelId != null || downloadingSttModelId != null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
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
                    text = "LLM, озвучка, триггеры и звук",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SettingsTabChip(
                text = "ОСНОВНЫЕ",
                selected = activeTab == SettingsTab.GENERAL,
                modifier = Modifier.weight(1f),
                onClick = { activeTabName = SettingsTab.GENERAL.name },
            )
            SettingsTabChip(
                text = "БРАУЗЕР MCP",
                selected = activeTab == SettingsTab.MCP,
                modifier = Modifier.weight(1f),
                onClick = { activeTabName = SettingsTab.MCP.name },
            )
        }

        if (activeTab == SettingsTab.MCP) {
            McpBrowserTab(settings)
            Spacer(Modifier.height(16.dp))
            return@Column
        }

        Spacer(Modifier.height(4.dp))
        SectionTitle("ПРОВАЙДЕР LLM")

        Box(modifier = Modifier.fillMaxWidth()) {
            DropdownField(
                label = "Провайдер",
                value = preset.name,
                onClick = { providerExpanded = true },
            )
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

        if (modelLoading) {
            Text(
                text = "Загрузка моделей…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(modifier = Modifier.weight(0.65f)) {
                DropdownField(
                    label = "Модель",
                    value = selectedLabel,
                    enabled = visibleModels.isNotEmpty(),
                    compact = true,
                    onClick = { modelExpanded = true },
                )
                DropdownMenu(
                    expanded = modelExpanded,
                    onDismissRequest = { modelExpanded = false },
                    modifier = Modifier.heightIn(max = 360.dp),
                ) {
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
            Box(modifier = Modifier.weight(0.35f)) {
                DropdownField(
                    label = "Effort",
                    value = if (efforts.isEmpty()) "—" else selectedEffort?.takeIf { it in efforts } ?: "Авто",
                    enabled = efforts.isNotEmpty(),
                    compact = true,
                    onClick = { effortExpanded = true },
                )
                DropdownMenu(
                    expanded = effortExpanded && efforts.isNotEmpty(),
                    onDismissRequest = { effortExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("Авто (по умолчанию)") },
                        onClick = { selectEffort(null) },
                    )
                    efforts.forEach { effort ->
                        DropdownMenuItem(
                            text = { Text(effort) },
                            onClick = { selectEffort(effort) },
                        )
                    }
                }
            }
        }

        if (preset.isCustom) {
            Button(
                enabled = catalogBaseUrl.isNotEmpty() && !modelLoading,
                onClick = { customCatalogRequest++ },
            ) {
                Text("Загрузить модели")
            }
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
                "Выберите модель, чтобы включить голосовой цикл."
            } else {
                "Укажите Base URL и API-ключ, чтобы включить голосовой цикл."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(8.dp))
        SectionTitle("РАСПОЗНАВАНИЕ РЕЧИ (STT)")
        DeviceHint("Модели STT скачиваются из интернета по требованию — выберите движок и модель.")

        Box(modifier = Modifier.fillMaxWidth()) {
            DropdownField(
                label = "Движок STT",
                value = sttKind.label,
                onClick = { sttEngineExpanded = true },
            )
            DropdownMenu(
                expanded = sttEngineExpanded,
                onDismissRequest = { sttEngineExpanded = false },
            ) {
                SttEngineKind.entries.forEach { kind ->
                    DropdownMenuItem(
                        text = { Text(kind.label) },
                        onClick = {
                            sttKind = kind
                            settings.saveSttEngineKind(kind)
                            val saved = settings.sttModelId(kind)
                                ?.takeIf { SttModelCatalog.byId(it)?.engine == kind }
                            sttModelId = saved ?: SttModelCatalog.defaultFor(kind)?.id.orEmpty()
                            sttEngineExpanded = false
                            sttModelExpanded = false
                            sttDownloadError = null
                            sttDownloadProgress = null
                        },
                    )
                }
            }
        }

        if (selectedSttModel != null) {
            Box(modifier = Modifier.fillMaxWidth()) {
                DropdownField(
                    label = "Модель STT",
                    value = selectedSttModel.label,
                    onClick = { if (sttModels.isNotEmpty()) sttModelExpanded = true },
                )
                DropdownMenu(
                    expanded = sttModelExpanded,
                    onDismissRequest = { sttModelExpanded = false },
                ) {
                    sttModels.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option.label + " · " + SttModelCatalog.formatSize(option.sizeBytes)) },
                            onClick = {
                                sttModelId = option.id
                                settings.saveSttModelId(sttKind, option.id)
                                sttModelExpanded = false
                                sttDownloadError = null
                                sttDownloadProgress = null
                            },
                        )
                    }
                }
            }
            DeviceHint(
                selectedSttModel.description + " · " + SttModelCatalog.formatSize(selectedSttModel.sizeBytes),
            )
            DownloadableModelStatus(
                installed = selectedSttInstalled,
                installedText = "Модель установлена: " + selectedSttModel.id,
                missingText = "Модель не установлена. Скачайте её (" +
                    SttModelCatalog.formatSize(selectedSttModel.sizeBytes) + ").",
                downloading = downloadingSttModelId == selectedSttModel.id,
                progress = sttDownloadProgress,
                error = sttDownloadError,
                downloadEnabled = !anyDownloading,
                downloadLabel = "Скачать модель (" + SttModelCatalog.formatSize(selectedSttModel.sizeBytes) + ")",
                onDownload = {
                    val option = selectedSttModel
                    if (!anyDownloading) {
                        downloadingSttModelId = option.id
                        sttDownloadProgress = 0f
                        sttDownloadError = null
                        scope.launch {
                            try {
                                downloader.download(
                                    source = option.source,
                                    targetDirectory = SttModelLocator.downloadDirectory(context, option),
                                    expectedSizeBytes = option.sizeBytes,
                                ) { downloaded, total ->
                                    withContext(Dispatchers.Main.immediate) {
                                        sttDownloadProgress = if (total > 0) {
                                            (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                        } else {
                                            null
                                        }
                                    }
                                }
                                sttInstalledVersion++
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                sttDownloadError = e.message ?: "Не удалось скачать модель"
                            } finally {
                                downloadingSttModelId = null
                                sttDownloadProgress = null
                            }
                        }
                    }
                },
            )
        }

        Spacer(Modifier.height(8.dp))
        SectionTitle("ОЗВУЧКА (TTS)")
        DeviceHint("Модели TTS не входят в APK — выберите движок и модель и скачайте её из интернета.")

        Box(modifier = Modifier.fillMaxWidth()) {
            DropdownField(
                label = "Движок TTS",
                value = ttsKind.label,
                onClick = { ttsEngineExpanded = true },
            )
            DropdownMenu(
                expanded = ttsEngineExpanded,
                onDismissRequest = { ttsEngineExpanded = false },
            ) {
                TtsEngineKind.entries.forEach { kind ->
                    DropdownMenuItem(
                        text = { Text(kind.label) },
                        onClick = {
                            ttsKind = kind
                            settings.saveTtsEngineKind(kind)
                            ttsEngineExpanded = false
                            ttsModelExpanded = false
                            downloadError = null
                            downloadProgress = null
                        },
                    )
                }
            }
        }

        if (ttsKind == TtsEngineKind.NONE) {
            DeviceHint("Озвучка отключена: ответы будут только текстом.")
        } else if (selectedTtsModel != null) {
            Box(modifier = Modifier.fillMaxWidth()) {
                DropdownField(
                    label = "Модель TTS",
                    value = selectedTtsModel.label,
                    onClick = { if (ttsModels.isNotEmpty()) ttsModelExpanded = true },
                )
                DropdownMenu(
                    expanded = ttsModelExpanded,
                    onDismissRequest = { ttsModelExpanded = false },
                ) {
                    ttsModels.forEach { option ->
                        DropdownMenuItem(
                            text = {
                                Text(option.label + " · " + TtsModelCatalog.formatSize(option.sizeBytes))
                            },
                            onClick = {
                                if (ttsKind == TtsEngineKind.PIPER) {
                                    piperVoice = option.id
                                    settings.savePiperVoice(option.id)
                                }
                                ttsModelExpanded = false
                                downloadError = null
                                downloadProgress = null
                            },
                        )
                    }
                }
            }
            DeviceHint(selectedTtsModel.description + " · " + TtsModelCatalog.formatSize(selectedTtsModel.sizeBytes))
            DownloadableModelStatus(
                installed = selectedModelInstalled,
                installedText = "Модель установлена: " + selectedTtsModel.id,
                missingText = "Модель не установлена. Скачайте её (" +
                    TtsModelCatalog.formatSize(selectedTtsModel.sizeBytes) + ").",
                downloading = downloadingModelId == selectedTtsModel.id,
                progress = downloadProgress,
                error = downloadError,
                downloadEnabled = !anyDownloading,
                downloadLabel = "Скачать модель (" + TtsModelCatalog.formatSize(selectedTtsModel.sizeBytes) + ")",
                onDownload = {
                    val option = selectedTtsModel
                    if (!anyDownloading) {
                        downloadingModelId = option.id
                        downloadProgress = 0f
                        downloadError = null
                        scope.launch {
                            try {
                                downloader.download(
                                    source = option.source,
                                    targetDirectory = TtsModelCatalog.targetDirectory(
                                        option,
                                        ModelLocator.modelsRoot(context),
                                    ),
                                    expectedSizeBytes = option.sizeBytes,
                                ) { downloaded, total ->
                                    withContext(Dispatchers.Main.immediate) {
                                        downloadProgress = if (total > 0) {
                                            (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                        } else {
                                            null
                                        }
                                    }
                                }
                                installedVersion++
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                downloadError = e.message ?: "Не удалось скачать модель"
                            } finally {
                                downloadingModelId = null
                                downloadProgress = null
                            }
                        }
                    }
                },
            )
        }

        Spacer(Modifier.height(8.dp))
        SectionTitle("УПРАВЛЕНИЕ ТЕЛЕФОНОМ")
        DeviceHint(
            "Ассистент может выполнять команды через system.shell (mksh), управлять интерфейсом через ui.observe/ui.act " +
                "по node_id и выполнять системные действия через system.control. Для этого включите Hugin в «Специальных возможностях».",
        )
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

private fun isModelInstalled(context: Context, option: TtsModelOption): Boolean = when (option.engine) {
    TtsEngineKind.PIPER -> ModelLocator.piperAvailable(context, option.id)
    TtsEngineKind.SUPERTONIC -> ModelLocator.supertonicAvailable(context)
    TtsEngineKind.NONE -> false
}

@Composable
private fun SettingsTabChip(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.5.sp,
        textAlign = TextAlign.Center,
        color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    )
}
