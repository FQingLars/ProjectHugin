package dev.fqinglars.hugin.session

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class SessionTurn(
    val transcript: String,
    val assistantText: String? = null,
)

@Serializable
data class SessionHistoryEntry(
    val id: String,
    val startedAtMs: Long,
    val finishedAtMs: Long = startedAtMs,
    val trigger: String? = null,
    val transcript: String? = null,
    val assistantText: String? = null,
    val turns: List<SessionTurn> = emptyList(),
    val error: String? = null,
    val inputDeviceName: String? = null,
) {
    val hasContent: Boolean
        get() = turns.isNotEmpty() ||
            !transcript.isNullOrBlank() ||
            !assistantText.isNullOrBlank() ||
            !error.isNullOrBlank()

    fun allTurns(): List<SessionTurn> =
        if (turns.isNotEmpty()) {
            turns
        } else if (!transcript.isNullOrBlank() || !assistantText.isNullOrBlank()) {
            listOf(SessionTurn(transcript.orEmpty(), assistantText))
        } else {
            emptyList()
        }

    fun displayTitle(): String {
        val first = allTurns().firstOrNull()?.transcript?.trim().orEmpty()
        return first.ifEmpty { "Голосовая сессия" }
    }

    fun previewText(): String {
        val last = allTurns().lastOrNull()
        val answer = last?.assistantText?.trim().orEmpty()
        return answer.ifEmpty { last?.transcript?.trim().orEmpty() }
    }
}

class SessionHistoryStore(
    private val file: File,
    private val maxEntries: Int = 200,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun load(): List<SessionHistoryEntry> {
        if (!file.isFile) return emptyList()
        val raw = runCatching { file.readText() }.getOrNull() ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return try {
            json.decodeFromString<List<SessionHistoryEntry>>(raw).filter { it.hasContent }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun add(entry: SessionHistoryEntry): List<SessionHistoryEntry> {
        if (entry.id.isBlank() || !entry.hasContent) return load()
        val updated = (listOf(entry) + load().filterNot { it.id == entry.id }).take(maxEntries)
        persist(updated)
        return updated
    }

    fun delete(id: String): List<SessionHistoryEntry> {
        val updated = load().filterNot { it.id == id }
        persist(updated)
        return updated
    }

    fun clear(): List<SessionHistoryEntry> {
        persist(emptyList())
        return emptyList()
    }

    private fun persist(entries: List<SessionHistoryEntry>) {
        val parent = file.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val serialized = json.encodeToString(entries)
        val tmp = File(file.parentFile, file.name + ".tmp")
        runCatching {
            tmp.writeText(serialized)
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                file.writeText(serialized)
                tmp.delete()
            }
        }.onFailure {
            runCatching { file.writeText(serialized) }
            runCatching { tmp.delete() }
        }
    }
}

object SessionHistory {
    private val lock = Any()
    private var store: SessionHistoryStore? = null
    private val _entries = MutableStateFlow<List<SessionHistoryEntry>>(emptyList())
    val entries: StateFlow<List<SessionHistoryEntry>> = _entries.asStateFlow()

    fun initialize(context: Context) {
        synchronized(lock) {
            if (store != null) return
            val created = SessionHistoryStore(File(context.applicationContext.filesDir, "session_history.json"))
            store = created
            _entries.value = created.load()
        }
    }

    fun add(entry: SessionHistoryEntry) {
        synchronized(lock) {
            val current = store ?: return
            _entries.value = current.add(entry)
        }
    }

    fun delete(id: String) {
        synchronized(lock) {
            val current = store ?: return
            _entries.value = current.delete(id)
        }
    }

    fun clear() {
        synchronized(lock) {
            val current = store ?: return
            _entries.value = current.clear()
        }
    }
}
