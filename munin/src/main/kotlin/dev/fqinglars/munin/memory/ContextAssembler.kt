package dev.fqinglars.munin.memory

import dev.fqinglars.munin.model.ContextBlock
import dev.fqinglars.munin.model.ContextConfig
import dev.fqinglars.munin.model.ContextRequest
import dev.fqinglars.munin.model.ConversationTurn
import dev.fqinglars.munin.model.MemoryItem
import dev.fqinglars.munin.model.MemoryQuery
import dev.fqinglars.munin.model.PersonaProfile
import dev.fqinglars.munin.model.TurnRole
import dev.fqinglars.munin.port.MemoryRetriever
import dev.fqinglars.munin.port.PersonaStore
import dev.fqinglars.munin.port.WorkingContextStore

class ContextAssembler(
    private val personaStore: PersonaStore,
    private val workingContext: WorkingContextStore,
    private val memoryRetriever: MemoryRetriever,
    private val config: ContextConfig = ContextConfig(),
) {
    fun assemble(request: ContextRequest): ContextBlock {
        val maxChars = request.maxChars ?: config.maxChars
        val persona = personaStore.get()

        val memories = if (config.maxMemories == 0) {
            mutableListOf()
        } else {
            val fetchLimit = config.maxMemories + request.excludeMemoryIds.size
            memoryRetriever.retrieve(MemoryQuery(request.transcript, fetchLimit))
                .map { it.item }
                .filter { it.id !in request.excludeMemoryIds }
                .distinctBy { it.id }
                .take(config.maxMemories)
                .toMutableList()
        }
        val turns = workingContext.recent(request.sessionId, config.maxRecentTurns).toMutableList()
        val personaLines = renderPersonaLines(persona).toMutableList()

        var truncated = false
        var text = render(personaLines, memories, turns)
        while (text.length > maxChars) {
            when {
                memories.isNotEmpty() -> {
                    memories.removeAt(memories.lastIndex)
                    truncated = true
                }
                turns.isNotEmpty() -> {
                    turns.removeAt(0)
                    truncated = true
                }
                personaLines.isNotEmpty() -> {
                    personaLines.removeAt(personaLines.lastIndex)
                    truncated = true
                }
                else -> break
            }
            text = render(personaLines, memories, turns)
        }
        if (text.length > maxChars) {
            text = text.take(maxChars)
            truncated = true
        }

        return ContextBlock(
            persona = persona,
            memories = memories.toList(),
            recentTurns = turns.toList(),
            text = text,
            truncated = truncated,
        )
    }

    private fun renderPersonaLines(persona: PersonaProfile): List<String> {
        if (persona.isEmpty) return emptyList()
        val lines = ArrayList<String>()
        lines.add("[User profile]")
        persona.facts.forEach { (key, value) -> lines.add("- fact " + key + ": " + value) }
        persona.lists.forEach { (key, values) -> lines.add("- list " + key + ": " + values.joinToString(", ")) }
        persona.rules.forEach { rule -> lines.add("- rule: " + rule) }
        return lines
    }

    private fun renderMemoryLines(memories: List<MemoryItem>): List<String> {
        if (memories.isEmpty()) return emptyList()
        val lines = ArrayList<String>()
        lines.add("[Relevant memories]")
        for (item in memories) {
            val tags = if (item.tags.isEmpty()) "" else " [tags: " + item.tags.sorted().joinToString(", ") + "]"
            lines.add("- (" + item.kind.name.lowercase() + ") " + item.content + tags)
        }
        return lines
    }

    private fun renderTurnLines(turns: List<ConversationTurn>): List<String> {
        if (turns.isEmpty()) return emptyList()
        val lines = ArrayList<String>()
        lines.add("[Recent conversation]")
        for (turn in turns) {
            val speaker = if (turn.role == TurnRole.USER) "user" else "assistant"
            lines.add(speaker + ": " + turn.text)
        }
        return lines
    }

    private fun render(
        personaLines: List<String>,
        memories: List<MemoryItem>,
        turns: List<ConversationTurn>,
    ): String {
        val sections = ArrayList<List<String>>(3)
        if (personaLines.isNotEmpty()) sections.add(personaLines)
        if (memories.isNotEmpty()) sections.add(renderMemoryLines(memories))
        if (turns.isNotEmpty()) sections.add(renderTurnLines(turns))
        return sections.joinToString("\n\n") { it.joinToString("\n") }
    }
}
