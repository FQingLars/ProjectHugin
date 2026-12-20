package dev.fqinglars.munin.tools

import dev.fqinglars.munin.FakeClock
import dev.fqinglars.munin.KeywordEmbeddingProvider
import dev.fqinglars.munin.memory.HybridMemoryRetriever
import dev.fqinglars.munin.memory.InMemoryEpisodicStore
import dev.fqinglars.munin.memory.InMemoryPersonaStore
import dev.fqinglars.munin.memory.InMemoryVectorIndex
import dev.fqinglars.munin.model.MemoryKind
import dev.fqinglars.munin.model.PersonaProfile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MemoryToolCatalogTest {
    private val clock = FakeClock()
    private val personaStore = InMemoryPersonaStore(clock)
    private val store = InMemoryEpisodicStore()
    private val index = InMemoryVectorIndex()
    private val embedder = KeywordEmbeddingProvider(listOf("квантование", "arxiv"))
    private val retriever = HybridMemoryRetriever(store, index, embedder)
    private var nextId = 0
    private val catalog = MemoryToolCatalog(
        personaStore = personaStore,
        episodicStore = store,
        vectorIndex = index,
        embeddingProvider = embedder,
        memoryRetriever = retriever,
        clock = clock,
        idGenerator = { "id-" + (++nextId) },
    )

    private fun args(json: String): JsonObject = Json.parseToJsonElement(json).jsonObject

    private fun success(result: ToolResult): JsonObject {
        assertTrue(result is ToolResult.Success, "expected success but was " + result)
        return Json.parseToJsonElement((result as ToolResult.Success).content).jsonObject
    }

    private fun failure(result: ToolResult): String {
        assertTrue(result is ToolResult.Failure, "expected failure but was " + result)
        return (result as ToolResult.Failure).error
    }

    @Test
    fun `catalog exposes the four munin tools with object schemas`() {
        assertEquals(
            setOf("munin.remember", "munin.recall", "munin.update_profile", "munin.forget"),
            catalog.tools.map { it.name }.toSet(),
        )
        catalog.tools.forEach { tool ->
            assertEquals("object", tool.inputSchema["type"]?.jsonPrimitive?.content)
            assertTrue(tool.description.isNotBlank())
        }
        val remember = catalog.tool("munin.remember")!!
        assertTrue(remember.inputSchema["required"]!!.jsonArray.map { it.jsonPrimitive.content }.contains("content"))
        val recall = catalog.tool("munin.recall")!!
        assertTrue(recall.inputSchema["required"]!!.jsonArray.map { it.jsonPrimitive.content }.contains("query"))
        val forget = catalog.tool("munin.forget")!!
        assertTrue(forget.inputSchema["required"]!!.jsonArray.map { it.jsonPrimitive.content }.contains("id"))
        assertEquals(null, catalog.tool("munin.nope"))
    }

    @Test
    fun `remember stores item with metadata tags and vector`() {
        val payload = success(
            catalog.call(
                "munin.remember",
                args(
                    """{"content":"Статья про квантование","kind":"saved_item","tags":["arxiv","ml"],"importance":0.9,"metadata":{"arxivId":"1234.5678"}}""",
                ),
            ),
        )

        assertEquals("id-1", payload["id"]?.jsonPrimitive?.content)
        assertEquals("saved_item", payload["kind"]?.jsonPrimitive?.content)
        val item = store.get("id-1")!!
        assertEquals(MemoryKind.SAVED_ITEM, item.kind)
        assertEquals(setOf("arxiv", "ml"), item.tags)
        assertEquals(0.9, item.importance)
        assertEquals(mapOf("arxivId" to "1234.5678"), item.metadata)
        assertEquals(clock.now(), item.createdAt)
        assertEquals(listOf("id-1"), index.search(embedder.embed("квантование"), 5).map { it.id })
    }

    @Test
    fun `remember applies defaults`() {
        val payload = success(catalog.call("munin.remember", args("""{"content":"Заметка"}""")))

        assertEquals("episode", payload["kind"]?.jsonPrimitive?.content)
        val item = store.get("id-1")!!
        assertEquals(MemoryKind.EPISODE, item.kind)
        assertEquals(0.5, item.importance)
        assertTrue(item.tags.isEmpty())
        assertTrue(item.metadata.isEmpty())
    }

    @Test
    fun `remember rejects invalid arguments`() {
        assertTrue(failure(catalog.call("munin.remember", args("{}"))).lowercase().contains("content"))
        assertTrue(failure(catalog.call("munin.remember", args("""{"content":"   "}"""))).lowercase().contains("content"))
        assertTrue(failure(catalog.call("munin.remember", args("""{"content":"x","kind":"unknown"}"""))).lowercase().contains("kind"))
        assertTrue(failure(catalog.call("munin.remember", args("""{"content":"x","importance":2}"""))).lowercase().contains("importance"))
        assertTrue(failure(catalog.call("munin.remember", args("""{"content":"x","tags":"nope"}"""))).lowercase().contains("tags"))
        assertTrue(failure(catalog.call("munin.remember", args("""{"content":"x","metadata":{"a":1}}"""))).lowercase().contains("metadata"))
        assertTrue(failure(catalog.call("munin.remember", args("""{"content":1}"""))).lowercase().contains("content"))
        assertTrue(store.list().isEmpty())
    }

    @Test
    fun `unknown tool fails`() {
        assertTrue(failure(catalog.call("munin.nope", args("{}"))).contains("Unknown tool"))
    }

    @Test
    fun `recall returns matching memories as json`() {
        catalog.call("munin.remember", args("""{"content":"Статья про квантование","tags":["ml"]}"""))
        catalog.call("munin.remember", args("""{"content":"Рецепт борща"}"""))

        val payload = success(catalog.call("munin.recall", args("""{"query":"квантование","limit":3}""")))
        val memories = payload["memories"]!!.jsonArray

        assertEquals(1, memories.size)
        val first = memories[0].jsonObject
        assertEquals("id-1", first["id"]?.jsonPrimitive?.content)
        assertEquals("Статья про квантование", first["content"]?.jsonPrimitive?.content)
        assertTrue(first["score"]!!.jsonPrimitive.double > 0.0)
        assertEquals(listOf("ml"), first["tags"]!!.jsonArray.map { it.jsonPrimitive.content })
    }

    @Test
    fun `recall rejects missing query and out of range limit`() {
        assertTrue(failure(catalog.call("munin.recall", args("{}"))).contains("query"))
        assertTrue(failure(catalog.call("munin.recall", args("""{"query":"x","limit":0}"""))).contains("limit"))
        assertTrue(failure(catalog.call("munin.recall", args("""{"query":"x","limit":51}"""))).contains("limit"))
        assertTrue(failure(catalog.call("munin.recall", args("""{"query":"x","limit":"5"}"""))).contains("limit"))
    }

    @Test
    fun `update_profile merges facts lists and replaces rules`() {
        val first = success(
            catalog.call(
                "munin.update_profile",
                args("""{"facts":{"language":"ru"},"lists":{"arxiv.categories":["cs.LG","cs.CL"]},"rules":["be brief"]}"""),
            ),
        )
        assertEquals(1, first["version"]!!.jsonPrimitive.long)

        val second = success(
            catalog.call(
                "munin.update_profile",
                args("""{"facts":{"city":"Minsk"},"lists":{"arxiv.categories":[]},"rules":["new rule"]}"""),
            ),
        )
        assertEquals(2, second["version"]!!.jsonPrimitive.long)
        val profile = personaStore.get()
        assertEquals(mapOf("language" to "ru", "city" to "Minsk"), profile.facts)
        assertTrue(profile.lists.isEmpty())
        assertEquals(listOf("new rule"), profile.rules)
        assertEquals(clock.now(), profile.updatedAt)
    }

    @Test
    fun `update_profile rejects empty or malformed updates`() {
        assertTrue(failure(catalog.call("munin.update_profile", args("{}"))).contains("No profile changes"))
        assertTrue(failure(catalog.call("munin.update_profile", args("""{"facts":[]}"""))).lowercase().contains("facts"))
        assertTrue(failure(catalog.call("munin.update_profile", args("""{"facts":{"a":1}}"""))).lowercase().contains("facts"))
        assertTrue(failure(catalog.call("munin.update_profile", args("""{"rules":"nope"}"""))).lowercase().contains("rules"))
        assertTrue(failure(catalog.call("munin.update_profile", args("""{"unknown":{}}"""))).contains("Unknown argument"))
        assertEquals(PersonaProfile(), personaStore.get())
    }

    @Test
    fun `forget removes memory and its vector`() {
        catalog.call("munin.remember", args("""{"content":"Статья про квантование"}"""))
        assertEquals(1, store.list().size)

        val payload = success(catalog.call("munin.forget", args("""{"id":"id-1"}""")))

        assertTrue(payload["removed"]!!.jsonPrimitive.boolean)
        assertEquals("id-1", payload["id"]!!.jsonPrimitive.content)
        assertTrue(store.list().isEmpty())
        assertTrue(index.search(embedder.embed("квантование"), 5).isEmpty())
        assertTrue(failure(catalog.call("munin.forget", args("""{"id":"id-1"}"""))).contains("id-1"))
        assertTrue(failure(catalog.call("munin.forget", args("{}"))).contains("id"))
    }
}
