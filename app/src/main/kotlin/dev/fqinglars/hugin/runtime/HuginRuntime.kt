package dev.fqinglars.hugin.runtime

import android.content.Context
import dev.fqinglars.hugin.agent.MuninAgentMemory
import dev.fqinglars.hugin.storage.AndroidSqlDatabase
import dev.fqinglars.munin.memory.ContextAssembler
import dev.fqinglars.munin.memory.HashingEmbeddingProvider
import dev.fqinglars.munin.memory.HybridMemoryRetriever
import dev.fqinglars.munin.memory.SystemClock
import dev.fqinglars.munin.memory.UuidIdGenerator
import dev.fqinglars.munin.port.EmbeddingProvider
import dev.fqinglars.munin.port.EpisodicStore
import dev.fqinglars.munin.port.MemoryRetriever
import dev.fqinglars.munin.port.PersonaStore
import dev.fqinglars.munin.port.VectorIndex
import dev.fqinglars.munin.port.WorkingContextStore
import dev.fqinglars.munin.storage.SqlDatabase
import dev.fqinglars.munin.storage.SqliteEpisodicStore
import dev.fqinglars.munin.storage.SqlitePersonaStore
import dev.fqinglars.munin.storage.SqliteSchema
import dev.fqinglars.munin.storage.SqliteVectorIndex
import dev.fqinglars.munin.storage.SqliteWorkingContextStore
import dev.fqinglars.munin.tools.MemoryToolCatalog
import java.io.Closeable

class HuginRuntime(context: Context) : Closeable {
    private val database: SqlDatabase = AndroidSqlDatabase.open(context.applicationContext, "munin.db")

    val personaStore: PersonaStore
    val episodicStore: EpisodicStore
    val vectorIndex: VectorIndex
    val workingContext: WorkingContextStore
    val embeddingProvider: EmbeddingProvider
    val memoryRetriever: MemoryRetriever
    val contextAssembler: ContextAssembler
    val memoryToolCatalog: MemoryToolCatalog
    val memoryRecorder: MuninAgentMemory

    init {
        SqliteSchema.migrate(database)
        personaStore = SqlitePersonaStore(database, SystemClock)
        episodicStore = SqliteEpisodicStore(database)
        vectorIndex = SqliteVectorIndex(database)
        workingContext = SqliteWorkingContextStore(database, SystemClock)
        embeddingProvider = HashingEmbeddingProvider(32)
        memoryRetriever = HybridMemoryRetriever(episodicStore, vectorIndex, embeddingProvider)
        contextAssembler = ContextAssembler(personaStore, workingContext, memoryRetriever)
        memoryToolCatalog = MemoryToolCatalog(
            personaStore = personaStore,
            episodicStore = episodicStore,
            vectorIndex = vectorIndex,
            embeddingProvider = embeddingProvider,
            memoryRetriever = memoryRetriever,
            clock = SystemClock,
            idGenerator = UuidIdGenerator,
        )
        memoryRecorder = MuninAgentMemory(
            episodicStore = episodicStore,
            vectorIndex = vectorIndex,
            embeddingProvider = embeddingProvider,
            clock = SystemClock,
            idGenerator = UuidIdGenerator,
        )
    }

    override fun close() {
        runCatching { database.close() }
    }
}
