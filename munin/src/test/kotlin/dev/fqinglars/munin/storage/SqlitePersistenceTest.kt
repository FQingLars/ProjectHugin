package dev.fqinglars.munin.storage

import dev.fqinglars.munin.FakeClock
import dev.fqinglars.munin.KeywordEmbeddingProvider
import dev.fqinglars.munin.memory.HybridMemoryRetriever
import dev.fqinglars.munin.memoryOf
import dev.fqinglars.munin.model.ConversationTurn
import dev.fqinglars.munin.model.MemoryItem
import dev.fqinglars.munin.model.MemoryKind
import dev.fqinglars.munin.model.MemoryQuery
import dev.fqinglars.munin.model.TurnRole
import dev.fqinglars.munin.tools.MemoryToolCatalog
import dev.fqinglars.munin.tools.ToolResult
import dev.fqinglars.munin.userTurn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.Duration
import java.time.Instant

class SqlitePersistenceTest {
    @TempDir
    lateinit var tempDir: File

    private val clock = FakeClock()
    private val t0 = Instant.parse("2026-01-01T00:00:00Z")

    private fun open(name: String = "munin.db"): Pair<SqlDatabase, File> {
        val file = File(tempDir, name)
        val db = JdbcSqliteDatabase(file.absolutePath)
        SqliteSchema.migrate(db)
        return db to file
    }

    @Test
    fun `schema migration is idempotent and tracks version`() {
        val (db, _) = open()

        assertEquals(1, SqliteSchema.currentVersion(db))
        assertEquals(1, SqliteSchema.migrate(db))
        assertThrows(IllegalArgumentException::class.java) { SqliteSchema.migrate(db, 2) }

        db.exec("PRAGMA user_version = 99")
        assertThrows(IllegalStateException::class.java) { SqliteSchema.migrate(db) }
        db.close()
    }

    @Test
    fun `persona profile persists across reopen including unicode`() {
        val (firstDb, file) = open()
        val firstStore = SqlitePersonaStore(firstDb, clock)
        assertTrue(firstStore.get().isEmpty)

        val updated = firstStore.update {
            it.copy(
                facts = mapOf("language" to "ru", "city" to "Минск"),
                lists = mapOf("arxiv.categories" to listOf("cs.LG", "cs.CL")),
                rules = listOf("be brief", "говори по-русски"),
            )
        }
        assertEquals(1, updated.version)
        assertEquals(clock.now(), updated.updatedAt)
        firstDb.close()

        val secondDb = JdbcSqliteDatabase(file.absolutePath)
        SqliteSchema.migrate(secondDb)
        val loaded = SqlitePersonaStore(secondDb, clock).get()

        assertEquals(updated, loaded)
        assertEquals("Минск", loaded.facts["city"])
        secondDb.close()
    }

    @Test
    fun `episodic store persists save get delete and list order`() {
        val (firstDb, file) = open()
        val store = SqliteEpisodicStore(firstDb)
        val old = memoryOf("old", "old content", createdAt = t0, tags = setOf("a"), importance = 0.2, feedbackScore = -0.5)
        val mid = memoryOf("mid", "mid content", createdAt = t0.plusSeconds(30))
        val new = memoryOf("new", "new content", createdAt = t0.plusSeconds(60), kind = MemoryKind.SAVED_ITEM, tags = setOf("x", "y"))
        store.save(old)
        store.save(mid)
        store.save(new)

        assertEquals(old, store.get("old"))
        assertEquals(listOf("new", "mid", "old"), store.list().map { it.id })
        assertEquals(listOf("new", "mid"), store.list(2).map { it.id })
        assertTrue(store.delete("mid"))
        assertFalse(store.delete("mid"))
        firstDb.close()

        val secondDb = JdbcSqliteDatabase(file.absolutePath)
        SqliteSchema.migrate(secondDb)
        val reopened = SqliteEpisodicStore(secondDb)
        assertEquals(new, reopened.get("new"))
        assertNull(reopened.get("mid"))
        assertEquals(listOf("new", "old"), reopened.list().map { it.id })
        secondDb.close()
    }

    @Test
    fun `episodic store overwrites existing id`() {
        val (db, _) = open()
        val store = SqliteEpisodicStore(db)
        store.save(memoryOf("a", "first", createdAt = t0))
        store.save(memoryOf("a", "second", createdAt = t0, importance = 0.9))

        assertEquals("second", store.get("a")?.content)
        assertEquals(0.9, store.get("a")?.importance)
        assertEquals(1, store.list().size)
        db.close()
    }

    @Test
    fun `vector index persists search remove and validates dimensions`() {
        val (firstDb, file) = open()
        val index = SqliteVectorIndex(firstDb)
        index.upsert("a", floatArrayOf(1f, 0f))
        index.upsert("b", floatArrayOf(0f, 1f))

        val matches = index.search(floatArrayOf(0.9f, 0.1f), 10)
        assertEquals(listOf("a", "b"), matches.map { it.id })
        assertTrue(matches[0].score > 0.99)
        assertThrows(IllegalArgumentException::class.java) { index.upsert("c", floatArrayOf(1f, 0f, 0f)) }
        assertThrows(IllegalArgumentException::class.java) { index.search(floatArrayOf(1f, 0f, 0f), 5) }
        assertThrows(IllegalArgumentException::class.java) { index.upsert("d", floatArrayOf()) }

        index.remove("a")
        firstDb.close()

        val secondDb = JdbcSqliteDatabase(file.absolutePath)
        SqliteSchema.migrate(secondDb)
        val reopened = SqliteVectorIndex(secondDb)
        assertEquals(listOf("b"), reopened.search(floatArrayOf(1f, 0f), 10).map { it.id })
        assertTrue(reopened.search(floatArrayOf(1f, 0f), 0).isEmpty())
        secondDb.close()
    }

