package dev.fqinglars.munin.storage

import dev.fqinglars.munin.memory.SystemClock
import dev.fqinglars.munin.model.ConversationTurn
import dev.fqinglars.munin.model.TurnRole
import dev.fqinglars.munin.port.Clock
import dev.fqinglars.munin.port.WorkingContextStore
import java.time.Duration
import java.time.Instant

class SqliteWorkingContextStore(
    private val db: SqlDatabase,
    private val clock: Clock = SystemClock,
    private val ttl: Duration = Duration.ofMinutes(15),
    private val maxTurns: Int = 20,
) : WorkingContextStore {
    init {
        require(!ttl.isZero && !ttl.isNegative) { "ttl must be positive" }
        require(maxTurns > 0) { "maxTurns must be positive" }
    }

    override fun append(sessionId: String, turn: ConversationTurn) {
        require(sessionId.isNotBlank()) { "sessionId must not be blank" }
        db.transaction {
            pruneExpired()
            db.update(
                "INSERT INTO working_turns (session_id, role, text, timestamp) VALUES (?, ?, ?, ?)",
                listOf(sessionId, turn.role.name, turn.text, turn.timestamp.toEpochMilli()),
            )
            db.update(
                """
                DELETE FROM working_turns
                WHERE session_id = ? AND id NOT IN (
                    SELECT id FROM working_turns
                    WHERE session_id = ?
                    ORDER BY timestamp DESC, id DESC
                    LIMIT ?
                )
                """.trimIndent(),
                listOf(sessionId, sessionId, maxTurns),
            )
        }
    }

    override fun recent(sessionId: String, limit: Int): List<ConversationTurn> {
        if (limit <= 0) return emptyList()
        db.transaction {
            pruneExpired()
        }
        val rows = db.query(
            """
            SELECT role, text, timestamp FROM working_turns
            WHERE session_id = ?
            ORDER BY timestamp DESC, id DESC
            LIMIT ?
            """.trimIndent(),
            listOf(sessionId, limit),
        ) { row ->
            ConversationTurn(
                role = TurnRole.valueOf(row.string("role") ?: throw IllegalStateException("Turn row is missing role")),
                text = row.string("text") ?: throw IllegalStateException("Turn row is missing text"),
                timestamp = Instant.ofEpochMilli(row.long("timestamp") ?: 0L),
            )
        }
        return rows.reversed()
    }

    override fun clear(sessionId: String) {
        db.update("DELETE FROM working_turns WHERE session_id = ?", listOf(sessionId))
    }

    private fun pruneExpired() {
        val now = clock.now().toEpochMilli()
        val cutoff = ttl.toMillis()
        db.update(
            """
            DELETE FROM working_turns
            WHERE session_id IN (
                SELECT session_id FROM working_turns
                GROUP BY session_id
                HAVING MAX(timestamp) + ? <= ?
            )
            """.trimIndent(),
            listOf(cutoff, now),
        )
    }
}
