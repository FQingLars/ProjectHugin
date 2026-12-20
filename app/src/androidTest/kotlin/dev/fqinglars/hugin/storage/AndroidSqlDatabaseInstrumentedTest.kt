package dev.fqinglars.hugin.storage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.fqinglars.munin.memory.HashingEmbeddingProvider
import dev.fqinglars.munin.memory.HybridMemoryRetriever
import dev.fqinglars.munin.memory.UuidIdGenerator
import dev.fqinglars.munin.model.ConversationTurn
import dev.fqinglars.munin.model.MemoryItem
import dev.fqinglars.munin.model.MemoryKind
import dev.fqinglars.munin.model.MemoryQuery
import dev.fqinglars.munin.model.TurnRole
import dev.fqinglars.munin.port.Clock
import dev.fqinglars.munin.storage.SqlDatabase
import dev.fqinglars.munin.storage.SqliteEpisodicStore
import dev.fqinglars.munin.storage.SqlitePersonaStore
import dev.fqinglars.munin.storage.SqliteSchema
import dev.fqinglars.munin.storage.SqliteVectorIndex
import dev.fqinglars.munin.storage.SqliteWorkingContextStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Duration
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class AndroidSqlDatabaseInstrumentedTest {
    private lateinit var context: Context
    private lateinit var dbName: String
    private lateinit var dbFile: File
    private var db: SqlDatabase? = null

    private val fixedInstant = Instant.parse("2026-12-20T20:00:00Z")
    private val clock = FixedClock(fixedInstant)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbName = "munin-instrumented-" + System.nanoTime() + ".db"
        dbFile = File(context.filesDir, dbName)
        deleteDbFiles()
    }

    @After
    fun tearDown() {
        db?.close()
        db = null
        deleteDbFiles()
    }

    private fun deleteDbFiles() {
        deleteDatabaseFile(dbFile)
    }

    private fun deleteDatabaseFile(file: File) {
        File(file.path).delete()
        File(file.path + "-journal").delete()
        File(file.path + "-wal").delete()
        File(file.path + "-shm").delete()
    }

    private fun open(): SqlDatabase {
        val opened = AndroidSqlDatabase.open(context, dbName)
        SqliteSchema.migrate(opened)
        db = opened
        return opened
    }

    @Test
    fun persistsAcrossReopen() {
        val first = open()
        val persona = SqlitePersonaStore(first, clock)
        val episodic = SqliteEpisodicStore(first)
        val vectors = SqliteVectorIndex(first)
        val working = SqliteWorkingContextStore(first, clock, ttl = Duration.ofMinutes(15), maxTurns = 3)
        val embedder = HashingEmbeddingProvider(32)

        val updated = persona.update {
            it.copy(
                facts = mapOf("language" to "ru", "city" to "Минск"),
                lists = mapOf("arxiv.categories" to listOf("cs.LG", "cs.CL")),
                rules = listOf("be brief"),
            )
        }
        val item = MemoryItem(
            id = "m1",
            kind = MemoryKind.SAVED_ITEM,
            content = "Статья про квантование нейросетей",
            metadata = mapOf("arxivId" to "1234.5678"),
            tags = setOf("ml", "arxiv"),
            importance = 0.9,
            feedbackScore = 0.25,
            createdAt = clock.now(),
            lastAccessedAt = clock.now(),
        )
        episodic.save(item)
        vectors.upsert(item.id, embedder.embed(item.content))
        working.append("s1", ConversationTurn(TurnRole.USER, "привет", clock.now()))
        working.append("s1", ConversationTurn(TurnRole.ASSISTANT, "здравствуйте", clock.now()))
        first.close()
        db = null

        // Simulate an app restart: a brand-new connection to the same database file.
        val second = open()
        assertEquals(updated, SqlitePersonaStore(second, clock).get())
        val reopenedEpisodic = SqliteEpisodicStore(second)
        assertEquals(item, reopenedEpisodic.get("m1"))
        assertEquals(listOf("m1"), reopenedEpisodic.list().map { it.id })
        val reopenedVectors = SqliteVectorIndex(second)
        val matches = reopenedVectors.search(embedder.embed("квантование"), 5)
        assertEquals(listOf("m1"), matches.map { it.id })
        assertEquals(
            listOf("привет", "здравствуйте"),
            SqliteWorkingContextStore(second, clock, ttl = Duration.ofMinutes(15), maxTurns = 3).recent("s1").map { it.text },
        )
        val recalled = HybridMemoryRetriever(reopenedEpisodic, reopenedVectors, embedder).retrieve(MemoryQuery("квантование", 5))
        assertEquals(listOf("m1"), recalled.map { it.item.id })

        val updatedAgain = SqlitePersonaStore(second, clock).update {
            it.copy(facts = it.facts + ("city" to "Гомель"))
        }
        assertEquals(2, updatedAgain.version)
        second.close()
        db = null

        val third = open()
        val persisted = SqlitePersonaStore(third, clock).get()
        assertEquals("Гомель", persisted.facts["city"])
        assertEquals(2, persisted.version)
    }

    @Test
    fun workingContextTtlAndMaxTurnsOnAndroidSqlite() {
        val opened = open()
        val store = SqliteWorkingContextStore(opened, clock, ttl = Duration.ofMinutes(15), maxTurns = 2)
        store.append("s1", ConversationTurn(TurnRole.USER, "one", fixedInstant))
        store.append("s1", ConversationTurn(TurnRole.USER, "two", fixedInstant.plusSeconds(1)))
        store.append("s1", ConversationTurn(TurnRole.USER, "three", fixedInstant.plusSeconds(2)))
        assertEquals(listOf("two", "three"), store.recent("s1").map { it.text })

        val later = FixedClock(fixedInstant.plusSeconds(2).plus(Duration.ofMinutes(15)))
        val ttlStore = SqliteWorkingContextStore(opened, later, ttl = Duration.ofMinutes(15), maxTurns = 2)
        assertTrue(ttlStore.recent("s1").isEmpty())
    }

    @Test
    fun deleteAndForgetPersistAcrossReopen() {
        val opened = open()
        val episodic = SqliteEpisodicStore(opened)
        val vectors = SqliteVectorIndex(opened)
        episodic.save(MemoryItem(id = "a", content = "квантование", createdAt = clock.now()))
        vectors.upsert("a", floatArrayOf(1f, 0f))
        assertTrue(episodic.delete("a"))
        vectors.remove("a")
        assertFalse(episodic.delete("a"))
        assertNull(episodic.get("a"))
        opened.close()
        db = null

        val reopened = open()
        assertNull(SqliteEpisodicStore(reopened).get("a"))
        assertTrue(SqliteVectorIndex(reopened).search(floatArrayOf(1f, 0f), 5).isEmpty())
    }

    @Test
    fun schemaIsIdempotentAndRejectsNewerVersions() {
        val opened = open()
        assertEquals(1, SqliteSchema.migrate(opened))
        assertEquals(1, SqliteSchema.currentVersion(opened))
        opened.exec("PRAGMA user_version = 99")
        assertThrows(IllegalStateException::class.java) { SqliteSchema.migrate(opened) }
        assertNotNull(SqlitePersonaStore(opened, clock).get())
    }


    @Test
    fun processRestartFixture() {
        val phase = InstrumentationRegistry.getArguments().getString("phase")
        assumeTrue("Manual two-phase test: pass -e phase write, force-stop app, then -e phase verify", phase == "write" || phase == "verify")
        val fileName = "munin-restart-check.db"
        val file = File(context.filesDir, fileName)
        if (phase == "write") {
            deleteDatabaseFile(file)
            val db = AndroidSqlDatabase.open(context, fileName)
            SqliteSchema.migrate(db)
            val persona = SqlitePersonaStore(db, clock)
            val updated = persona.update {
                it.copy(facts = mapOf("check" to "before-restart"), rules = listOf("persist"))
            }
            SqliteEpisodicStore(db).save(
                MemoryItem(id = "restart-1", content = "Переживёт перезапуск", createdAt = clock.now()),
            )
            SqliteVectorIndex(db).upsert("restart-1", floatArrayOf(0.5f, 0.5f))
            SqliteWorkingContextStore(db, clock, ttl = Duration.ofMinutes(15), maxTurns = 5)
                .append("restart-session", ConversationTurn(TurnRole.USER, "перезапуск", clock.now()))
            db.close()
            assertEquals(1, updated.version)
        } else {
            assertTrue("Fixture database must survive process restart", file.exists())
            val db = AndroidSqlDatabase.open(context, fileName)
            SqliteSchema.migrate(db)
            try {
                val persona = SqlitePersonaStore(db, clock).get()
                assertEquals("before-restart", persona.facts["check"])
                assertEquals(listOf("persist"), persona.rules)
                assertEquals(1, persona.version)
                val item = SqliteEpisodicStore(db).get("restart-1")
                assertNotNull(item)
                assertEquals("Переживёт перезапуск", item?.content)
                assertEquals(listOf("restart-1"), SqliteVectorIndex(db).search(floatArrayOf(1f, 0f), 5).map { it.id })
                assertEquals(
                    listOf("перезапуск"),
                    SqliteWorkingContextStore(db, clock, ttl = Duration.ofMinutes(15), maxTurns = 5)
                        .recent("restart-session").map { it.text },
                )
            } finally {
                db.close()
                deleteDatabaseFile(file)
            }
        }
    }

    private class FixedClock(private val instant: Instant) : Clock {
        override fun now(): Instant = instant
    }
}
