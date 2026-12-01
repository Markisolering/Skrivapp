package se.skrivapp.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import se.skrivapp.SkrivApp
import se.skrivapp.data.Provider
import se.skrivapp.ui.theme.SkrivTheme

/** Byter man AI i Inställningar och går tillbaka med pilen ska bytet gälla. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SettingsAutosaveTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun changingChatAiIsSavedWhenLeavingWithBackArrow() {
        GlassConfig.blur = false
        val app = RuntimeEnvironment.getApplication() as SkrivApp
        app.repo.saveSettings(app.repo.settings.value.copy(chatProvider = Provider.ANTHROPIC))
        var left = false
        compose.setContent { SkrivTheme { SettingsScreen(back = { left = true }) } }

        // "OpenAI" finns både som flik och i raden för Text – den andra är Text-raden.
        // Klickhändelsen anropas direkt: i testets lilla fönster ligger raden utanför skärmen.
        compose.onAllNodesWithText("OpenAI")[1].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        compose.onNodeWithContentDescription("Tillbaka").performClick()

        assertTrue(left)
        assertEquals(Provider.OPENAI, app.repo.settings.value.chatProvider)
    }
}
