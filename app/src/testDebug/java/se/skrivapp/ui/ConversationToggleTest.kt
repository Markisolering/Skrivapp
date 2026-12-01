package se.skrivapp.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import se.skrivapp.SkrivApp
import se.skrivapp.data.Chat
import se.skrivapp.data.Interaction
import se.skrivapp.data.Provider

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ConversationToggleTest {
    @Test
    fun toggleIsSyncedWithSettingAndRestoresPreviousMode() {
        val app = RuntimeEnvironment.getApplication() as SkrivApp
        val (a, v) = app.repo.characters.value
        val chat = Chat(id = "t", participantIds = listOf(a.id, v.id))
        app.repo.createChat(chat)
        app.repo.saveSettings(app.repo.settings.value.copy(
            chatProvider = Provider.ANTHROPIC, characterInteraction = Interaction.INDEPENDENT,
        ))
        val vm = ChatViewModel(app, "t")
        fun idle() = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        idle()

        // Samma AI för alla → knappen visas inte.
        assertFalse(vm.mixedAi.value)
        app.repo.upsertCharacter(a.copy(chatProvider = Provider.OPENAI)); idle()
        assertTrue(vm.mixedAi.value)

        vm.toggleConversation(); idle()
        assertEquals(Interaction.CONVERSATION, app.repo.settings.value.characterInteraction)
        assertTrue(vm.conversationOn.value)

        // Av → tillbaka till läget innan (Var för sig), inte alltid "Reagerar".
        vm.toggleConversation(); idle()
        assertEquals(Interaction.INDEPENDENT, app.repo.settings.value.characterInteraction)
        assertFalse(vm.conversationOn.value)
    }
}
