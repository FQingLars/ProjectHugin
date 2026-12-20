package dev.fqinglars.hugin.session

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class VoiceSessionStateMachineTest {
    private val machine = VoiceSessionStateMachine()

    @Test
    fun `session starts listening with trigger and input`() {
        val initial = machine.state.value
        assertEquals(VoiceSessionPhase.IDLE, initial.phase)
        assertFalse(initial.running)

        val started = machine.start(VoiceTrigger.HEADSET_BUTTON, "A9pro-ANC")

        assertEquals(VoiceSessionPhase.LISTENING, started.phase)
        assertTrue(started.running)
        assertEquals(VoiceTrigger.HEADSET_BUTTON, started.trigger)
        assertEquals("A9pro-ANC", started.inputDeviceName)
        assertEquals(0, started.chunksCaptured)
        assertEquals(0, started.bytesCaptured)
        assertNull(started.error)
        assertThrows(IllegalArgumentException::class.java) { machine.start(VoiceTrigger.IN_APP_BUTTON, "Авто") }
    }

    @Test
    fun `progress accumulates only while running`() {
        assertEquals(0, machine.updateProgress(1, 100).chunksCaptured)

        machine.start(VoiceTrigger.IN_APP_BUTTON, "Авто")
        machine.updateProgress(1, 9600)
        val updated = machine.updateProgress(2, 19200)

        assertEquals(3, updated.chunksCaptured)
        assertEquals(28800, updated.bytesCaptured)
        assertEquals(VoiceSessionPhase.LISTENING, updated.phase)
        assertThrows(IllegalArgumentException::class.java) { machine.updateProgress(-1, 0) }
    }

    @Test
    fun `valid phase transitions follow the conversation flow`() {
        machine.start(VoiceTrigger.IN_APP_BUTTON, "Авто")

        assertEquals(VoiceSessionPhase.THINKING, machine.transitionTo(VoiceSessionPhase.THINKING).phase)
        assertEquals(VoiceSessionPhase.SPEAKING, machine.transitionTo(VoiceSessionPhase.SPEAKING).phase)
        assertEquals(VoiceSessionPhase.FOLLOW_UP, machine.transitionTo(VoiceSessionPhase.FOLLOW_UP).phase)
        assertEquals(VoiceSessionPhase.LISTENING, machine.transitionTo(VoiceSessionPhase.LISTENING).phase)
        assertEquals(VoiceSessionPhase.THINKING, machine.transitionTo(VoiceSessionPhase.THINKING).phase)
        assertEquals(VoiceSessionPhase.LISTENING, machine.transitionTo(VoiceSessionPhase.LISTENING).phase)
        assertEquals(VoiceSessionPhase.IDLE, machine.transitionTo(VoiceSessionPhase.IDLE).phase)
        assertFalse(machine.state.value.running)
    }

    @Test
    fun `invalid phase transitions are rejected`() {
        assertThrows(IllegalArgumentException::class.java) { machine.transitionTo(VoiceSessionPhase.THINKING) }

        machine.start(VoiceTrigger.IN_APP_BUTTON, "Авто")
        assertThrows(IllegalArgumentException::class.java) { machine.transitionTo(VoiceSessionPhase.SPEAKING) }
        assertThrows(IllegalArgumentException::class.java) { machine.transitionTo(VoiceSessionPhase.FOLLOW_UP) }

        machine.transitionTo(VoiceSessionPhase.THINKING)
        assertThrows(IllegalArgumentException::class.java) { machine.transitionTo(VoiceSessionPhase.FOLLOW_UP) }

        assertTrue(VoiceSessionTransitions.canTransition(VoiceSessionPhase.THINKING, VoiceSessionPhase.SPEAKING))
        assertTrue(VoiceSessionTransitions.canTransition(VoiceSessionPhase.SPEAKING, VoiceSessionPhase.FOLLOW_UP))
        assertTrue(VoiceSessionTransitions.canTransition(VoiceSessionPhase.FOLLOW_UP, VoiceSessionPhase.LISTENING))
        assertTrue(VoiceSessionTransitions.canTransition(VoiceSessionPhase.SPEAKING, VoiceSessionPhase.IDLE))
        assertFalse(VoiceSessionTransitions.canTransition(VoiceSessionPhase.IDLE, VoiceSessionPhase.SPEAKING))
    }

    @Test
    fun `finish saves recording and preserves it across errors and aborts`() {
        machine.start(VoiceTrigger.IN_APP_BUTTON, "Авто")
        machine.updateProgress(4, 38400)
        val saved = SavedRecording("hugin-test.wav", "/tmp/hugin-test.wav", 38400, 1200)

        val finished = machine.finish(saved = saved, error = null)
        assertEquals(VoiceSessionPhase.IDLE, finished.phase)
        assertFalse(finished.running)
        assertNull(finished.trigger)
        assertNull(finished.inputDeviceName)
        assertEquals(0, finished.chunksCaptured)
        assertEquals(0, finished.bytesCaptured)
        assertEquals(saved, finished.lastRecording)
        assertNull(finished.error)

        machine.start(VoiceTrigger.QUICK_SETTINGS_TILE, "A9pro-ANC")
        val failed = machine.finish(saved = null, error = "Ошибка записи")
        assertEquals(VoiceSessionPhase.IDLE, failed.phase)
        assertEquals("Ошибка записи", failed.error)
        assertEquals(saved, failed.lastRecording)

        machine.start(VoiceTrigger.HEADSET_BUTTON, "Авто")
        val aborted = machine.abort()
        assertEquals(VoiceSessionPhase.IDLE, aborted.phase)
        assertNull(aborted.error)
        assertEquals(saved, aborted.lastRecording)
        assertFalse(aborted.running)
    }

    @Test
    fun `transcript and assistant text update during a session and clear on finish`() {
        assertNull(machine.updatePartialTranscript("привет").partialTranscript)

        machine.start(VoiceTrigger.IN_APP_BUTTON, "Авто")
        assertEquals("прив", machine.updatePartialTranscript("прив").partialTranscript)
        assertNull(machine.updatePartialTranscript("  ").partialTranscript)

        val withFinal = machine.updateTranscript("привет мир")
        assertEquals("привет мир", withFinal.transcript)
        assertNull(withFinal.partialTranscript)

        machine.transitionTo(VoiceSessionPhase.THINKING)
        assertEquals("Ответ", machine.updateAssistantText("Ответ").assistantText)
        assertNull(machine.updateAssistantText("").assistantText)

        val finished = machine.finish()
        assertEquals(VoiceSessionPhase.IDLE, finished.phase)
        assertEquals("привет мир", finished.transcript)
        assertNull(finished.partialTranscript)
        assertNull(finished.assistantText)

        val next = machine.start(VoiceTrigger.IN_APP_BUTTON, "Авто")
        assertNull(next.transcript)
        assertNull(next.assistantText)
    }

    @Test
    fun `phase labels are human readable`() {
        assertEquals("Ожидание", VoiceSessionPhase.IDLE.label)
        assertEquals("Слушаю", VoiceSessionPhase.LISTENING.label)
        assertEquals("Думаю", VoiceSessionPhase.THINKING.label)
        assertEquals("Говорю", VoiceSessionPhase.SPEAKING.label)
        assertEquals("Жду продолжения", VoiceSessionPhase.FOLLOW_UP.label)
    }
}
