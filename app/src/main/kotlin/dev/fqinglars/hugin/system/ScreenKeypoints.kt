package dev.fqinglars.hugin.system

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class KeypointSource(val label: String) {
    ACCESSIBILITY("ui"),
    VISUAL("vision"),
}

data class ScreenKeypoint(
    val id: String,
    val x: Int,
    val y: Int,
    val normalizedX: Float,
    val normalizedY: Float,
    val source: KeypointSource,
    val description: String,
    val nodeId: String? = null,
    val score: Float? = null,
)

data class VisualKeypoint(
    val normalizedX: Float,
    val normalizedY: Float,
    val score: Float,
    val color: String,
    val zone: VisualZone,
)

enum class VisualZone {
    TOP,
    MIDDLE,
    BOTTOM,
}

data class ScreenKeypointsResult(
    val packageName: String?,
    val width: Int,
    val height: Int,
    val screenshotAvailable: Boolean,
    val points: List<ScreenKeypoint>,
    val note: String? = null,
)

object VisualKeypointExtractor {
    private const val GRID_MAX_DIM = 96
    private const val MIN_SCORE = 0.16f
    private const val MIN_DISTANCE_RATIO = 0.07f

    fun extract(
        pixels: IntArray,
        width: Int,
        height: Int,
        maxPoints: Int,
    ): List<VisualKeypoint> {
        if (width <= 0 || height <= 0 || pixels.size < width * height || maxPoints <= 0) return emptyList()
        val scale = ceil(max(width, height).toDouble() / GRID_MAX_DIM).toInt().coerceAtLeast(1)
        val gridWidth = max(1, width / scale)
        val gridHeight = max(1, height / scale)
        val count = gridWidth * gridHeight
        val luminance = FloatArray(count)
        val saturation = FloatArray(count)
        val colors = IntArray(count)

        for (gy in 0 until gridHeight) {
            val py = ((gy + 0.5f) * height / gridHeight).toInt().coerceIn(0, height - 1)
            for (gx in 0 until gridWidth) {
                val px = ((gx + 0.5f) * width / gridWidth).toInt().coerceIn(0, width - 1)
                val pixel = pixels[py * width + px]
                val index = gy * gridWidth + gx
                colors[index] = pixel
                val r = ((pixel shr 16) and 0xFF) / 255f
                val g = ((pixel shr 8) and 0xFF) / 255f
                val b = (pixel and 0xFF) / 255f
                luminance[index] = 0.299f * r + 0.587f * g + 0.114f * b
                val maxChannel = maxOf(r, g, b)
                val minChannel = minOf(r, g, b)
                saturation[index] = if (maxChannel <= 0.001f) 0f else (maxChannel - minChannel) / maxChannel
            }
        }

        data class Candidate(val gx: Int, val gy: Int, val score: Float)

        val candidates = ArrayList<Candidate>()
        for (gy in 0 until gridHeight) {
            for (gx in 0 until gridWidth) {
                val index = gy * gridWidth + gx
                val gradX = if (gx > 0 && gx < gridWidth - 1) luminance[index + 1] - luminance[index - 1] else 0f
                val gradY = if (gy > 0 && gy < gridHeight - 1) luminance[index + gridWidth] - luminance[index - gridWidth] else 0f
                val energy = abs(gradX) + abs(gradY)
                val score = energy * 1.6f + saturation[index] * 0.35f
                if (score >= MIN_SCORE) {
                    candidates += Candidate(gx, gy, score)
                }
            }
        }

        val minDistance = max(24f, min(width, height) * MIN_DISTANCE_RATIO)
        val sortedCandidates = candidates.sortedByDescending { it.score }
        val selected = ArrayList<Pair<Candidate, Pair<Float, Float>>>()
        val accepted = BooleanArray(sortedCandidates.size)
        val bandCounts = IntArray(3)
        val bandQuota = ((maxPoints + 2) / 3).coerceAtLeast(1)

        fun trySelect(index: Int): Boolean {
            if (selected.size >= maxPoints) return false
            val candidate = sortedCandidates[index]
            val normalizedX = (candidate.gx + 0.5f) / gridWidth
            val normalizedY = (candidate.gy + 0.5f) / gridHeight
            val px = normalizedX * width
            val py = normalizedY * height
            if (selected.any { (_, position) -> hypot(px - position.first, py - position.second) < minDistance }) {
                return false
            }
            selected += candidate to (normalizedX to normalizedY)
            accepted[index] = true
            val band = when {
                normalizedY < 0.33f -> 0
                normalizedY < 0.66f -> 1
                else -> 2
            }
            bandCounts[band]++
            return true
        }

        for (index in sortedCandidates.indices) {
            if (selected.size >= maxPoints) break
            val candidate = sortedCandidates[index]
            val normalizedY = (candidate.gy + 0.5f) / gridHeight
            val band = when {
                normalizedY < 0.33f -> 0
                normalizedY < 0.66f -> 1
                else -> 2
            }
            if (bandCounts[band] >= bandQuota) continue
            trySelect(index)
        }
        for (index in sortedCandidates.indices) {
            if (selected.size >= maxPoints) break
            if (!accepted[index]) trySelect(index)
        }

        return selected.map { (candidate, position) ->
            val normalizedX = position.first
            val normalizedY = position.second
            VisualKeypoint(
                normalizedX = normalizedX,
                normalizedY = normalizedY,
                score = candidate.score,
                color = colorName(colors[candidate.gy * gridWidth + candidate.gx]),
                zone = when {
                    normalizedY < 0.22f -> VisualZone.TOP
                    normalizedY > 0.75f -> VisualZone.BOTTOM
                    else -> VisualZone.MIDDLE
                },
            )
        }
    }

