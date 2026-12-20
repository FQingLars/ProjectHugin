package dev.fqinglars.munin.memory

import dev.fqinglars.munin.model.ConversationTurn
import dev.fqinglars.munin.model.MemoryItem
import dev.fqinglars.munin.model.PersonaProfile
import dev.fqinglars.munin.port.Clock
import dev.fqinglars.munin.port.EpisodicStore
import dev.fqinglars.munin.port.PersonaStore
import dev.fqinglars.munin.port.WorkingContextStore
import java.time.Duration

class InMemoryPersonaStore(
    private val clock: Clock = SystemClock,
    initial: PersonaProfile = PersonaProfile(),
) : PersonaStore {
    private var profile: PersonaProfile = initial

    @Synchronized
    override fun get(): PersonaProfile = profile

    @Synchronized
    override fun update(transform: (PersonaProfile) -> PersonaProfile): PersonaProfile {
        val updated = transform(profile).copy(version = profile.version + 1, updatedAt = clock.now())
        profile = updated
        return updated
    }
}

class InMemoryEpisodicStore : EpisodicStore {
    private val items = LinkedHashMap<String, MemoryItem>()

    @Synchronized
    override fun save(item: MemoryItem) {
        items[item.id] = item
    }

    @Synchronized
    override fun get(id: String): MemoryItem? = items[id]

    @Synchronized
    override fun delete(id: String): Boolean = items.remove(id) != null

    @Synchronized
    override fun list(limit: Int): List<MemoryItem> {
        if (limit <= 0) return emptyList()
        return items.values
            .sortedWith(compareByDescending<MemoryItem> { it.createdAt }.thenBy { it.id })
            .take(limit)
    }
}

class InMemoryWorkingContextStore(
    private val clock: Clock = SystemClock,
    private val ttl: Duration = Duration.ofMinutes(15),
    private val maxTurns: Int = 20,
) : WorkingContextStore {
    private val sessions = HashMap<String, ArrayDeque<ConversationTurn>>()

    init {
        require(!ttl.isZero && !ttl.isNegative) { "ttl must be positive" }
        require(maxTurns > 0) { "maxTurns must be positive" }
    }

    private fun prune(sessionId: String) {
        val turns = sessions[sessionId] ?: return
        val last = turns.lastOrNull()
        if (last == null || !last.timestamp.plus(ttl).isAfter(clock.now())) {
            sessions.remove(sessionId)
        }
    }

    @Synchronized
    override fun append(sessionId: String, turn: ConversationTurn) {
        require(sessionId.isNotBlank()) { "sessionId must not be blank" }
        prune(sessionId)
        val turns = sessions.getOrPut(sessionId) { ArrayDeque() }
        turns.addLast(turn)
        while (turns.size > maxTurns) turns.removeFirst()
    }

    @Synchronized
    override fun recent(sessionId: String, limit: Int): List<ConversationTurn> {
        prune(sessionId)
        if (limit <= 0) return emptyList()
        val turns = sessions[sessionId] ?: return emptyList()
        return turns.toList().takeLast(limit)
    }

    @Synchronized
    override fun clear(sessionId: String) {
        sessions.remove(sessionId)
    }
}
