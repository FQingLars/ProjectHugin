package dev.fqinglars.hugin.llm

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LlmProviderCatalogTest {
    @Test
    fun `catalog includes required providers and custom provider`() {
        val ids = LlmProviderCatalog.presets.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        for (required in listOf("openrouter", "opencode", "opencode_go", "zai", LlmProviderCatalog.CUSTOM_ID)) {
            assertNotNull(LlmProviderCatalog.byId(required), "Missing provider " + required)
        }
        assertTrue(LlmProviderCatalog.byId("openrouter")!!.baseUrl.startsWith("https://"))
        assertTrue(LlmProviderCatalog.byId("opencode")!!.baseUrl.startsWith("https://opencode.ai/zen/v1"))
        assertTrue(LlmProviderCatalog.byId("opencode_go")!!.baseUrl.startsWith("https://opencode.ai/zen/go/v1"))
        assertTrue(LlmProviderCatalog.byId(LlmProviderCatalog.CUSTOM_ID)!!.isCustom)
        assertEquals("x-opencode-session", LlmProviderCatalog.byId("opencode")!!.sessionHeaderName)
        assertEquals("x-opencode-session", LlmProviderCatalog.byId("opencode_go")!!.sessionHeaderName)
        assertEquals(null, LlmProviderCatalog.byId("openrouter")!!.sessionHeaderName)
    }

    @Test
    fun `presets have unique names and non-empty base urls except custom`() {
        val names = LlmProviderCatalog.presets.map { it.name }
        assertEquals(names.size, names.toSet().size)
        for (preset in LlmProviderCatalog.presets) {
            if (preset.isCustom) {
                assertTrue(preset.baseUrl.isEmpty())
            } else {
                assertTrue(preset.baseUrl.startsWith("http"), "Bad url for " + preset.id)
            }
        }
    }

    @Test
    fun `unknown provider falls back to first preset`() {
        assertEquals(LlmProviderCatalog.presets.first(), LlmProviderCatalog.presetOrDefault("missing"))
        assertEquals("opencode", LlmProviderCatalog.presetOrDefault(null).id)
    }
}
