package dev.fqinglars.hugin.settings

data class LlmSettings(
    val baseUrl: String,
    val model: String,
    val apiKey: String = "",
)

data class McpServerSettings(
    val namespace: String,
    val url: String,
    val authToken: String = "",
)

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

    fun llmSettings(): LlmSettings? {
        val baseUrl = storage.getString(KEY_LLM_BASE_URL)?.trim().orEmpty()
        val model = storage.getString(KEY_LLM_MODEL)?.trim().orEmpty()
        if (baseUrl.isEmpty() || model.isEmpty()) return null
        return LlmSettings(
            baseUrl = baseUrl,
            model = model,
            apiKey = storage.getString(KEY_LLM_API_KEY).orEmpty(),
        )
    }

    fun saveLlmSettings(settings: LlmSettings?) {
        if (settings == null) {
            storage.putString(KEY_LLM_BASE_URL, null)
            storage.putString(KEY_LLM_MODEL, null)
            storage.putString(KEY_LLM_API_KEY, null)
            return
        }
        storage.putString(KEY_LLM_BASE_URL, settings.baseUrl.trim())
        storage.putString(KEY_LLM_MODEL, settings.model.trim())
        storage.putString(KEY_LLM_API_KEY, settings.apiKey.trim())
    }

    fun mcpServerSettings(): McpServerSettings? {
        val url = storage.getString(KEY_MCP_URL)?.trim().orEmpty()
        if (url.isEmpty()) return null
        val namespace = storage.getString(KEY_MCP_NAMESPACE)?.trim().orEmpty().ifEmpty { "arxiv" }
        return McpServerSettings(
            namespace = namespace,
            url = url,
            authToken = storage.getString(KEY_MCP_TOKEN).orEmpty(),
        )
    }

    fun saveMcpServerSettings(settings: McpServerSettings?) {
        if (settings == null) {
            storage.putString(KEY_MCP_NAMESPACE, null)
            storage.putString(KEY_MCP_URL, null)
            storage.putString(KEY_MCP_TOKEN, null)
            return
        }
        storage.putString(KEY_MCP_NAMESPACE, settings.namespace.trim().ifEmpty { "arxiv" })
        storage.putString(KEY_MCP_URL, settings.url.trim())
        storage.putString(KEY_MCP_TOKEN, settings.authToken.trim())
    }

    companion object {
        const val PREFS_NAME = "hugin_settings"
        private const val KEY_TRIGGERS = "triggers"
        private const val KEY_INPUT_DEVICE = "preferred_input_device_id"
        private const val KEY_OUTPUT_DEVICE = "preferred_output_device_id"
        private const val KEY_LLM_BASE_URL = "llm_base_url"
        private const val KEY_LLM_MODEL = "llm_model"
        private const val KEY_LLM_API_KEY = "llm_api_key"
        private const val KEY_MCP_URL = "mcp_url"
        private const val KEY_MCP_NAMESPACE = "mcp_namespace"
        private const val KEY_MCP_TOKEN = "mcp_token"
    }
}
