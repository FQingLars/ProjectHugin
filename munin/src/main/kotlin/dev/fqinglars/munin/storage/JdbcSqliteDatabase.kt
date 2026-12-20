package dev.fqinglars.munin.storage

import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet

class JdbcSqliteDatabase(databasePath: String) : SqlDatabase {
    private val connection: Connection = DriverManager.getConnection("jdbc:sqlite:" + databasePath)

    init {
        connection.createStatement().use { it.execute("PRAGMA foreign_keys = ON") }
    }

    override fun exec(sql: String, args: List<Any?>) {
        connection.prepareStatement(sql).use { statement ->
            bind(statement, args)
            statement.execute()
        }
    }

    override fun update(sql: String, args: List<Any?>): Int {
        connection.prepareStatement(sql).use { statement ->
            bind(statement, args)
            return statement.executeUpdate()
        }
    }

    override fun <T> query(sql: String, args: List<Any?>, map: (SqlRow) -> T): List<T> {
        connection.prepareStatement(sql).use { statement ->
            bind(statement, args)
            statement.executeQuery().use { resultSet ->
                val rows = ArrayList<T>()
                val row = JdbcRow(resultSet)
                while (resultSet.next()) rows.add(map(row))
                return rows
            }
        }
    }

    override fun <T> transaction(block: () -> T): T {
        val previousAutoCommit = connection.autoCommit
        connection.autoCommit = false
        try {
            val result = block()
            connection.commit()
            return result
        } catch (error: Throwable) {
            connection.rollback()
            throw error
        } finally {
            connection.autoCommit = previousAutoCommit
        }
    }

    override fun close() {
        connection.close()
    }

    private fun bind(statement: PreparedStatement, args: List<Any?>) {
        args.forEachIndexed { index, value ->
            val position = index + 1
            when (value) {
                null -> statement.setObject(position, null)
                is ByteArray -> statement.setBytes(position, value)
                is Int -> statement.setInt(position, value)
                is Long -> statement.setLong(position, value)
                is Double -> statement.setDouble(position, value)
                is Float -> statement.setFloat(position, value)
                is String -> statement.setString(position, value)
                is Boolean -> statement.setInt(position, if (value) 1 else 0)
                else -> statement.setObject(position, value)
            }
        }
    }

    private class JdbcRow(private val resultSet: ResultSet) : SqlRow {
        override fun string(column: String): String? = resultSet.getString(column)

        override fun long(column: String): Long? {
            val value = resultSet.getLong(column)
            return if (resultSet.wasNull()) null else value
        }

        override fun int(column: String): Int? {
            val value = resultSet.getInt(column)
            return if (resultSet.wasNull()) null else value
        }

        override fun double(column: String): Double? {
            val value = resultSet.getDouble(column)
            return if (resultSet.wasNull()) null else value
        }

        override fun bytes(column: String): ByteArray? = resultSet.getBytes(column)
    }
}
