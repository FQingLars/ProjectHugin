package dev.fqinglars.munin.memory

import dev.fqinglars.munin.FakeClock
import dev.fqinglars.munin.assistantTurn
import dev.fqinglars.munin.memoryOf
import dev.fqinglars.munin.model.ContextConfig
import dev.fqinglars.munin.model.ContextRequest
import dev.fqinglars.munin.model.MemoryQuery
import dev.fqinglars.munin.model.ScoredMemory
import dev.fqinglars.munin.port.MemoryRetriever
import dev.fqinglars.munin.userTurn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

class ContextAssemblerTest {
    private class RecordingRetriever(private val results: List<ScoredMemory>) : MemoryRetriever {
        var lastQuery: MemoryQuery? = null
        override fun retrieve(query: MemoryQuery): List<ScoredMemory> {
            lastQuery = query
            return results
        }
    }

    private val clock = FakeClock()
    private val personaStore = InMemoryPersonaStore(clock)
    private val workingContext = InMemoryWorkingContextStore(clock, ttl = Duration.ofMinutes(15), maxTurns = 20)

    private fun assembler(
        memories: List<ScoredMemory> = emptyList(),
        config: ContextConfig = ContextConfig(maxChars = 4000, maxMemories = 3, maxRecentTurns = 4),
    ): Pair<ContextAssembler, RecordingRetriever> {
        val retriever = RecordingRetriever(memories)
        return ContextAssembler(personaStore, workingContext, retriever, config) to retriever
    }

    @Test
    fun `empty context renders empty text`() {
        val (asm, retriever) = assembler()

        val block = asm.assemble(ContextRequest("s1", "привет"))

        assertEquals("", block.text)
        assertTrue(block.isEmpty)
        assertFalse(block.truncated)
        assertTrue(block.memories.isEmpty())
        assertTrue(block.recentTurns.isEmpty())
        assertTrue(block.persona.isEmpty)
        assertEquals("привет", retriever.lastQuery?.text)
        assertEquals(3, retriever.lastQuery?.limit)
    }

    @Test
    fun `renders persona memories and recent turns`() {
        personaStore.update {
            it.copy(
                facts = mapOf("language" to "ru"),
                lists = mapOf("arxiv.categories" to listOf("cs.LG")),
                rules = listOf("be brief"),
            )
        }
        workingContext.append("s1", userTurn("Что нового?", clock.now()))
        workingContext.append("s1", assistantTurn("Вышла статья.", clock.now()))
        val (asm, _) = assembler(
            memories = listOf(ScoredMemory(memoryOf("m1", "Статья про квантование", tags = setOf("arxiv")), 0.9)),
        )

        val block = asm.assemble(ContextRequest("s1", "квантование"))

        assertFalse(block.truncated)
        assertTrue(block.text.contains("[User profile]"))
        assertTrue(block.text.contains("fact language: ru"))
        assertTrue(block.text.contains("list arxiv.categories: cs.LG"))
        assertTrue(block.text.contains("rule: be brief"))
        assertTrue(block.text.contains("[Relevant memories]"))
        assertTrue(block.text.contains("- (episode) Статья про квантование"))
        assertTrue(block.text.contains("tags: arxiv"))
        assertTrue(block.text.contains("[Recent conversation]"))
        assertTrue(block.text.contains("user: Что нового?"))
        assertTrue(block.text.contains("assistant: Вышла статья."))
        assertEquals(listOf("m1"), block.memories.map { it.id })
        assertEquals(2, block.recentTurns.size)
    }

    @Test
    fun `excluded and duplicate memories are filtered`() {
        val (asm, retriever) = assembler(
            memories = listOf(
                ScoredMemory(memoryOf("m1", "one"), 0.9),
                ScoredMemory(memoryOf("m1", "one"), 0.8),
                ScoredMemory(memoryOf("m2", "two"), 0.7),
                ScoredMemory(memoryOf("m3", "three"), 0.6),
            ),
        )

        val block = asm.assemble(ContextRequest("s1", "query", excludeMemoryIds = setOf("m1")))

        assertEquals(listOf("m2", "m3"), block.memories.map { it.id })
        assertEquals(4, retriever.lastQuery?.limit)
    }

    @Test
    fun `budget overflow drops memories first`() {
        personaStore.update { it.copy(facts = mapOf("language" to "ru")) }
        workingContext.append("s1", userTurn("привет", clock.now()))
        workingContext.append("s1", assistantTurn("здравствуйте", clock.now()))
        val (asm, _) = assembler(
            memories = listOf(ScoredMemory(memoryOf("m1", "x".repeat(200)), 1.0)),
            config = ContextConfig(maxChars = 120, maxMemories = 3, maxRecentTurns = 4),
        )

        val block = asm.assemble(ContextRequest("s1", "query"))

        assertTrue(block.truncated)
        assertTrue(block.memories.isEmpty())
        assertFalse(block.text.contains("xxxx"))
        assertTrue(block.text.contains("fact language: ru"))
        assertTrue(block.text.contains("user: привет"))
        assertTrue(block.text.contains("assistant: здравствуйте"))
        assertTrue(block.text.length <= 120)
    }

    @Test
    fun `when budget is tight turns are dropped before persona`() {
        personaStore.update { it.copy(facts = mapOf("language" to "ru")) }
        workingContext.append("s1", userTurn("длинная фраза пользователя номер один", clock.now()))
        workingContext.append("s1", assistantTurn("длинный ответ ассистента номер один", clock.now()))
        val (asm, _) = assembler(config = ContextConfig(maxChars = 45, maxMemories = 0, maxRecentTurns = 4))

        val block = asm.assemble(ContextRequest("s1", "query"))

        assertTrue(block.truncated)
        assertTrue(block.recentTurns.isEmpty())
        assertTrue(block.text.contains("fact language: ru"))
        assertFalse(block.text.contains("user:"))
        assertTrue(block.text.length <= 45)
    }

    @Test
    fun `persona lines are dropped from the end`() {
        personaStore.update {
            it.copy(
                facts = mapOf("language" to "ru"),
                rules = listOf("very long rule ".repeat(10)),
            )
        }
        val (asm, _) = assembler(config = ContextConfig(maxChars = 40, maxMemories = 0, maxRecentTurns = 0))

        val block = asm.assemble(ContextRequest("s1", "query"))

        assertTrue(block.truncated)
        assertTrue(block.text.contains("[User profile]"))
        assertFalse(block.text.contains("very long rule"))
        assertTrue(block.text.length <= 40)
    }

    @Test
    fun `request maxChars overrides config`() {
        personaStore.update { it.copy(facts = mapOf("language" to "ru")) }
        val (asm, _) = assembler(config = ContextConfig(maxChars = 4000, maxMemories = 0, maxRecentTurns = 0))

        val block = asm.assemble(ContextRequest("s1", "query", maxChars = 20))

        assertTrue(block.truncated)
        assertEquals("[User profile]", block.text)
    }

    @Test
    fun `expired working context turns are not included`() {
        personaStore.update { it.copy(rules = listOf("rule")) }
        workingContext.append("s1", userTurn("старое сообщение", clock.now()))
        clock.advance(Duration.ofMinutes(16))
        val (asm, _) = assembler()

        val block = asm.assemble(ContextRequest("s1", "query"))

        assertTrue(block.recentTurns.isEmpty())
        assertFalse(block.text.contains("старое сообщение"))
    }

    @Test
    fun `rejects non-positive maxChars in request`() {
        assertThrows(IllegalArgumentException::class.java) { ContextRequest("s1", "query", maxChars = 0) }
    }
}
