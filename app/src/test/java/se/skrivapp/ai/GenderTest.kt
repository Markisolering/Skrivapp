package se.skrivapp.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import se.skrivapp.data.Character
import se.skrivapp.data.Chat
import se.skrivapp.data.Gender

class GenderTest {
    private val a = Character(id = "a", name = "Astrid", gender = Gender.FEMALE, appearance = "silver hair")
    private val v = Character(id = "v", name = "Viktor", gender = Gender.MALE)
    private val x = Character(id = "x", name = "Kim")

    @Test
    fun promptTellsGenderOfEveryone() {
        val chat = Chat(participantIds = listOf("a", "v", "x"))
        val (system, _) = PromptBuilder.forCharacter(chat, a, listOf(a, v, x), "Kalle", userGender = Gender.MALE)
        assertTrue(system, system.contains("Kön: kvinna"))
        assertTrue(system, system.contains("\"hon\""))
        assertTrue(system, system.contains("Kalle (människan som skriver i appen, man)"))
        assertTrue(system, system.contains("- Viktor (man):"))
        assertTrue(system, system.contains("- Kim:"))          // inte angivet → inget kön
        assertFalse(system, system.contains("Kim ("))
    }

    @Test
    fun imageDescriptionsIncludeGender() {
        assertEquals("Astrid at the beach. Astrid is a woman and looks like: silver hair",
            PromptBuilder.withDescriptions("Astrid at the beach", listOf(a)))
        assertEquals("Viktor sails. Viktor is a man", PromptBuilder.withDescriptions("Viktor sails", listOf(v)))
    }

    @Test
    fun exHumanGetsPronouns() {
        val body = ExHumanClient.chatRequest(
            ExHumanProfile("a", "Astrid", "", pronoun = Gender.exHumanPronoun(Gender.FEMALE)),
            ExHumanProfile("u", "Kalle", "", pronoun = Gender.exHumanPronoun(Gender.MALE)),
            emptyList(), ExHumanOptions(nsfw = false),
        ).toString()
        assertTrue(body, body.contains("\"pronoun\":\"she/her\""))
        assertTrue(body, body.contains("\"pronoun\":\"he/him\""))
        val none = ExHumanClient.chatRequest(ExHumanProfile("x", "Kim", ""), ExHumanProfile("u", "U", ""),
            emptyList(), ExHumanOptions(nsfw = false)).toString()
        assertFalse(none.contains("pronoun"))
    }
}
