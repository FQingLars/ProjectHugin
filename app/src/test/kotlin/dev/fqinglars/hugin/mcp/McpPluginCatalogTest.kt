package dev.fqinglars.hugin.mcp

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class McpPluginCatalogTest {
    @Test
    fun `parses plugin manifests from json`() {
        val raw = """[{"id":"arxiv","name":"arXiv","description":"Papers","namespace":"arxiv","url":"http://127.0.0.1:8765/mcp","requiresToken":false}]"""
        val manifests = McpPluginCatalog.parse(raw)
        assertEquals(1, manifests.size)
        val manifest = manifests.single()
        assertEquals("arxiv", manifest.id)
        assertEquals("arxiv", manifest.namespace)
        assertEquals("http://127.0.0.1:8765/mcp", manifest.url)
        val installed = manifest.installed()
        assertEquals(manifest.id, installed.id)
        assertTrue(installed.enabled)
        assertEquals(manifest.requiresToken, installed.requiresToken)
    }

    @Test
    fun `invalid manifest json yields empty catalog`() {
        assertTrue(McpPluginCatalog.parse("not json").isEmpty())
        assertTrue(McpPluginCatalog.parse("{}").isEmpty())
    }

    @Test
    fun `installed plugins codec roundtrips and tolerates invalid data`() {
        val plugin = InstalledMcpPlugin(
            id = "custom-1",
            name = "Custom",
            namespace = "mine",
            url = "http://host/mcp",
            authToken = "token",
            enabled = false,
            requiresToken = true,
        )
        val encoded = McpPluginCodec.encode(listOf(plugin))
        assertEquals(listOf(plugin), McpPluginCodec.decode(encoded))
        assertTrue(McpPluginCodec.decode("bad").isEmpty())
        assertTrue(McpPluginCodec.decode(null).isEmpty())
    }
}