    private fun colorName(pixel: Int): String {
        val r = ((pixel shr 16) and 0xFF) / 255f
        val g = ((pixel shr 8) and 0xFF) / 255f
        val b = (pixel and 0xFF) / 255f
        val maxChannel = maxOf(r, g, b)
        val minChannel = minOf(r, g, b)
        if (maxChannel < 0.15f) return "тёмный"
        if (minChannel > 0.82f) return "светлый"
        val sat = if (maxChannel <= 0.001f) 0f else (maxChannel - minChannel) / maxChannel
        if (sat < 0.16f) return "серый"
        return when {
            r >= g && r >= b -> {
                if (g > 0.62f && b < 0.38f) "жёлтый" else if (g > 0.42f && b < 0.28f) "оранжевый" else "красный"
            }
            g >= r && g >= b -> "зелёный"
            else -> if (r > 0.48f && g < 0.45f) "фиолетовый" else "синий"
        }
    }
}

object ScreenKeypointBuilder {
    const val MAX_POINTS = 80

    fun build(
        observation: UiObservation?,
        width: Int,
        height: Int,
        visualPoints: List<VisualKeypoint>,
        screenshotAvailable: Boolean,
        maxPoints: Int,
        note: String? = null,
    ): ScreenKeypointsResult {
        val screenWidth = width.coerceAtLeast(1)
        val screenHeight = height.coerceAtLeast(1)
        val limit = maxPoints.coerceIn(1, MAX_POINTS)
        val minDistance = max(24f, min(screenWidth, screenHeight) * 0.06f)
        val points = ArrayList<ScreenKeypoint>()

        val nodeCandidates = observation?.nodes.orEmpty()
            .filter { it.hasSemanticContent }
            .mapNotNull { node -> nodePoint(node, screenWidth, screenHeight) }
            .sortedWith(
                compareByDescending<NodeCandidate> { it.hasLabel }
                    .thenByDescending { it.node.editable || it.node.clickable }
                    .thenBy { it.node.depth },
            )

        val usedNodes = BooleanArray(nodeCandidates.size)
        val accessibleQuota = ((limit * 2 + 2) / 3).coerceAtLeast(1)

        fun addNode(index: Int): Boolean {
            if (points.size >= limit) return false
            val candidate = nodeCandidates[index]
            val duplicate = points.any {
                hypot((it.x - candidate.x).toDouble(), (it.y - candidate.y).toDouble()) < minDistance * 0.55
            }
            if (duplicate) return false
            usedNodes[index] = true
            points += ScreenKeypoint(
                id = "",
                x = candidate.x,
                y = candidate.y,
                normalizedX = candidate.x / screenWidth.toFloat(),
                normalizedY = candidate.y / screenHeight.toFloat(),
                source = KeypointSource.ACCESSIBILITY,
                description = describeNode(candidate.node),
                nodeId = candidate.node.id,
            )
            return true
        }

        var accessibleAdded = 0
        for (index in nodeCandidates.indices) {
            if (accessibleAdded >= accessibleQuota || points.size >= limit) break
            if (addNode(index)) accessibleAdded++
        }

        for (visual in visualPoints.sortedByDescending { it.score }) {
            if (points.size >= limit) break
            val x = (visual.normalizedX * screenWidth).roundToInt().coerceIn(0, screenWidth - 1)
            val y = (visual.normalizedY * screenHeight).roundToInt().coerceIn(0, screenHeight - 1)
            val duplicate = points.any { hypot((it.x - x).toDouble(), (it.y - y).toDouble()) < minDistance }
            if (duplicate) continue
            points += ScreenKeypoint(
                id = "",
                x = x,
                y = y,
                normalizedX = visual.normalizedX,
                normalizedY = visual.normalizedY,
                source = KeypointSource.VISUAL,
                description = describeVisual(visual),
                score = visual.score,
            )
        }

        for (index in nodeCandidates.indices) {
            if (points.size >= limit) break
            if (!usedNodes[index]) addNode(index)
        }

        val numbered = points.mapIndexed { index, point ->
            point.copy(id = "p" + (index + 1))
        }
        return ScreenKeypointsResult(
            packageName = observation?.packageName,
            width = screenWidth,
            height = screenHeight,
            screenshotAvailable = screenshotAvailable,
            points = numbered,
            note = note,
        )
    }

