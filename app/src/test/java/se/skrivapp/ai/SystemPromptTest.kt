package se.skrivapp.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import se.skrivapp.data.Character
import se.skrivapp.data.Chat

class SystemPromptTest {
    private val a = Character(id = "a", name = "Astrid")

    @Test
    fun globalAndChatPromptsAreAddedLast() {
        val chat = Chat(participantIds = listOf("a"), systemPrompt = "Det här är ett skräckäventyr.")
        val instructions = PromptBuilder.instructions("Svara alltid kort.", chat.systemPrompt)
        val (system, _) = PromptBuilder.forCharacter(chat, a, listOf(a), "Kalle", instructions = instructions)
        val section = system.substringAfter("## Instruktioner från Kalle (följ alltid dessa)")
        assertTrue(system, section.contains("Svara alltid kort."))
        assertTrue(system, section.contains("Det här är ett skräckäventyr."))
        // Sist i prompten, så att de väger tyngst.
        assertTrue(system.trimEnd().endsWith("Det här är ett skräckäventyr."))
    }

    @Test
    fun emptyPromptsAddNothing() {
        assertTrue(PromptBuilder.instructions("  ", "").isEmpty())
        val (system, _) = PromptBuilder.forCharacter(Chat(participantIds = listOf("a")), a, listOf(a), "Kalle")
        assertFalse(system.contains("Instruktioner från"))
    }

    @Test
    fun exHumanTasksRespectLimits() {
        assertEquals(listOf("Svara kort", "Var snäll"), ExHumanClient.toTasks(listOf("- Svara kort\n- Var snäll")))
        val many = ExHumanClient.toTasks(listOf((1..8).joinToString("\n") { "Regel $it" }))
        assertEquals(ExHumanClient.MAX_TASKS, many.size)
        assertTrue(many.last().contains("Regel 5") && many.last().contains("Regel 8")) // resten slås ihop
        val long = ExHumanClient.toTasks(listOf("x".repeat(3000)))
        assertEquals(ExHumanClient.MAX_TASKS_CHARS, long.sumOf { it.length })
    }

    @Test
    fun exHumanRequestContainsTasks() {
        val body = ExHumanClient.chatRequest(
            ExHumanProfile("a", "Astrid", ""), ExHumanProfile("u", "Kalle", ""), emptyList(),
            ExHumanOptions(nsfw = false, tasks = listOf("Svara kort")),
        ).toString()
        assertTrue(body, body.contains("\"tasks\":[\"Svara kort\"]"))
        val none = ExHumanClient.chatRequest(
            ExHumanProfile("a", "Astrid", ""), ExHumanProfile("u", "Kalle", ""), emptyList(), ExHumanOptions(nsfw = false),
        ).toString()
        assertFalse(none.contains("tasks"))
    }
}
