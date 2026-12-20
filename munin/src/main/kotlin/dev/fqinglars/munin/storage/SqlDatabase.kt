package dev.fqinglars.munin.storage

interface SqlRow {
    fun string(column: String): String?
    fun long(column: String): Long?
    fun int(column: String): Int?
    fun double(column: String): Double?
    fun bytes(column: String): ByteArray?
}

interface SqlDatabase {
    fun exec(sql: String, args: List<Any?> = emptyList())

    fun update(sql: String, args: List<Any?> = emptyList()): Int

    fun <T> query(sql: String, args: List<Any?> = emptyList(), map: (SqlRow) -> T): List<T>

    fun <T> transaction(block: () -> T): T

    fun close()
}
