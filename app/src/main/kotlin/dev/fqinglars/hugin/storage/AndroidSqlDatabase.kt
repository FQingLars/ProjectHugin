package dev.fqinglars.hugin.storage

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteStatement
import dev.fqinglars.munin.storage.SqlDatabase
import dev.fqinglars.munin.storage.SqlRow
import java.io.File

class AndroidSqlDatabase private constructor(private val database: SQLiteDatabase) : SqlDatabase {
    override fun exec(sql: String, args: List<Any?>) {
        if (args.isEmpty()) {
            database.execSQL(sql)
        } else {
            database.execSQL(sql, toBindArgs(args))
        }
    }

    override fun update(sql: String, args: List<Any?>): Int {
        val statement = database.compileStatement(sql)
        try {
            bind(statement, args)
            return statement.executeUpdateDelete()
        } finally {
            statement.close()
        }
    }

    override fun <T> query(sql: String, args: List<Any?>, map: (SqlRow) -> T): List<T> {
        val selectionArgs = if (args.isEmpty()) null else args.map { value -> value?.toString() }.toTypedArray()
        val result = ArrayList<T>()
        database.rawQuery(sql, selectionArgs).use { cursor ->
            val row = CursorRow(cursor)
            while (cursor.moveToNext()) result.add(map(row))
        }
        return result
    }

    override fun <T> transaction(block: () -> T): T {
        database.beginTransaction()
        try {
            val result = block()
            database.setTransactionSuccessful()
            return result
        } finally {
            database.endTransaction()
        }
    }

    override fun close() {
        database.close()
    }

    private fun toBindArgs(args: List<Any?>): Array<Any?> = args.map { value ->
        when (value) {
            is Int -> value.toLong()
            is Float -> value.toDouble()
            is Boolean -> if (value) 1L else 0L
            else -> value
        }
    }.toTypedArray()

    private fun bind(statement: SQLiteStatement, args: List<Any?>) {
        args.forEachIndexed { index, value ->
            val position = index + 1
            when (value) {
                null -> statement.bindNull(position)
                is String -> statement.bindString(position, value)
                is Long -> statement.bindLong(position, value)
                is Int -> statement.bindLong(position, value.toLong())
                is Double -> statement.bindDouble(position, value)
                is Float -> statement.bindDouble(position, value.toDouble())
                is Boolean -> statement.bindLong(position, if (value) 1L else 0L)
                is ByteArray -> statement.bindBlob(position, value)
                else -> statement.bindString(position, value.toString())
            }
        }
    }

    private class CursorRow(private val cursor: Cursor) : SqlRow {
        private fun index(column: String): Int = cursor.getColumnIndexOrThrow(column)

        override fun string(column: String): String? {
            val i = index(column)
            return if (cursor.isNull(i)) null else cursor.getString(i)
        }

        override fun long(column: String): Long? {
            val i = index(column)
            return if (cursor.isNull(i)) null else cursor.getLong(i)
        }

        override fun int(column: String): Int? {
            val i = index(column)
            return if (cursor.isNull(i)) null else cursor.getInt(i)
        }

        override fun double(column: String): Double? {
            val i = index(column)
            return if (cursor.isNull(i)) null else cursor.getDouble(i)
        }

        override fun bytes(column: String): ByteArray? {
            val i = index(column)
            return if (cursor.isNull(i)) null else cursor.getBlob(i)
        }
    }

    companion object {
        fun open(context: Context, name: String = "munin.db"): AndroidSqlDatabase {
            val file = File(context.filesDir, name)
            val database = SQLiteDatabase.openOrCreateDatabase(file, null)
            return AndroidSqlDatabase(database)
        }
    }
}
