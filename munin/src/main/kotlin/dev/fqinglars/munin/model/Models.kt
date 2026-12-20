package dev.fqinglars.munin.model

import java.time.Instant

enum class MemoryKind { EPISODE, SAVED_ITEM, FEEDBACK, FACT }

data class MemoryItem(
    val id: String,
    val kind: MemoryKind = MemoryKind.EPISODE,
    val content: String,
    val metadata: Map<String, String> = emptyMap(),
    val tags: Set<String> = emptySet(),
    val importance: Double = 0.5,
    val feedbackScore: Double = 0.0,
    val createdAt: Instant,
    val lastAccessedAt: Instant = createdAt,
) {
    init {
        require(id.isNotBlank()) { "Memory id must not be blank" }
        require(content.isNotBlank()) { "Memory content must not be blank" }
        require(importance in 0.0..1.0) { "importance must be in 0..1, was $importance" }
    }
}

enum class TurnRole { USER, ASSISTANT }

data class ConversationTurn(
    val role: TurnRole,
    val text: String,
    val timestamp: Instant,
) {
    init {
        require(text.isNotBlank()) { "Turn text must not be blank" }
    }
}

data class PersonaProfile(
    val facts: Map<String, String> = emptyMap(),
    val lists: Map<String, List<String>> = emptyMap(),
    val rules: List<String> = emptyList(),
    val version: Long = 0,
    val updatedAt: Instant? = null,
) {
    val isEmpty: Boolean
        get() = facts.isEmpty() && lists.isEmpty() && rules.isEmpty()
}

data class MemoryQuery(val text: String, val limit: Int = 5) {
    init {
        require(limit > 0) { "limit must be positive" }
    }
}

data class ScoredMemory(val item: MemoryItem, val score: Double)

data class ContextConfig(
    val maxChars: Int = 4000,
    val maxMemories: Int = 5,
    val maxRecentTurns: Int = 6,
) {
    init {
        require(maxChars > 0) { "maxChars must be positive" }
        require(maxMemories >= 0) { "maxMemories must not be negative" }
        require(maxRecentTurns >= 0) { "maxRecentTurns must not be negative" }
    }
}

data class ContextRequest(
    val sessionId: String,
    val transcript: String,
    val maxChars: Int? = null,
    val excludeMemoryIds: Set<String> = emptySet(),
) {
    init {
        require(sessionId.isNotBlank()) { "sessionId must not be blank" }
        require(maxChars == null || maxChars > 0) { "maxChars must be positive" }
    }
}

data class ContextBlock(
    val persona: PersonaProfile,
    val memories: List<MemoryItem>,
    val recentTurns: List<ConversationTurn>,
    val text: String,
    val truncated: Boolean,
) {
    val isEmpty: Boolean
        get() = text.isEmpty()
}
