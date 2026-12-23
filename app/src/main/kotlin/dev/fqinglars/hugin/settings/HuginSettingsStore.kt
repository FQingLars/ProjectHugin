package dev.fqinglars.hugin.settings

import dev.fqinglars.hugin.llm.LlmProviderCatalog
import dev.fqinglars.hugin.mcp.InstalledMcpPlugin
import dev.fqinglars.hugin.mcp.McpPluginCodec
import dev.fqinglars.hugin.mcp.McpPluginManifest
import dev.fqinglars.hugin.mcp.installed

data class LlmSettings(
    val baseUrl: String,
    val model: String,
    val apiKey: String = "",
    val providerId: String = "",
    val reasoningEffort: String? = null,
)

enum class TtsEngineKind(val storageKey: String, val label: String) {
    PIPER("piper", "Piper"),
    SUPERTONIC("supertonic", "Supertonic"),
    NONE("none", "Ничего"),
}

enum class SttEngineKind(val storageKey: String, val label: String) {
    TONE("tone", "T-One"),
    GIGAAM("gigaam", "GigaAM"),
    WHISPER("whisper", "Whisper"),
}

class HuginSettingsStore(private val storage: SettingsStorage) {
    fun triggerSettings(): TriggerSettings =
        TriggerSettings.fromStorage(storage.getStringSet(KEY_TRIGGERS))

    fun saveTriggerSettings(settings: TriggerSettings) {
        storage.putStringSet(KEY_TRIGGERS, TriggerSettings.toStorage(settings))
    }

    fun toggleTrigger(type: TriggerType, enabled: Boolean): TriggerSettings {
        val updated = triggerSettings().withToggle(type, enabled)
        saveTriggerSettings(updated)
        return updated
    }

    fun preferredInputDeviceId(): Int? = storage.getInt(KEY_INPUT_DEVICE)

    fun setPreferredInputDeviceId(id: Int?) {
        storage.putInt(KEY_INPUT_DEVICE, id)
    }

    fun preferredOutputDeviceId(): Int? = storage.getInt(KEY_OUTPUT_DEVICE)

    fun setPreferredOutputDeviceId(id: Int?) {
        storage.putInt(KEY_OUTPUT_DEVICE, id)
    }

    fun ttsEngineKind(): TtsEngineKind {
        val stored = storage.getString(KEY_TTS_ENGINE)
        if (stored == "auto") return TtsEngineKind.PIPER
        return TtsEngineKind.entries.firstOrNull { it.storageKey == stored } ?: TtsEngineKind.PIPER
    }

    fun saveTtsEngineKind(kind: TtsEngineKind) {
        storage.putString(KEY_TTS_ENGINE, kind.storageKey)
    }

    fun sttEngineKind(): SttEngineKind =
        SttEngineKind.entries.firstOrNull { it.storageKey == storage.getString(KEY_STT_ENGINE) }
            ?: SttEngineKind.TONE

    fun saveSttEngineKind(kind: SttEngineKind) {
        storage.putString(KEY_STT_ENGINE, kind.storageKey)
    }

    fun sttModelId(engine: SttEngineKind): String? =
        storage.getString(sttModelKey(engine))?.trim()?.takeIf { it.isNotEmpty() }

    fun saveSttModelId(engine: SttEngineKind, modelId: String) {
        storage.putString(sttModelKey(engine), modelId.trim().takeIf { it.isNotEmpty() })
    }

    fun piperVoice(): String =
        storage.getString(KEY_PIPER_VOICE)?.trim()?.takeIf { it.isNotEmpty() }
            ?: dev.fqinglars.hugin.models.ModelLocator.DEFAULT_PIPER_VOICE

    fun savePiperVoice(voiceId: String) {
        storage.putString(KEY_PIPER_VOICE, voiceId.trim())
    }

    fun selectedProviderId(): String? =
        storage.getString(KEY_LLM_PROVIDER)?.trim()?.takeIf { it.isNotEmpty() }

    fun saveLlmProvider(providerId: String) {
        storage.putString(KEY_LLM_PROVIDER, providerId.trim())
    }

    fun selectedModel(): String? =
        storage.getString(KEY_LLM_MODEL)?.trim()?.takeIf { it.isNotEmpty() }

    fun saveLlmModel(model: String?) {
        storage.putString(KEY_LLM_MODEL, model?.trim()?.takeIf { it.isNotEmpty() })
    }

    fun reasoningEffort(providerId: String, model: String, baseUrl: String = ""): String? =
        storage.getString(reasoningEffortKey(providerId, model, baseUrl))

    fun saveReasoningEffort(providerId: String, model: String, effort: String?, baseUrl: String = "") {
        storage.putString(reasoningEffortKey(providerId, model, baseUrl), effort?.trim()?.takeIf { it.isNotEmpty() })
    }

    fun apiKeyFor(providerId: String): String =
        storage.getString(apiKeyKey(providerId)).orEmpty()

    fun saveApiKey(providerId: String, apiKey: String?) {
        val value = apiKey?.trim()?.takeIf { it.isNotEmpty() }
        storage.putString(apiKeyKey(providerId), value)
    }

    fun customBaseUrl(): String = storage.getString(KEY_LLM_CUSTOM_BASE_URL)?.trim().orEmpty()

