package dev.fqinglars.munin.memory

import dev.fqinglars.munin.port.EmbeddingProvider
import kotlin.math.sqrt

class HashingEmbeddingProvider(private val dimensions: Int = 64) : EmbeddingProvider {
    init {
        require(dimensions > 0) { "dimensions must be positive" }
    }

    override fun embed(text: String): FloatArray {
        val vector = FloatArray(dimensions)
        for (token in TextTokenizer.tokenize(text)) {
            val bucket = ((hash(token) and Long.MAX_VALUE) % dimensions).toInt()
            vector[bucket] += 1f
        }
        val norm = sqrt(vector.sumOf { it.toDouble() * it.toDouble() })
        if (norm > 0.0) {
            for (i in vector.indices) vector[i] = (vector[i] / norm).toFloat()
        }
        return vector
    }

    private fun hash(token: String): Long {
        var hash = 0xcbf29ce484222325uL.toLong()
        for (ch in token) {
            hash = hash xor ch.code.toLong()
            hash *= 0x100000001b3L
        }
        return hash
    }
}

internal object TextTokenizer {
    fun tokenize(text: String): List<String> {
        val tokens = ArrayList<String>()
        val current = StringBuilder()
        fun flush() {
            if (current.length >= 2) tokens.add(current.toString())
            current.setLength(0)
        }
        for (ch in text.lowercase()) {
            if (ch.isLetterOrDigit()) current.append(ch) else flush()
        }
        flush()
        return tokens
    }
}
