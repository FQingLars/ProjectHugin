package dev.fqinglars.hugin.storage

object SqlLiteralBinder {
    private const val HEX = "0123456789abcdef"

    fun bind(sql: String, args: List<Any?>): String {
        if (args.isEmpty()) return sql
        val output = StringBuilder(sql.length + args.size * 16)
        var argIndex = 0
        var i = 0
        var inSingleQuote = false
        while (i < sql.length) {
            val ch = sql[i]
            if (ch == '\'') {
                output.append(ch)
                if (inSingleQuote && i + 1 < sql.length && sql[i + 1] == '\'') {
                    output.append(sql[i + 1])
                    i += 2
                    continue
                }
                inSingleQuote = !inSingleQuote
                i++
                continue
            }
            if (ch == '?' && !inSingleQuote) {
                if (argIndex >= args.size) {
                    throw IllegalArgumentException("Not enough SQL arguments: expected more than " + args.size)
                }
                output.append(literal(args[argIndex]))
                argIndex++
                i++
                continue
            }
            output.append(ch)
            i++
        }
        if (argIndex != args.size) {
            throw IllegalArgumentException("Too many SQL arguments: used " + argIndex + " of " + args.size)
        }
        return output.toString()
    }

    fun literal(value: Any?): String = when (value) {
        null -> "NULL"
        is ByteArray -> {
            val builder = StringBuilder(value.size * 2 + 3)
            builder.append("X'")
            for (byte in value) {
                val intValue = byte.toInt() and 0xFF
                builder.append(HEX[intValue ushr 4]).append(HEX[intValue and 0x0F])
            }
            builder.append('\'')
            builder.toString()
        }
        is Int, is Long -> value.toString()
        is Double -> {
            require(value.isFinite()) { "SQL argument must be finite" }
            value.toString()
        }
        is Float -> {
            require(value.isFinite()) { "SQL argument must be finite" }
            value.toString()
        }
        is Boolean -> if (value) "1" else "0"
        is String -> "'" + value.replace("'", "''") + "'"
        else -> throw IllegalArgumentException("Unsupported SQL argument type: " + value::class)
    }
}
