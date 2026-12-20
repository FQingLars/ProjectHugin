package dev.fqinglars.hugin.agent

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SttEngineTest {
    @Test
    fun `stt engine consumes audio flow and emits partial and final events`() = runBlocking {
        val engine = FakeSttEngine(listOf("при", "привет"), "привет")

        val events = engine.transcribe(flowOf(byteArrayOf(1, 2), byteArrayOf(3, 4, 5))).toList()

        assertEquals(5L, engine.receivedBytes.get())
        assertEquals(
            listOf(SttEvent.Partial("при"), SttEvent.Partial("привет"), SttEvent.Final("привет")),
            events,
        )
    }
}
