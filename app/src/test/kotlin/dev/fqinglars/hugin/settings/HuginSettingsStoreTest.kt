package dev.fqinglars.hugin.settings

import dev.fqinglars.hugin.mcp.InstalledMcpPlugin
import dev.fqinglars.hugin.mcp.McpPluginManifest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HuginSettingsStoreTest {
    private class InMemorySettingsStorage : SettingsStorage {
        private val strings = mutableMapOf<String, Set<String>>()
        private val ints = mutableMapOf<String, Int>()
        private val values = mutableMapOf<String, String>()

        override fun getStringSet(key: String): Set<String>? = strings[key]

        override fun putStringSet(key: String, values: Set<String>) {
            strings[key] = values.toSet()
        }

        override fun getInt(key: String): Int? = ints[key]

        override fun putInt(key: String, value: Int?) {
            if (value == null) ints.remove(key) else ints[key] = value
        }

        override fun getString(key: String): String? = values[key]

        override fun putString(key: String, value: String?) {
            if (value == null) values.remove(key) else values[key] = value
        }
    }

    private val storage = InMemorySettingsStorage()
    private val store = HuginSettingsStore(storage)

    @Test
    fun `reasoning effort belongs to the provider model and custom endpoint`() {
        store.saveLlmProvider("opencode_go")
        store.saveLlmModel("glm-5.3")
        store.saveReasoningEffort("opencode_go", "glm-5.3", "max")
        assertEquals("max", store.llmSettings()?.reasoningEffort)

        store.saveLlmModel("kimi-k3")
        assertNull(store.llmSettings()?.reasoningEffort)
        store.saveLlmModel("glm-5.3")
        store.saveLlmProvider("opencode")
        assertNull(store.llmSettings()?.reasoningEffort)

        store.saveLlmProvider("custom")
        store.saveCustomBaseUrl("https://one.example/v1/")
        store.saveReasoningEffort("custom", "glm-5.3", "high", "https://one.example/v1/")
        assertEquals("high", store.llmSettings()?.reasoningEffort)
        store.saveCustomBaseUrl("https://two.example/v1")
        assertNull(store.llmSettings()?.reasoningEffort)
        store.saveCustomBaseUrl("https://one.example/v1")
        store.saveReasoningEffort("custom", "glm-5.3", null, "https://one.example/v1")
        assertNull(store.llmSettings()?.reasoningEffort)
    }

    @Test
    fun `defaults enable only in-app trigger and auto audio devices`() {
        assertEquals(setOf(TriggerType.IN_APP_BUTTON), store.triggerSettings().enabled)
        assertNull(store.preferredInputDeviceId())
        assertNull(store.preferredOutputDeviceId())
        assertNull(store.selectedProviderId())
        assertNull(store.selectedModel())
        assertNull(store.llmSettings())
        assertTrue(store.installedMcpPlugins().isEmpty())
    }

    @Test
    fun `trigger toggles persist across store instances`() {
        store.toggleTrigger(TriggerType.QUICK_SETTINGS_TILE, true)
        store.toggleTrigger(TriggerType.HEADSET_BUTTON, true)

        val reloaded = HuginSettingsStore(storage)
        assertEquals(
            setOf(TriggerType.IN_APP_BUTTON, TriggerType.QUICK_SETTINGS_TILE, TriggerType.HEADSET_BUTTON),
            reloaded.triggerSettings().enabled,
        )

        reloaded.toggleTrigger(TriggerType.IN_APP_BUTTON, false)
        assertEquals(
            setOf(TriggerType.QUICK_SETTINGS_TILE, TriggerType.HEADSET_BUTTON),
            HuginSettingsStore(storage).triggerSettings().enabled,
        )
    }

    @Test
    fun `cannot disable the last enabled trigger`() {
        assertThrows(IllegalArgumentException::class.java) {
            store.toggleTrigger(TriggerType.IN_APP_BUTTON, false)
        }
        assertTrue(store.triggerSettings().isEnabled(TriggerType.IN_APP_BUTTON))
        assertEquals(setOf(TriggerType.IN_APP_BUTTON), HuginSettingsStore(storage).triggerSettings().enabled)
    }

    @Test
    fun `unknown or empty stored trigger names fall back to default`() {
        storage.putStringSet("triggers", setOf("unknown"))
        assertEquals(TriggerSettings.DEFAULT, store.triggerSettings())

        storage.putStringSet("triggers", emptySet())
        assertEquals(TriggerSettings.DEFAULT, store.triggerSettings())

        storage.putStringSet("triggers", setOf("quick_settings_tile", "unknown"))
        assertEquals(TriggerSettings(setOf(TriggerType.QUICK_SETTINGS_TILE)), store.triggerSettings())
    }

    @Test
    fun `preferred input and output device ids persist and can be cleared`() {
        store.setPreferredInputDeviceId(11)
        store.setPreferredOutputDeviceId(22)

        val reloaded = HuginSettingsStore(storage)
        assertEquals(11, reloaded.preferredInputDeviceId())
        assertEquals(22, reloaded.preferredOutputDeviceId())

        reloaded.setPreferredInputDeviceId(null)
        reloaded.setPreferredOutputDeviceId(null)
        assertNull(reloaded.preferredInputDeviceId())
        assertNull(reloaded.preferredOutputDeviceId())
        assertNull(storage.getInt("preferred_input_device_id"))
        assertNull(storage.getInt("preferred_output_device_id"))
    }

    @Test
    fun `saving settings replaces the enabled set`() {
        store.saveTriggerSettings(TriggerSettings(setOf(TriggerType.QUICK_SETTINGS_TILE)))
        assertEquals(setOf(TriggerType.QUICK_SETTINGS_TILE), store.triggerSettings().enabled)

        assertThrows(IllegalArgumentException::class.java) { TriggerSettings(emptySet()) }
    }

    @Test
    fun `provider preset resolves base url and per-provider api keys persist`() {
        store.saveLlmProvider("openrouter")
        assertNull(store.llmSettings())

        store.saveLlmModel("qwen/qwen3-235b-a22b")
        store.saveApiKey("openrouter", " sk-or ")
        val openrouter = store.llmSettings()
        assertEquals("https://openrouter.ai/api/v1", openrouter?.baseUrl)
        assertEquals("qwen/qwen3-235b-a22b", openrouter?.model)
        assertEquals("sk-or", openrouter?.apiKey)
        assertEquals("openrouter", openrouter?.providerId)

        store.saveLlmProvider("zai")
        store.saveLlmModel("glm-5.3")
        store.saveApiKey("zai", "z-key")
        val zai = HuginSettingsStore(storage).llmSettings()
        assertEquals("https://api.z.ai/api/paas/v4", zai?.baseUrl)
        assertEquals("glm-5.3", zai?.model)
        assertEquals("z-key", zai?.apiKey)
        assertEquals("z-key", HuginSettingsStore(storage).apiKeyFor("zai"))
        assertEquals("sk-or", HuginSettingsStore(storage).apiKeyFor("openrouter"))

        store.saveApiKey("zai", "   ")
        assertEquals("", HuginSettingsStore(storage).apiKeyFor("zai"))
    }

    @Test
    fun `custom provider uses saved base url`() {
        store.saveLlmProvider("custom")
        store.saveLlmModel("local-model")
        assertNull(store.llmSettings())

        store.saveCustomBaseUrl(" http://127.0.0.1:1234/v1 ")
        val custom = store.llmSettings()
        assertEquals("http://127.0.0.1:1234/v1", custom?.baseUrl)
        assertEquals("local-model", custom?.model)
        assertEquals("", custom?.apiKey)
        assertEquals("custom", custom?.providerId)
    }

    @Test
    fun `legacy llm settings resolve as custom provider`() {
        storage.putString("llm_base_url", "http://legacy/v1")
        storage.putString("llm_model", "legacy-model")
        storage.putString("llm_api_key", "legacy-key")

        val resolved = store.llmSettings()
        assertEquals("http://legacy/v1", resolved?.baseUrl)
        assertEquals("legacy-model", resolved?.model)
        assertEquals("legacy-key", resolved?.apiKey)
        assertEquals("custom", resolved?.providerId)
    }

    @Test
    fun `mcp plugins install toggle update and uninstall`() {
        val manifest = McpPluginManifest(
            id = "arxiv",
            name = "arXiv",
            description = "Papers",
            namespace = "arxiv",
            url = "http://127.0.0.1:8765/mcp",
        )
        val installed = store.installMcpPlugin(manifest)
        assertEquals(1, installed.size)
        assertEquals(manifest.id, installed.single().id)
        assertEquals(1, store.installMcpPlugin(manifest).size)
        assertEquals(1, store.enabledMcpPlugins().size)

        store.setMcpPluginEnabled("arxiv", false)
        assertTrue(store.enabledMcpPlugins().isEmpty())
        assertTrue(store.installedMcpPlugins().single().enabled.not())

        store.setMcpPluginEnabled("arxiv", true)
        store.updateMcpPlugin(
            store.installedMcpPlugins().single().copy(url = "http://host:9999/mcp", authToken = "t"),
        )
        val updated = HuginSettingsStore(storage).installedMcpPlugins().single()
        assertEquals("http://host:9999/mcp", updated.url)
        assertEquals("t", updated.authToken)

        store.uninstallMcpPlugin("arxiv")
        assertTrue(store.installedMcpPlugins().isEmpty())
    }

    @Test
    fun `tts engine and piper voice persist with defaults`() {
        assertEquals(TtsEngineKind.PIPER, store.ttsEngineKind())
        assertEquals("ru_RU-irina-medium", store.piperVoice())

        store.saveTtsEngineKind(TtsEngineKind.SUPERTONIC)
        store.savePiperVoice("ru_RU-dmitri-medium")
        val reloaded = HuginSettingsStore(storage)
        assertEquals(TtsEngineKind.SUPERTONIC, reloaded.ttsEngineKind())
        assertEquals("ru_RU-dmitri-medium", reloaded.piperVoice())

        store.saveTtsEngineKind(TtsEngineKind.NONE)
        assertEquals(TtsEngineKind.NONE, HuginSettingsStore(storage).ttsEngineKind())

        storage.putString("tts_engine", "auto")
        assertEquals(TtsEngineKind.PIPER, HuginSettingsStore(storage).ttsEngineKind())

        storage.putString("tts_engine", "unknown")
        assertEquals(TtsEngineKind.PIPER, HuginSettingsStore(storage).ttsEngineKind())

        store.savePiperVoice("   ")
        assertEquals("ru_RU-irina-medium", HuginSettingsStore(storage).piperVoice())
    }

    @Test
    fun `stt engine and model selection persist per engine`() {
        assertEquals(SttEngineKind.TONE, store.sttEngineKind())
        assertEquals(null, store.sttModelId(SttEngineKind.TONE))

        store.saveSttEngineKind(SttEngineKind.GIGAAM)
        store.saveSttModelId(SttEngineKind.GIGAAM, " gigaam-v3-ctc-punct ")
        store.saveSttModelId(SttEngineKind.WHISPER, "whisper-base")
        val reloaded = HuginSettingsStore(storage)
        assertEquals(SttEngineKind.GIGAAM, reloaded.sttEngineKind())
        assertEquals("gigaam-v3-ctc-punct", reloaded.sttModelId(SttEngineKind.GIGAAM))
        assertEquals("whisper-base", reloaded.sttModelId(SttEngineKind.WHISPER))
        assertEquals(null, reloaded.sttModelId(SttEngineKind.TONE))

        store.saveSttModelId(SttEngineKind.GIGAAM, "   ")
        assertEquals(null, HuginSettingsStore(storage).sttModelId(SttEngineKind.GIGAAM))

        storage.putString("stt_engine", "unknown")
        assertEquals(SttEngineKind.TONE, HuginSettingsStore(storage).sttEngineKind())
    }

    @Test
    fun `custom mcp plugin can be added via update`() {
        val plugin = InstalledMcpPlugin(
            id = "custom-1",
            name = "My server",
            namespace = "mine",
            url = "http://10.0.0.2:8765/mcp",
            authToken = "token",
            requiresToken = true,
        )
        store.updateMcpPlugin(plugin)
        assertEquals(listOf(plugin), store.installedMcpPlugins())
        assertEquals(listOf(plugin), store.enabledMcpPlugins())
    }

    @Test
    fun `legacy single mcp server migrates into installed plugin`() {
        storage.putString("mcp_url", "http://legacy:8765/mcp")
        storage.putString("mcp_namespace", "papers")
        storage.putString("mcp_token", "secret")

        val plugins = store.installedMcpPlugins()
        assertEquals(1, plugins.size)
        assertEquals("http://legacy:8765/mcp", plugins.single().url)
        assertEquals("papers", plugins.single().namespace)
        assertEquals("secret", plugins.single().authToken)
        assertTrue(plugins.single().enabled)
        assertEquals(1, store.installedMcpPlugins().size)
    }
}