    @Test
    fun `vector index zero vector scores zero`() {
        val (db, _) = open()
        val index = SqliteVectorIndex(db)
        index.upsert("zero", floatArrayOf(0f, 0f))

        val matches = index.search(floatArrayOf(1f, 0f), 5)
        assertEquals(0.0, matches.single().score, 1e-9)
        db.close()
    }

    @Test
    fun `working context persists enforces max turns and session isolation`() {
        val (firstDb, file) = open()
        val store = SqliteWorkingContextStore(firstDb, clock, ttl = Duration.ofMinutes(15), maxTurns = 3)
        store.append("s1", userTurn("one", clock.now()))
        store.append("s1", userTurn("two", clock.now()))
        store.append("s1", userTurn("three", clock.now()))
        store.append("s1", userTurn("four", clock.now()))
        store.append("s2", userTurn("other", clock.now()))

        assertEquals(listOf("two", "three", "four"), store.recent("s1").map { it.text })
        assertEquals(listOf("three", "four"), store.recent("s1", 2).map { it.text })
        assertEquals(listOf("other"), store.recent("s2").map { it.text })

        store.clear("s1")
        assertTrue(store.recent("s1").isEmpty())
        assertEquals(listOf("other"), store.recent("s2").map { it.text })
        firstDb.close()

        val secondDb = JdbcSqliteDatabase(file.absolutePath)
        SqliteSchema.migrate(secondDb)
        val reopened = SqliteWorkingContextStore(secondDb, clock, ttl = Duration.ofMinutes(15), maxTurns = 3)
        assertEquals(listOf("other"), reopened.recent("s2").map { it.text })
        secondDb.close()
    }

    @Test
    fun `working context expires sessions after ttl boundary`() {
        val (db, _) = open()
        val store = SqliteWorkingContextStore(db, clock, ttl = Duration.ofMinutes(15), maxTurns = 5)
        store.append("s1", userTurn("hello", clock.now()))

        clock.advance(Duration.ofMinutes(14))
        assertEquals(1, store.recent("s1").size)

        clock.advance(Duration.ofMinutes(1))
        assertTrue(store.recent("s1").isEmpty())

        store.append("s1", userTurn("новое приветствие", clock.now()))
        assertEquals(listOf("новое приветствие"), store.recent("s1").map { it.text })
        db.close()
    }

    @Test
    fun `memory tool catalog works end to end with sqlite stores`() {
        val (db, file) = open()
        val personaStore = SqlitePersonaStore(db, clock)
        val episodicStore = SqliteEpisodicStore(db)
        val vectorIndex = SqliteVectorIndex(db)
        val embedder = KeywordEmbeddingProvider(listOf("квантование", "arxiv"))
        val retriever = HybridMemoryRetriever(episodicStore, vectorIndex, embedder)
        var nextId = 0
        val catalog = MemoryToolCatalog(
            personaStore = personaStore,
            episodicStore = episodicStore,
            vectorIndex = vectorIndex,
            embeddingProvider = embedder,
            memoryRetriever = retriever,
            clock = clock,
            idGenerator = { "id-" + (++nextId) },
        )
        fun args(json: String) = Json.parseToJsonElement(json).jsonObject

        val remember = catalog.call("munin.remember", args("""{"content":"Статья про квантование","tags":["ml"]}"""))
        assertTrue(remember is ToolResult.Success)
        val recall = catalog.call("munin.recall", args("""{"query":"квантование"}"""))
        assertTrue(recall is ToolResult.Success)
        assertTrue((recall as ToolResult.Success).content.contains("id-1"))
        assertTrue(catalog.call("munin.update_profile", args("""{"facts":{"language":"ru"},"rules":["be brief"]}""")) is ToolResult.Success)
        db.close()

        val secondDb = JdbcSqliteDatabase(file.absolutePath)
        SqliteSchema.migrate(secondDb)
        val reopenedPersona = SqlitePersonaStore(secondDb, clock)
        val reopenedEpisodic = SqliteEpisodicStore(secondDb)
        val reopenedVectors = SqliteVectorIndex(secondDb)
        assertEquals("ru", reopenedPersona.get().facts["language"])
        assertEquals(listOf("be brief"), reopenedPersona.get().rules)
        assertNotNull(reopenedEpisodic.get("id-1"))
        assertEquals(listOf("id-1"), reopenedVectors.search(embedder.embed("квантование"), 5).map { it.id })

        val secondCatalog = MemoryToolCatalog(
            personaStore = reopenedPersona,
            episodicStore = reopenedEpisodic,
            vectorIndex = reopenedVectors,
            embeddingProvider = embedder,
            memoryRetriever = HybridMemoryRetriever(reopenedEpisodic, reopenedVectors, embedder),
            clock = clock,
            idGenerator = { "unused" },
        )
        assertTrue(secondCatalog.call("munin.forget", args("""{"id":"id-1"}""")) is ToolResult.Success)
        assertNull(reopenedEpisodic.get("id-1"))
        assertTrue(reopenedVectors.search(embedder.embed("квантование"), 5).isEmpty())
        secondDb.close()
    }
}
