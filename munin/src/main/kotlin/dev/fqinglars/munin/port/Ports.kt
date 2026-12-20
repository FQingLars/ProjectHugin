package dev.fqinglars.munin.port

import dev.fqinglars.munin.model.ConversationTurn
import dev.fqinglars.munin.model.MemoryItem
import dev.fqinglars.munin.model.MemoryQuery
import dev.fqinglars.munin.model.PersonaProfile
import dev.fqinglars.munin.model.ScoredMemory
import java.time.Instant

fun interface Clock {
    fun now(): Instant
}

fun interface IdGenerator {
    fun next(): String
}

interface EmbeddingProvider {
    fun embed(text: String): FloatArray
}

data class VectorMatch(val id: String, val score: Double)

interface VectorIndex {
    fun upsert(id: String, vector: FloatArray)
    fun remove(id: String)
    fun search(vector: FloatArray, limit: Int): List<VectorMatch>
}

interface PersonaStore {
    fun get(): PersonaProfile
    fun update(transform: (PersonaProfile) -> PersonaProfile): PersonaProfile
}

interface EpisodicStore {
    fun save(item: MemoryItem)
    fun get(id: String): MemoryItem?
    fun delete(id: String): Boolean
    fun list(limit: Int = Int.MAX_VALUE): List<MemoryItem>
}

interface WorkingContextStore {
    fun append(sessionId: String, turn: ConversationTurn)
    fun recent(sessionId: String, limit: Int = Int.MAX_VALUE): List<ConversationTurn>
    fun clear(sessionId: String)
}

interface MemoryRetriever {
    fun retrieve(query: MemoryQuery): List<ScoredMemory>
}
