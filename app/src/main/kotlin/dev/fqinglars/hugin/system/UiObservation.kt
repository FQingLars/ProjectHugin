package dev.fqinglars.hugin.system

data class UiNodeInfo(
    val id: String,
    val depth: Int = 0,
    val className: String? = null,
    val text: String? = null,
    val description: String? = null,
    val hint: String? = null,
    val bounds: String? = null,
    val clickable: Boolean = false,
    val longClickable: Boolean = false,
    val editable: Boolean = false,
    val scrollable: Boolean = false,
    val checkable: Boolean = false,
    val checked: Boolean = false,
    val enabled: Boolean = true,
    val focused: Boolean = false,
    val selected: Boolean = false,
) {
    val hasSemanticContent: Boolean
        get() = !text.isNullOrBlank() ||
            !description.isNullOrBlank() ||
            !hint.isNullOrBlank() ||
            clickable ||
            longClickable ||
            editable ||
            scrollable ||
            checkable ||
            focused ||
            selected
}

data class UiObservation(
    val packageName: String? = null,
    val nodes: List<UiNodeInfo> = emptyList(),
    val truncated: Boolean = false,
)

object UiObservationFormatter {
    fun format(observation: UiObservation): String = buildString {
        append("Активное окно: ")
        append(observation.packageName?.takeIf { it.isNotBlank() } ?: "неизвестно")
        append(" · узлов: ").append(observation.nodes.size)
        if (observation.truncated) append(" (обрезано)")
        observation.nodes.forEach { node ->
            append('\n')
            repeat(node.depth.coerceAtMost(20)) { append("  ") }
            append(node.id)
            node.className?.takeIf { it.isNotBlank() }?.let { append(" [").append(it).append(']') }
            node.text?.takeIf { it.isNotBlank() }?.let { append(" text=\"").append(escape(it)).append('"') }
            node.description?.takeIf { it.isNotBlank() }?.let { append(" desc=\"").append(escape(it)).append('"') }
            node.hint?.takeIf { it.isNotBlank() }?.let { append(" hint=\"").append(escape(it)).append('"') }
            appendFlags(node)
            node.bounds?.takeIf { it.isNotBlank() }?.let { append(" bounds=").append(it) }
        }
        if (observation.nodes.isEmpty()) {
            append("\nЭлементов не найдено.")
        }
    }

    private fun StringBuilder.appendFlags(node: UiNodeInfo) {
        if (node.clickable) append(" clickable")
        if (node.longClickable) append(" long")
        if (node.editable) append(" editable")
        if (node.scrollable) append(" scrollable")
        if (node.checkable) append(if (node.checked) " checked" else " unchecked")
        if (node.focused) append(" focused")
        if (node.selected) append(" selected")
        if (!node.enabled) append(" disabled")
    }

    private fun escape(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ")
}
