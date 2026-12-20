package dev.fqinglars.munin.storage

import dev.fqinglars.munin.memory.SystemClock
import dev.fqinglars.munin.model.PersonaProfile
import dev.fqinglars.munin.port.Clock
import dev.fqinglars.munin.port.PersonaStore
import java.time.Instant

class SqlitePersonaStore(
    private val db: SqlDatabase,
    private val clock: Clock = SystemClock,
) : PersonaStore {
    override fun get(): PersonaProfile {
        return db.query(
            "SELECT facts_json, lists_json, rules_json, version, updated_at FROM persona_profile WHERE id = 1",
        ) { row ->
            PersonaProfile(
                facts = StorageJson.decodeStringMap(row.string("facts_json") ?: "{}"),
                lists = StorageJson.decodeStringListMap(row.string("lists_json") ?: "{}"),
                rules = StorageJson.decodeStringList(row.string("rules_json") ?: "[]"),
                version = row.long("version") ?: 0,
                updatedAt = row.long("updated_at")?.let { Instant.ofEpochMilli(it) },
            )
        }.firstOrNull() ?: PersonaProfile()
    }

    override fun update(transform: (PersonaProfile) -> PersonaProfile): PersonaProfile {
        return db.transaction {
            val current = get()
            val updated = transform(current).copy(version = current.version + 1, updatedAt = clock.now())
            db.update(
                """
                INSERT INTO persona_profile (id, facts_json, lists_json, rules_json, version, updated_at)
                VALUES (1, ?, ?, ?, ?, ?)
                ON CONFLICT(id) DO UPDATE SET
                    facts_json = excluded.facts_json,
                    lists_json = excluded.lists_json,
                    rules_json = excluded.rules_json,
                    version = excluded.version,
                    updated_at = excluded.updated_at
                """.trimIndent(),
                listOf(
                    StorageJson.encodeStringMap(updated.facts),
                    StorageJson.encodeStringListMap(updated.lists),
                    StorageJson.encodeStringList(updated.rules),
                    updated.version,
                    updated.updatedAt?.toEpochMilli(),
                ),
            )
            updated
        }
    }
}
