package dev.fqinglars.hugin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.fqinglars.hugin.audio.AudioDeviceOption
import dev.fqinglars.hugin.audio.AudioDeviceSelection
import dev.fqinglars.hugin.audio.AudioDeviceSource
import dev.fqinglars.hugin.session.VoiceSessionBus
import dev.fqinglars.hugin.session.VoiceSessionState
import dev.fqinglars.hugin.session.VoiceTrigger
import dev.fqinglars.hugin.settings.HuginSettingsStore
import dev.fqinglars.hugin.settings.LlmSettings
import dev.fqinglars.hugin.settings.McpServerSettings
import dev.fqinglars.hugin.settings.TriggerType

@Composable
fun SettingsScreen(
    settings: HuginSettingsStore,
    audioSource: AudioDeviceSource,
    onStartSession: (VoiceTrigger) -> Unit,
    onStopSession: () -> Unit,
    onTestOutput: (Int?) -> Unit,
    onOpenAssistantSettings: () -> Unit,
) {
    var triggers by remember { mutableStateOf(settings.triggerSettings()) }
    val sessionState by VoiceSessionBus.state.collectAsState()
    var preferredInput by remember { mutableStateOf(settings.preferredInputDeviceId()) }
    var preferredOutput by remember { mutableStateOf(settings.preferredOutputDeviceId()) }
    var inputDevices by remember { mutableStateOf(audioSource.inputDevices()) }
    var outputDevices by remember { mutableStateOf(audioSource.outputDevices()) }

    val storedLlm = remember { settings.llmSettings() }
    var llmBaseUrl by remember { mutableStateOf(storedLlm?.baseUrl.orEmpty()) }
    var llmModel by remember { mutableStateOf(storedLlm?.model.orEmpty()) }
    var llmApiKey by remember { mutableStateOf(storedLlm?.apiKey.orEmpty()) }
    val storedMcp = remember { settings.mcpServerSettings() }
    var mcpNamespace by remember { mutableStateOf(storedMcp?.namespace ?: "arxiv") }
    var mcpUrl by remember { mutableStateOf(storedMcp?.url.orEmpty()) }
    var mcpToken by remember { mutableStateOf(storedMcp?.authToken.orEmpty()) }
    var savedNotice by remember { mutableStateOf<String?>(null) }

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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "HUGIN",
            style = MaterialTheme.typography.headlineMedium,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            letterSpacing = 4.sp,
        )
        Text(
            text = "Триггер и аудиоустройства",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(8.dp))
        SectionTitle("ГОЛОСОВАЯ СЕССИЯ")
        SessionSection(
            state = sessionState,
            inAppEnabled = triggers.isEnabled(TriggerType.IN_APP_BUTTON),
            onStart = { onStartSession(VoiceTrigger.IN_APP_BUTTON) },
            onStop = onStopSession,
        )

        Spacer(Modifier.height(8.dp))
        SectionTitle("LLM И MCP")
        DeviceHint("Без базового URL и модели голосовая сессия работает в режиме записи. При настроенном LLM выполняется сквозной цикл: речь → STT → LLM → инструменты MCP → озвучка.")
        OutlinedTextField(
            value = llmBaseUrl,
            onValueChange = { llmBaseUrl = it },
            label = { Text("Base URL (OpenAI-совместимый)") },
            placeholder = { Text("http://127.0.0.1:8080/v1") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = llmModel,
            onValueChange = { llmModel = it },
            label = { Text("Модель") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = llmApiKey,
            onValueChange = { llmApiKey = it },
            label = { Text("API-ключ (необязательно)") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = mcpUrl,
            onValueChange = { mcpUrl = it },
            label = { Text("MCP-сервер (Streamable HTTP URL)") },
            placeholder = { Text("http://127.0.0.1:8765/mcp") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = mcpNamespace,
            onValueChange = { mcpNamespace = it },
            label = { Text("Пространство имён инструментов MCP") },
            placeholder = { Text("arxiv") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = mcpToken,
            onValueChange = { mcpToken = it },
            label = { Text("Токен MCP (необязательно)") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = {
                val baseUrl = llmBaseUrl.trim()
                val model = llmModel.trim()
                settings.saveLlmSettings(
                    if (baseUrl.isEmpty() || model.isEmpty()) {
                        null
                    } else {
                        LlmSettings(baseUrl = baseUrl, model = model, apiKey = llmApiKey.trim())
                    },
                )
                val mcp = mcpUrl.trim()
                settings.saveMcpServerSettings(
                    if (mcp.isEmpty()) {
                        null
                    } else {
                        McpServerSettings(
                            namespace = mcpNamespace.trim().ifEmpty { "arxiv" },
                            url = mcp,
                            authToken = mcpToken.trim(),
                        )
                    },
                )
                savedNotice = if (baseUrl.isEmpty() || model.isEmpty()) {
                    "Сохранено: режим записи (LLM не настроен)"
                } else {
                    "Сохранено: LLM и MCP настроены"
                }
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
        ) {
            Text("Сохранить настройки LLM и MCP")
        }
        savedNotice?.let { notice ->
            Text(
                text = notice,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(8.dp))
        SectionTitle("ТРИГГЕР")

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
            .padding(horizontal = 4.dp, vertical = 8.dp),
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

@Composable
private fun SessionSection(
    state: VoiceSessionState,
    inAppEnabled: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.running) {
            Text(text = "Сессия активна · " + state.phase.label, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = "Вход: " + (state.inputDeviceName ?: "Авто") +
                    " · чанков по 300 мс: " + state.chunksCaptured +
                    " · " + state.bytesCaptured + " Б",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = onStop,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary,
                ),
            ) {
                Text("Остановить")
            }
        } else {
            Text(
                text = "Захват звука с выбранного входа в фоновом сервисе.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = onStart,
                enabled = inAppEnabled,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text("Запустить сессию")
            }
            if (!inAppEnabled) {
                Text(
                    text = "Включите триггер «Кнопка в приложении», чтобы запускать сессию с этого экрана.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        state.partialTranscript?.let { partial ->
            Text(
                text = "Распознаётся: " + partial,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        state.transcript?.let { transcript ->
            Text(
                text = "Вы: " + transcript,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        state.assistantText?.let { answer ->
            Text(
                text = "Hugin: " + answer,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        state.lastRecording?.let { saved ->
            Text(
                text = "Последняя запись: " + saved.fileName + " · " + saved.durationLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        state.error?.let { error ->
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary,
            )
        }
    }
}
