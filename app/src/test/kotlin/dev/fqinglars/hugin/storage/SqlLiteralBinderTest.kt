package dev.fqinglars.hugin.storage

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class SqlLiteralBinderTest {
    @Test
    fun `leaves sql without arguments untouched`() {
        assertEquals("SELECT 1", SqlLiteralBinder.bind("SELECT 1", emptyList()))
    }

    @Test
    fun `binds strings numbers booleans null and blobs`() {
        val sql = "SELECT * FROM t WHERE s = ? AND i = ? AND l = ? AND d = ? AND b = ? AND n = ? AND blob = ? AND s2 = ?"
        val bound = SqlLiteralBinder.bind(
            sql,
            listOf("O'Reilly", 7, 1234567890123L, 1.5, true, null, byteArrayOf(0x01, 0x02, 0xFF.toByte()), "x"),
        )
        assertEquals(
            "SELECT * FROM t WHERE s = 'O''Reilly' AND i = 7 AND l = 1234567890123 AND d = 1.5 AND b = 1 AND n = NULL AND blob = X'0102ff' AND s2 = 'x'",
            bound,
        )
    }

    @Test
    fun `does not replace question marks inside string literals`() {
        assertEquals("SELECT 'what?' WHERE x = 'a''b' AND y = 5", SqlLiteralBinder.bind("SELECT 'what?' WHERE x = ? AND y = ?", listOf("a'b", 5)))
    }

    @Test
    fun `rejects argument count mismatch and unsupported values`() {
        assertThrows(IllegalArgumentException::class.java) { SqlLiteralBinder.bind("SELECT ?, ?", listOf(1)) }
        assertThrows(IllegalArgumentException::class.java) { SqlLiteralBinder.bind("SELECT ?", listOf(1, 2)) }
        assertThrows(IllegalArgumentException::class.java) { SqlLiteralBinder.bind("SELECT ?", listOf(Double.NaN)) }
        assertThrows(IllegalArgumentException::class.java) { SqlLiteralBinder.literal(Any()) }
    }
}
