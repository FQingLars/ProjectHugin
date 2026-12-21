package dev.fqinglars.hugin.system

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ScreenKeypointsTest {
    @Test
    fun `extracts visual keypoints from synthetic frame`() {
        val width = 180
        val height = 320
        val pixels = IntArray(width * height) { 0xFF101010.toInt() }
        for (y in 220 until 300) {
            for (x in 20 until 160) {
                pixels[y * width + x] = 0xFFE02020.toInt()
            }
        }
        for (y in 80 until 110) {
            for (x in 60 until 120) {
                pixels[y * width + x] = 0xFFF0F0F0.toInt()
            }
        }

        val points = VisualKeypointExtractor.extract(pixels, width, height, maxPoints = 24)

        assertTrue(points.isNotEmpty())
        assertTrue(points.all { it.normalizedX in 0f..1f && it.normalizedY in 0f..1f })
        assertTrue(points.all { it.score > 0f && it.color.isNotBlank() })
        assertTrue(points.any { it.zone == VisualZone.BOTTOM })
        assertTrue(points.any { it.zone == VisualZone.MIDDLE })
        assertTrue(points.size <= 24)
    }

    @Test
    fun `builds conditional descriptions for semantic and visual points`() {
        val observation = UiObservation(
            packageName = "com.example.app",
            nodes = listOf(
                UiNodeInfo(
                    id = "n1",
                    depth = 1,
                    text = "Отправить",
                    clickable = true,
                    bounds = "100,200-300,280",
                ),
                UiNodeInfo(
                    id = "n2",
                    depth = 2,
                    className = "ImageView",
                    clickable = true,
                    bounds = "400,600-500,700",
                ),
                UiNodeInfo(
                    id = "n3",
                    depth = 1,
                    className = "FrameLayout",
                    bounds = "0,0-600,1000",
                ),
            ),
        )
        val visual = listOf(
            VisualKeypoint(0.33f, 0.24f, 1.0f, "красный", VisualZone.MIDDLE),
            VisualKeypoint(0.80f, 0.80f, 0.7f, "синий", VisualZone.BOTTOM),
            VisualKeypoint(0.50f, 0.50f, 0.9f, "серый", VisualZone.MIDDLE),
        )

        val result = ScreenKeypointBuilder.build(
            observation = observation,
            width = 600,
            height = 1000,
            visualPoints = visual,
            screenshotAvailable = true,
            maxPoints = 10,
        )

        assertTrue(result.screenshotAvailable)
        val textPoints = result.points.filter { it.source == KeypointSource.ACCESSIBILITY }
        assertEquals(listOf("n1", "n2"), textPoints.map { it.nodeId })
        assertTrue(textPoints[0].description.contains("условно: кнопка/кликабельный элемент «Отправить»"))
        assertTrue(textPoints[0].description.startsWith("условно:"))
        assertTrue(textPoints[1].description.contains("без подписи"))
        assertEquals(200, textPoints[0].x)
        assertEquals(240, textPoints[0].y)

        val visualPoints = result.points.filter { it.source == KeypointSource.VISUAL }
        assertEquals(2, visualPoints.size)
        assertTrue(visualPoints.any { it.description.contains("синий") && it.y == 800 })
        assertTrue(visualPoints.all { it.description.startsWith("условно:") })
        assertTrue(result.points.map { it.id }.distinct().size == result.points.size)
        assertTrue(result.points.all { it.id.matches(Regex("p\\d+")) })
    }

    @Test
    fun `formats points and handles empty result`() {
        val observation = UiObservation(
            packageName = "com.example.app",
            nodes = listOf(
                UiNodeInfo(
                    id = "n7",
                    text = "Поиск",
                    description = "Найти",
                    editable = true,
                    bounds = "50,100-550,180",
                ),
            ),
        )
        val result = ScreenKeypointBuilder.build(
            observation = observation,
            width = 600,
            height = 1000,
            visualPoints = emptyList(),
            screenshotAvailable = false,
            maxPoints = 10,
            note = "визуальный снимок недоступен",
        )
        val formatted = ScreenKeypointFormatter.format(result)

        assertTrue(formatted.contains("Ключевые точки экрана: com.example.app"))
        assertTrue(formatted.contains("600x1000"))
        assertTrue(formatted.contains("визуальный кадр: нет"))
        assertTrue(formatted.contains("визуальный снимок недоступен"))
        assertTrue(formatted.contains("p1 · x=300 y=140"))
        assertTrue(formatted.contains("[ui node=n7]"))
        assertTrue(formatted.contains("условно: поле ввода «Поиск / Найти»"))

        val empty = ScreenKeypointBuilder.build(null, 100, 100, emptyList(), false, 10)
        val emptyText = ScreenKeypointFormatter.format(empty)
        assertTrue(emptyText.contains("Точки не найдены."))
        assertFalse(emptyText.contains("p1"))
    }
}
