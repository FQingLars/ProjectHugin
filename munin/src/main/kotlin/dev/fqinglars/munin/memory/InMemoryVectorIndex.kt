package dev.fqinglars.munin.memory

import dev.fqinglars.munin.port.VectorIndex
import dev.fqinglars.munin.port.VectorMatch
import kotlin.math.sqrt

class InMemoryVectorIndex : VectorIndex {
    private val vectors = LinkedHashMap<String, FloatArray>()

    @Synchronized
    override fun upsert(id: String, vector: FloatArray) {
        validateVector(vector, "Vector")
        val expected = vectors.values.firstOrNull()?.size
        if (expected != null && expected != vector.size) {
            throw IllegalArgumentException("Vector dimension " + vector.size + " does not match index dimension " + expected)
        }
        vectors[id] = vector.copyOf()
    }

    @Synchronized
    override fun remove(id: String) {
        vectors.remove(id)
    }

    @Synchronized
    override fun search(vector: FloatArray, limit: Int): List<VectorMatch> {
        validateVector(vector, "Query vector")
        if (limit <= 0 || vectors.isEmpty()) return emptyList()
        val expected = vectors.values.first().size
        if (expected != vector.size) {
            throw IllegalArgumentException("Query vector dimension " + vector.size + " does not match index dimension " + expected)
        }
        val queryNorm = norm(vector)
        return vectors.entries
            .map { (id, stored) ->
                val storedNorm = norm(stored)
                val score = if (queryNorm == 0.0 || storedNorm == 0.0) 0.0 else dot(vector, stored) / (queryNorm * storedNorm)
                VectorMatch(id, score)
            }
            .sortedWith(compareByDescending<VectorMatch> { it.score }.thenBy { it.id })
            .take(limit)
    }

    private fun validateVector(vector: FloatArray, name: String) {
        require(vector.isNotEmpty()) { name + " must not be empty" }
        require(vector.all { it.isFinite() }) { name + " must contain only finite numbers" }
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
