package dev.fqinglars.hugin.agent

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class LatencyTrackerTest {
    @Test
    fun `records spans relative to start`() {
        var now = 1_000L
        val tracker = LatencyTracker { now }
        now = 1_120L
        tracker.mark("firstPartial")
        now = 1_350L
        tracker.mark("finalTranscript")
        now = 1_500L

        assertEquals(500L, tracker.elapsedSinceStartMs())
        assertEquals(
            listOf(
                LatencySpan("firstPartial", 120L),
                LatencySpan("finalTranscript", 350L),
            ),
            tracker.spans(),
        )
    }
}
