package dev.fqinglars.hugin.agent

data class LatencySpan(
    val name: String,
    val elapsedMs: Long,
)

class LatencyTracker(
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val startMs = nowMs()
    private val marks = LinkedHashMap<String, Long>()

    fun mark(name: String) {
        require(name.isNotBlank()) { "Mark name must not be blank" }
        marks[name] = nowMs()
    }

    fun elapsedSinceStartMs(): Long = (nowMs() - startMs).coerceAtLeast(0)

    fun spans(): List<LatencySpan> = marks.map { (name, at) ->
        LatencySpan(name, (at - startMs).coerceAtLeast(0))
    }
}