    fun saveCustomBaseUrl(url: String?) {
        storage.putString(KEY_LLM_CUSTOM_BASE_URL, url?.trim()?.takeIf { it.isNotEmpty() })
    }

    fun llmSettings(): LlmSettings? {
        val storedProvider = selectedProviderId()
        val providerId = when {
            storedProvider != null -> storedProvider
            storage.getString(KEY_LLM_BASE_URL).isNullOrBlank() -> return null
            else -> LlmProviderCatalog.CUSTOM_ID
        }
        val preset = LlmProviderCatalog.byId(providerId)
        val baseUrl = when {
            preset != null && !preset.isCustom -> preset.baseUrl
            else -> customBaseUrl().ifEmpty { storage.getString(KEY_LLM_BASE_URL)?.trim().orEmpty() }
        }
        val model = selectedModel() ?: return null
        if (baseUrl.isEmpty()) return null
        val apiKey = apiKeyFor(providerId).ifEmpty { storage.getString(KEY_LLM_API_KEY).orEmpty() }
        return LlmSettings(
            baseUrl = baseUrl,
            model = model,
            apiKey = apiKey,
            providerId = providerId,
            reasoningEffort = reasoningEffort(providerId, model, baseUrl),
        )
    }

    fun installedMcpPlugins(): List<InstalledMcpPlugin> {
        val raw = storage.getString(KEY_MCP_PLUGINS)
        if (raw != null) return McpPluginCodec.decode(raw)
        val legacyUrl = storage.getString(KEY_MCP_URL)?.trim().orEmpty()
        if (legacyUrl.isEmpty()) return emptyList()
        val migrated = InstalledMcpPlugin(
            id = "legacy",
            name = "MCP-сервер",
            namespace = storage.getString(KEY_MCP_NAMESPACE)?.trim().orEmpty().ifEmpty { "arxiv" },
            url = legacyUrl,
            authToken = storage.getString(KEY_MCP_TOKEN).orEmpty(),
            enabled = true,
        )
        saveInstalledMcpPlugins(listOf(migrated))
        return listOf(migrated)
    }

    fun saveInstalledMcpPlugins(plugins: List<InstalledMcpPlugin>) {
        storage.putString(KEY_MCP_PLUGINS, McpPluginCodec.encode(plugins))
    }

    fun installMcpPlugin(manifest: McpPluginManifest): List<InstalledMcpPlugin> {
        val current = installedMcpPlugins()
        if (current.any { it.id == manifest.id }) return current
        val updated = current + manifest.installed()
        saveInstalledMcpPlugins(updated)
        return updated
    }

    fun uninstallMcpPlugin(id: String): List<InstalledMcpPlugin> {
        val updated = installedMcpPlugins().filterNot { it.id == id }
        saveInstalledMcpPlugins(updated)
        return updated
    }

    fun setMcpPluginEnabled(id: String, enabled: Boolean): List<InstalledMcpPlugin> {
        val updated = installedMcpPlugins().map { if (it.id == id) it.copy(enabled = enabled) else it }
        saveInstalledMcpPlugins(updated)
        return updated
    }

    fun updateMcpPlugin(plugin: InstalledMcpPlugin): List<InstalledMcpPlugin> {
        val current = installedMcpPlugins()
        val exists = current.any { it.id == plugin.id }
        val updated = if (exists) {
            current.map { if (it.id == plugin.id) plugin else it }
        } else {
            current + plugin
        }
        saveInstalledMcpPlugins(updated)
        return updated
    }

    fun enabledMcpPlugins(): List<InstalledMcpPlugin> = installedMcpPlugins()
        .filter { it.enabled && it.url.isNotBlank() && it.namespace.isNotBlank() }

    companion object {
        const val PREFS_NAME = "hugin_settings"
        private const val KEY_TRIGGERS = "triggers"
        private const val KEY_INPUT_DEVICE = "preferred_input_device_id"
        private const val KEY_OUTPUT_DEVICE = "preferred_output_device_id"
        private const val KEY_TTS_ENGINE = "tts_engine"
        private const val KEY_PIPER_VOICE = "piper_voice"
        private const val KEY_STT_ENGINE = "stt_engine"
        private const val KEY_LLM_PROVIDER = "llm_provider"
        private const val KEY_LLM_MODEL = "llm_model"
        private const val KEY_LLM_CUSTOM_BASE_URL = "llm_custom_base_url"
        private const val KEY_LLM_BASE_URL = "llm_base_url"
        private const val KEY_LLM_API_KEY = "llm_api_key"
        private const val KEY_MCP_PLUGINS = "mcp_plugins_json"
        private const val KEY_MCP_URL = "mcp_url"
        private const val KEY_MCP_NAMESPACE = "mcp_namespace"
        private const val KEY_MCP_TOKEN = "mcp_token"

        private fun apiKeyKey(providerId: String): String = "llm_api_key_" + providerId.trim()
        private fun reasoningEffortKey(providerId: String, model: String, baseUrl: String): String {
            val endpoint = if (LlmProviderCatalog.byId(providerId)?.isCustom == false) {
                ""
            } else {
                baseUrl.trim().trimEnd('/')
            }
            return "llm_reasoning_effort/" + providerId + "/" + endpoint.length + ":" + endpoint + "/" + model.trim()
        }
        private fun sttModelKey(engine: SttEngineKind): String = "stt_model_" + engine.storageKey
    }
}