    private data class NodeCandidate(
        val node: UiNodeInfo,
        val x: Int,
        val y: Int,
        val hasLabel: Boolean,
    )

    private fun nodePoint(node: UiNodeInfo, width: Int, height: Int): NodeCandidate? {
        val bounds = parseBounds(node.bounds) ?: return null
        val rectWidth = bounds.right - bounds.left
        val rectHeight = bounds.bottom - bounds.top
        if (rectWidth <= 0 || rectHeight <= 0) return null
        val x = ((bounds.left + bounds.right) / 2).coerceIn(0, width - 1)
        val y = ((bounds.top + bounds.bottom) / 2).coerceIn(0, height - 1)
        val hasLabel = !node.text.isNullOrBlank() || !node.description.isNullOrBlank() || !node.hint.isNullOrBlank()
        if (!hasLabel && !node.editable && !node.clickable && !node.longClickable && !node.scrollable && !node.checkable) {
            return null
        }
        return NodeCandidate(node = node, x = x, y = y, hasLabel = hasLabel)
    }

    private data class SimpleBounds(val left: Int, val top: Int, val right: Int, val bottom: Int)

    private fun parseBounds(raw: String?): SimpleBounds? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        val match = BOUNDS_REGEX.matchEntire(value) ?: return null
        return SimpleBounds(
            left = match.groupValues[1].toIntOrNull() ?: return null,
            top = match.groupValues[2].toIntOrNull() ?: return null,
            right = match.groupValues[3].toIntOrNull() ?: return null,
            bottom = match.groupValues[4].toIntOrNull() ?: return null,
        )
    }

    private fun describeNode(node: UiNodeInfo): String {
        val rawLabel = listOfNotNull(node.text, node.description, node.hint)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(" / ")
        val label = if (rawLabel.length > 70) rawLabel.take(67) + "…" else rawLabel
        val kind = when {
            node.editable -> "поле ввода"
            node.checkable -> if (node.checked) "включённый переключатель" else "выключенный переключатель"
            node.clickable -> "кнопка/кликабельный элемент"
            node.scrollable -> "прокручиваемая область"
            node.className?.contains("Image", ignoreCase = true) == true -> "изображение/иконка"
            else -> "элемент интерфейса" + (node.className?.takeIf { it.isNotBlank() }?.let { " (" + it + ")" } ?: "")
        }
        val state = buildList {
            if (node.focused) add("в фокусе")
            if (node.selected) add("выбран")
            if (!node.enabled) add("недоступен")
            if (node.longClickable && !node.clickable) add("долгое нажатие")
        }.joinToString(", ")
        val base = if (label.isNotEmpty()) kind + " «" + label + "»" else kind + " без подписи"
        return "условно: " + base + if (state.isNotEmpty()) " (" + state + ")" else ""
    }

    private fun describeVisual(point: VisualKeypoint): String {
        val zoneText = when (point.zone) {
            VisualZone.TOP -> "вверху экрана"
            VisualZone.MIDDLE -> "в центральной части экрана"
            VisualZone.BOTTOM -> "внизу экрана"
        }
        val kind = when {
            point.zone == VisualZone.BOTTOM && point.score > 0.5f -> "возможный элемент управления"
            point.score > 0.8f -> "контрастная деталь, возможно иконка или объект"
            else -> "визуально выделенная область, возможно объект"
        }
        return "условно: " + kind + " " + zoneText + " (" + point.color + ")"
    }

    private val BOUNDS_REGEX = Regex("^(-?\\d+),(-?\\d+)-(-?\\d+),(-?\\d+)$")
}

object ScreenKeypointFormatter {
    fun format(result: ScreenKeypointsResult): String = buildString {
        append("Ключевые точки экрана: ")
        append(result.packageName?.takeIf { it.isNotBlank() } ?: "неизвестно")
        append(" · ").append(result.width).append('x').append(result.height)
        append(" · точек: ").append(result.points.size)
        append(" · визуальный кадр: ").append(if (result.screenshotAvailable) "да" else "нет")
        result.note?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
        result.points.forEach { point ->
            append('\n')
            append(point.id)
            append(" · x=").append(point.x).append(" y=").append(point.y)
            append(" (").append(formatCoordinate(point.normalizedX)).append(", ")
                .append(formatCoordinate(point.normalizedY)).append(')')
            append(" · [").append(point.source.label)
            point.nodeId?.let { append(" node=").append(it) }
            append("] · ").append(point.description)
        }
        if (result.points.isEmpty()) {
            append("\nТочки не найдены.")
        }
    }

    private fun formatCoordinate(value: Float): String = String.format(Locale.US, "%.2f", value)
}
