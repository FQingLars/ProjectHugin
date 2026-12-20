package dev.fqinglars.hugin.mcp

import kotlinx.serialization.json.JsonObject
import java.io.Closeable

interface McpTransport : Closeable {
    /** Sends a JSON-RPC request object (with an id) and returns the matching JSON-RPC response object. */
    suspend fun exchange(payload: JsonObject): JsonObject

    /** Sends a JSON-RPC notification (without an id). */
    suspend fun notify(payload: JsonObject)

    override fun close()
}

class McpException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
