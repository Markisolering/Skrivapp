package se.skrivapp.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import se.skrivapp.SkrivApp
import se.skrivapp.data.Chat
import se.skrivapp.data.Message
import se.skrivapp.data.Sender
import se.skrivapp.ui.theme.SkrivTheme
import java.io.File

/**
 * Renderar skärmarna till PNG-filer i app/build/screens/ för att granska designen.
 * Kör: SCREENSHOTS=1 ./gradlew testDebugUnitTest --tests '*ScreenshotTest*'
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h860dp-xxhdpi")
class ScreenshotTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun only() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        GlassConfig.blur = false
    }

    private fun shot(name: String, night: Boolean = false, content: @androidx.compose.runtime.Composable () -> Unit) {
        if (night) org.robolectric.RuntimeEnvironment.setQualifiers("+night")
        // Oändliga animationer (laddningsindikatorer) gör att UI:t aldrig blir "idle".
        compose.mainClock.autoAdvance = false
        compose.setContent { SkrivTheme { content() } }
        compose.mainClock.advanceTimeBy(1500)
        compose.mainClock.advanceTimeBy(100)
        val view = compose.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bmp))
        val dir = File("build/screens").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun seedChat(): String {
        val app = org.robolectric.RuntimeEnvironment.getApplication() as SkrivApp
        val chars = app.repo.characters.value
        val a = chars[0]; val v = chars[1]
        val chat = Chat(
            title = "Kvällsfika", scenario = "Ett regnigt café i Gamla stan",
            participantIds = chars.map { it.id },
            messages = listOf(
                Message(sender = Sender.USER, text = "Hej båda två! Vad har ni gjort idag?"),
                Message(sender = Sender.CHARACTER, characterId = a.id, text = "*rättar till glasögonen* Sorterat deckare i fyra timmar. Bästa dagen på länge."),
                Message(sender = Sender.CHARACTER, characterId = v.id, text = "Hah! Jag har brottats med en storm utanför Gotland, landkrabba. Fyra timmar med böcker är ingenting."),
                Message(sender = Sender.USER, text = "Viktor, berätta mer om stormen!"),
                Message(sender = Sender.CHARACTER, characterId = a.id, text = "Innan han drar igång: vågorna var säkert två meter, inte tio. Annars kan jag rekommendera avsnittet för sociala koder och etikett. Hylla fyra, andra raden."),
            ),
        )
        app.repo.createChat(chat)
        return chat.id
    }

    @Test fun chatList() { seedChat(); shot("1-chattlista") { ChatListScreen({}, {}, {}) } }
    @Test fun chat() { val id = seedChat(); shot("2-chatt") { ChatScreen(id, {}, {}) } }
    @Test fun chatCollapsed() {
        val app = org.robolectric.RuntimeEnvironment.getApplication() as SkrivApp
        app.repo.saveSettings(app.repo.settings.value.copy(chatHeaderExpanded = false))
        val id = seedChat()
        shot("8-chatt-hopfalld") { ChatScreen(id, {}, {}) }
    }
    @Test fun chatDark() { val id = seedChat(); shot("3-chatt-morkt", night = true) { ChatScreen(id, {}, {}) } }
    @Test fun settings() { shot("4-installningar") { SettingsScreen {} } }
    @Test fun characters() { shot("5-karaktarer") { CharactersScreen({}, {}) } }
    @Test fun studio() {
        val app = org.robolectric.RuntimeEnvironment.getApplication() as SkrivApp
        app.studio.jobs.value = listOf(se.skrivapp.studio.StudioJob(type = se.skrivapp.data.MediaType.VIDEO,
            prompt = "A sea captain in a storm off Gotland, cinematic", status = "Genererar video… 40 %"))
        shot("7-studio") { StudioScreen {} }
    }

    @Test fun characterEdit() {
        val app = org.robolectric.RuntimeEnvironment.getApplication() as SkrivApp
        val id = app.repo.characters.value[0].id
        shot("6-redigera-karaktar") { CharacterEditScreen(id) {} }
    }
}
