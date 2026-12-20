package dev.fqinglars.munin.storage

import dev.fqinglars.munin.port.VectorIndex
import dev.fqinglars.munin.port.VectorMatch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

class SqliteVectorIndex(private val db: SqlDatabase) : VectorIndex {
    override fun upsert(id: String, vector: FloatArray) {
        validateVector(vector, "Vector")
        val existingDimension = db.query("SELECT dimensions FROM vectors LIMIT 1") { row -> row.int("dimensions") ?: 0 }.firstOrNull()
        if (existingDimension != null && existingDimension != vector.size) {
            throw IllegalArgumentException("Vector dimension " + vector.size + " does not match index dimension " + existingDimension)
        }
        db.update(
            """
            INSERT INTO vectors (memory_id, dimensions, vector) VALUES (?, ?, ?)
            ON CONFLICT(memory_id) DO UPDATE SET
                dimensions = excluded.dimensions,
                vector = excluded.vector
            """.trimIndent(),
            listOf(id, vector.size, encodeVector(vector)),
        )
    }

    override fun remove(id: String) {
        db.update("DELETE FROM vectors WHERE memory_id = ?", listOf(id))
    }

    override fun search(vector: FloatArray, limit: Int): List<VectorMatch> {
        validateVector(vector, "Query vector")
        if (limit <= 0) return emptyList()
        val rows = db.query("SELECT memory_id, dimensions, vector FROM vectors") { row ->
            StoredVector(
                id = row.string("memory_id") ?: throw IllegalStateException("Vector row is missing memory_id"),
                dimensions = row.int("dimensions") ?: 0,
                bytes = row.bytes("vector") ?: throw IllegalStateException("Vector row is missing vector"),
            )
        }
        if (rows.isEmpty()) return emptyList()
        val queryNorm = norm(vector)
        return rows.map { stored ->
            if (stored.dimensions != vector.size) {
                throw IllegalArgumentException(
                    "Query vector dimension " + vector.size + " does not match index dimension " + stored.dimensions,
                )
            }
            val candidate = decodeVector(stored.bytes, stored.dimensions)
            val candidateNorm = norm(candidate)
            val score = if (queryNorm == 0.0 || candidateNorm == 0.0) {
                0.0
            } else {
                dot(vector, candidate) / (queryNorm * candidateNorm)
            }
            VectorMatch(stored.id, score)
        }.sortedWith(compareByDescending<VectorMatch> { it.score }.thenBy { it.id })
            .take(limit)
    }

    private data class StoredVector(val id: String, val dimensions: Int, val bytes: ByteArray)

    private fun validateVector(vector: FloatArray, name: String) {
        require(vector.isNotEmpty()) { name + " must not be empty" }
        require(vector.all { it.isFinite() }) { name + " must contain only finite numbers" }
    }

    private fun encodeVector(vector: FloatArray): ByteArray {
        val buffer = ByteBuffer.allocate(vector.size * Float.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        for (value in vector) buffer.putFloat(value)
        return buffer.array()
    }

    private fun decodeVector(bytes: ByteArray, dimensions: Int): FloatArray {
        if (bytes.size != dimensions * Float.SIZE_BYTES) {
            throw IllegalStateException("Corrupted vector blob: expected " + (dimensions * Float.SIZE_BYTES) + " bytes, got " + bytes.size)
        }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(dimensions) { buffer.getFloat() }
    }

    private fun dot(a: FloatArray, b: FloatArray): Double {
        var sum = 0.0
        for (i in a.indices) sum += a[i].toDouble() * b[i].toDouble()
        return sum
    }

    private fun norm(vector: FloatArray): Double {
        var sum = 0.0
        for (value in vector) sum += value.toDouble() * value.toDouble()
        return sqrt(sum)
    }
}
