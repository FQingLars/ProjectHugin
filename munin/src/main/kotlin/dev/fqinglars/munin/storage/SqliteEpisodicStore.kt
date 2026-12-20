package dev.fqinglars.munin.storage

import dev.fqinglars.munin.model.MemoryItem
import dev.fqinglars.munin.model.MemoryKind
import dev.fqinglars.munin.port.EpisodicStore
import java.time.Instant

class SqliteEpisodicStore(private val db: SqlDatabase) : EpisodicStore {
    override fun save(item: MemoryItem) {
        db.update(
            """
            INSERT INTO memories (
                id, kind, content, metadata_json, tags_json, importance, feedback_score, created_at, last_accessed_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
                kind = excluded.kind,
                content = excluded.content,
                metadata_json = excluded.metadata_json,
                tags_json = excluded.tags_json,
                importance = excluded.importance,
                feedback_score = excluded.feedback_score,
                created_at = excluded.created_at,
                last_accessed_at = excluded.last_accessed_at
            """.trimIndent(),
            listOf(
                item.id,
                item.kind.name,
                item.content,
                StorageJson.encodeStringMap(item.metadata),
                StorageJson.encodeStringSet(item.tags),
                item.importance,
                item.feedbackScore,
                item.createdAt.toEpochMilli(),
                item.lastAccessedAt.toEpochMilli(),
            ),
        )
    }

    override fun get(id: String): MemoryItem? =
        db.query("SELECT * FROM memories WHERE id = ?", listOf(id)) { row -> row.toMemoryItem() }.firstOrNull()

    override fun delete(id: String): Boolean =
        db.update("DELETE FROM memories WHERE id = ?", listOf(id)) > 0

    override fun list(limit: Int): List<MemoryItem> {
        if (limit <= 0) return emptyList()
        return db.query(
            "SELECT * FROM memories ORDER BY created_at DESC, id ASC LIMIT ?",
            listOf(limit),
        ) { row -> row.toMemoryItem() }
    }

    private fun SqlRow.toMemoryItem(): MemoryItem {
        val createdAt = Instant.ofEpochMilli(long("created_at") ?: 0L)
        return MemoryItem(
            id = string("id") ?: throw IllegalStateException("Memory row is missing id"),
            kind = MemoryKind.valueOf(string("kind") ?: throw IllegalStateException("Memory row is missing kind")),
            content = string("content") ?: throw IllegalStateException("Memory row is missing content"),
            metadata = StorageJson.decodeStringMap(string("metadata_json") ?: "{}"),
            tags = StorageJson.decodeStringSet(string("tags_json") ?: "[]"),
            importance = double("importance") ?: 0.5,
            feedbackScore = double("feedback_score") ?: 0.0,
            createdAt = createdAt,
            lastAccessedAt = long("last_accessed_at")?.let { Instant.ofEpochMilli(it) } ?: createdAt,
        )
    }
}
