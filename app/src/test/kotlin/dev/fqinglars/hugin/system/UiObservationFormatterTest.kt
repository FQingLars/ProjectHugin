package dev.fqinglars.hugin.system

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class UiObservationFormatterTest {
    @Test
    fun `formats nodes with semantic flags and indentation`() {
        val observation = UiObservation(
            packageName = "com.android.settings",
            nodes = listOf(
                UiNodeInfo(id = "n1", depth = 0, className = "FrameLayout"),
                UiNodeInfo(
                    id = "n2",
                    depth = 1,
                    className = "TextView",
                    text = "Wi-Fi",
                    description = "Wi-Fi settings",
                    clickable = true,
                    bounds = "0,100-1080,200",
                ),
                UiNodeInfo(
                    id = "n3",
                    depth = 1,
                    className = "EditText",
                    hint = "Поиск",
                    editable = true,
                    focused = true,
                    enabled = false,
                ),
                UiNodeInfo(
                    id = "n4",
                    depth = 2,
                    className = "Switch",
                    checkable = true,
                    checked = true,
                    scrollable = true,
                ),
            ),
        )

        val text = UiObservationFormatter.format(observation)

        assertTrue(text.contains("com.android.settings"))
        assertTrue(text.contains("узлов: 4"))
        assertTrue(text.contains("n1 [FrameLayout]"))
        assertTrue(text.contains("n2 [TextView] text=\"Wi-Fi\" desc=\"Wi-Fi settings\" clickable bounds=0,100-1080,200"))
        assertTrue(text.contains("  n2"))
        assertTrue(text.contains("  n3 [EditText] hint=\"Поиск\" editable focused disabled"))
        assertTrue(text.contains("    n4 [Switch] scrollable checked"))
    }

    @Test
    fun `reports truncation and empty observation`() {
        val truncated = UiObservationFormatter.format(
            UiObservation(packageName = null, nodes = listOf(UiNodeInfo(id = "n1")), truncated = true),
        )
        assertTrue(truncated.contains("неизвестно"))
        assertTrue(truncated.contains("(обрезано)"))

        val empty = UiObservationFormatter.format(UiObservation(nodes = emptyList()))
        assertTrue(empty.contains("Элементов не найдено"))
        assertFalse(empty.contains("обрезано"))
    }
}
