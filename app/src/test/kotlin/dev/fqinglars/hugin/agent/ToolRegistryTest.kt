package dev.fqinglars.hugin.agent

import dev.fqinglars.munin.memory.HashingEmbeddingProvider
import dev.fqinglars.munin.memory.HybridMemoryRetriever
import dev.fqinglars.munin.memory.InMemoryEpisodicStore
import dev.fqinglars.munin.memory.InMemoryPersonaStore
import dev.fqinglars.munin.memory.InMemoryVectorIndex
import dev.fqinglars.munin.tools.MemoryToolCatalog
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ToolRegistryTest {
    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun call(registry: ToolRegistry, name: String, arguments: JsonObject): ToolCallResult =
        runBlocking { registry.call(name, arguments) }

    @Test
    fun `registers tools lists specs and invokes handlers`() {
        val registry = ToolRegistry()
        val received = mutableListOf<JsonObject>()
        val schema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
        }
        registry.register(
            ToolSpec("weather", "Current weather", schema),
            ToolHandler { arguments ->
                received += arguments
                ToolCallResult.Success("sunny")
            },
        )

        assertTrue(registry.contains("weather"))
        assertEquals(listOf(ToolSpec("weather", "Current weather", schema)), registry.specs())
        val result = call(registry, "weather", json("""{"city":"Minsk"}"""))
        assertEquals(ToolCallResult.Success("sunny"), result)
        assertEquals(listOf(json("""{"city":"Minsk"}""")), received)
    }

    @Test
    fun `rejects duplicate or blank tool names`() {
        val registry = ToolRegistry()
        val spec = ToolSpec("tool", "desc", buildJsonObject {})
        registry.register(spec, ToolHandler { ToolCallResult.Success("ok") })

        assertThrows(IllegalArgumentException::class.java) {
            registry.register(spec, ToolHandler { ToolCallResult.Success("again") })
        }
        assertThrows(IllegalArgumentException::class.java) {
            registry.register(ToolSpec("  ", "desc", buildJsonObject {}), ToolHandler { ToolCallResult.Success("ok") })
        }
    }

    @Test
    fun `unknown tool and handler failures become failures`() {
        val registry = ToolRegistry()
        registry.register(ToolSpec("fail", "fails", buildJsonObject {}), ToolHandler { throw IllegalStateException("boom") })
        registry.register(ToolSpec("invalid", "invalid", buildJsonObject {}), ToolHandler { throw IllegalArgumentException("bad args") })

        assertEquals(ToolCallResult.Failure("Unknown tool: missing"), call(registry, "missing", buildJsonObject {}))
        assertEquals(ToolCallResult.Failure("bad args"), call(registry, "invalid", buildJsonObject {}))
        val failure = call(registry, "fail", buildJsonObject {})
        assertTrue(failure is ToolCallResult.Failure)
        assertTrue((failure as ToolCallResult.Failure).error.contains("boom"))
    }

    @Test
    fun `munin catalog is exposed through the registry`() {
        val clock = AgentFakeClock()
        val personaStore = InMemoryPersonaStore(clock)
        val episodicStore = InMemoryEpisodicStore()
        val vectorIndex = InMemoryVectorIndex()
        val embedder = HashingEmbeddingProvider(32)
        var nextId = 0
        val catalog = MemoryToolCatalog(
            personaStore = personaStore,
            episodicStore = episodicStore,
            vectorIndex = vectorIndex,
            embeddingProvider = embedder,
            memoryRetriever = HybridMemoryRetriever(episodicStore, vectorIndex, embedder),
            clock = clock,
            idGenerator = { "id-" + (++nextId) },
        )
        val registry = ToolRegistry()
        catalog.registerIn(registry)

        assertEquals(
            setOf("munin.remember", "munin.recall", "munin.update_profile", "munin.forget"),
            registry.specs().map { it.name }.toSet(),
        )
        assertEquals("object", registry.specs().first { it.name == "munin.remember" }.inputSchema["type"]?.toString()?.trim('"'))

        val remember = call(registry, "munin.remember", json("""{"content":"Статья про квантование","tags":["ml"]}"""))
        assertTrue(remember is ToolCallResult.Success)
        assertTrue((remember as ToolCallResult.Success).content.contains("id-1"))

        val recall = call(registry, "munin.recall", json("""{"query":"квантование"}"""))
        assertTrue(recall is ToolCallResult.Success)
        assertTrue((recall as ToolCallResult.Success).content.contains("Статья про квантование"))

        val update = call(registry, "munin.update_profile", json("""{"facts":{"language":"ru"}}"""))
        assertTrue(update is ToolCallResult.Success)
        assertEquals("ru", personaStore.get().facts["language"])

        val forget = call(registry, "munin.forget", json("""{"id":"id-1"}"""))
        assertTrue(forget is ToolCallResult.Success)
        assertFalse(call(registry, "munin.forget", json("""{"id":"id-1"}""")) is ToolCallResult.Success)
    }
}
