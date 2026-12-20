package dev.fqinglars.munin.storage

object SqliteSchema {
    const val VERSION = 1

    private val createStatements = listOf(
        """
        CREATE TABLE IF NOT EXISTS persona_profile (
            id INTEGER PRIMARY KEY CHECK (id = 1),
            facts_json TEXT NOT NULL,
            lists_json TEXT NOT NULL,
            rules_json TEXT NOT NULL,
            version INTEGER NOT NULL,
            updated_at INTEGER
        )
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS memories (
            id TEXT PRIMARY KEY NOT NULL,
            kind TEXT NOT NULL,
            content TEXT NOT NULL,
            metadata_json TEXT NOT NULL,
            tags_json TEXT NOT NULL,
            importance REAL NOT NULL,
            feedback_score REAL NOT NULL,
            created_at INTEGER NOT NULL,
            last_accessed_at INTEGER NOT NULL
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS idx_memories_created_at ON memories(created_at DESC, id ASC)",
        """
        CREATE TABLE IF NOT EXISTS vectors (
            memory_id TEXT PRIMARY KEY NOT NULL,
            dimensions INTEGER NOT NULL,
            vector BLOB NOT NULL
        )
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS working_turns (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            session_id TEXT NOT NULL,
            role TEXT NOT NULL,
            text TEXT NOT NULL,
            timestamp INTEGER NOT NULL
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS idx_working_turns_session ON working_turns(session_id, timestamp, id)",
    )

    fun currentVersion(db: SqlDatabase): Int =
        db.query("PRAGMA user_version") { row -> row.int("user_version") ?: 0 }.firstOrNull() ?: 0

    fun migrate(db: SqlDatabase, targetVersion: Int = VERSION): Int {
        if (targetVersion > VERSION) {
            throw IllegalArgumentException("Unsupported target schema version " + targetVersion + "; max is " + VERSION)
        }
        val current = currentVersion(db)
        if (current > VERSION) {
            throw IllegalStateException("Database schema version " + current + " is newer than supported " + VERSION)
        }
        if (current == targetVersion) return current
        db.transaction {
            if (current < 1) createStatements.forEach { db.exec(it) }
            db.exec("PRAGMA user_version = " + targetVersion)
        }
        return targetVersion
    }
}
