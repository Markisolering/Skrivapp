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
                Message(sender = Sender.CHARACTER, characterId = a.id, text = "Sorterat deckare i fyra timmar. *rättar till glasögonen och ler* Bästa dagen på länge."),
                Message(sender = Sender.CHARACTER, characterId = v.id, text = "Hah! Jag har brottats med en storm utanför Gotland, landkrabba. Fyra timmar med böcker är ingenting."),
                Message(sender = Sender.USER, text = "Viktor, berätta mer om stormen!"),
                Message(sender = Sender.CHARACTER, characterId = a.id, text = "Innan han drar igång: vågorna var säkert två meter, inte tio. Annars kan jag rekommendera avsnittet för sociala koder och etikett. Hylla fyra, andra raden."),
            ),
        )
        app.repo.createChat(chat)
        return chat.id
    }

    private fun solidPng(size: Int, argb: Int): ByteArray {
        fun chunk(out: java.io.ByteArrayOutputStream, type: String, data: ByteArray) {
            val d = java.io.DataOutputStream(out)
            d.writeInt(data.size)
            val td = type.toByteArray() + data
            d.write(td)
            d.writeInt(java.util.zip.CRC32().apply { update(td) }.value.toInt())
        }
        val raw = java.io.ByteArrayOutputStream()
        repeat(size) {
            raw.write(0)
            repeat(size) { raw.write(argb shr 16 and 255); raw.write(argb shr 8 and 255); raw.write(argb and 255) }
        }
        val idat = java.io.ByteArrayOutputStream().also { o ->
            java.util.zip.DeflaterOutputStream(o).use { it.write(raw.toByteArray()) }
        }.toByteArray()
        val ihdr = java.nio.ByteBuffer.allocate(13).putInt(size).putInt(size).put(8).put(2).put(0).put(0).put(0).array()
        val out = java.io.ByteArrayOutputStream()
        out.write(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10))
        chunk(out, "IHDR", ihdr); chunk(out, "IDAT", idat); chunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    @Test fun chatList() { seedChat(); shot("1-chattlista") { ChatListScreen({}, {}, {}) } }
    @Test fun chat() { val id = seedChat(); shot("2-chatt") { ChatScreen(id, {}, {}) } }
    @Test fun chatCollapsed() {
        val app = org.robolectric.RuntimeEnvironment.getApplication() as SkrivApp
        app.repo.saveSettings(app.repo.settings.value.copy(chatHeaderExpanded = false))
        val id = seedChat()
        shot("8-chatt-hopfalld") { ChatScreen(id, {}, {}) }
    }
    @Test fun chatMixedAi() {
        val app = org.robolectric.RuntimeEnvironment.getApplication() as SkrivApp
        val c = app.repo.characters.value
        app.repo.upsertCharacter(c[0].copy(chatProvider = se.skrivapp.data.Provider.OPENAI))
        app.repo.saveSettings(app.repo.settings.value.copy(characterInteraction = se.skrivapp.data.Interaction.CONVERSATION))
        val id = seedChat()
        shot("11-chatt-olika-ai") { ChatScreen(id, {}, {}) }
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

    @Test fun archive() {
        val app = org.robolectric.RuntimeEnvironment.getApplication() as SkrivApp
        val colors = listOf(0xFF7C6CFF, 0xFFFF7A59, 0xFF30D158, 0xFF0A84FF, 0xFFFFB340)
        val paths = colors.mapIndexed { i, c ->
            // Enfärgad PNG utan Androids kodare (Bitmap.compress kraschar i Robolectric).
            File(app.filesDir, "img$i.png").apply { writeBytes(solidPng(64, c.toInt())) }.path
        }
        paths.forEachIndexed { i, p ->
            app.repo.addStudioItem(se.skrivapp.data.StudioItem(media = se.skrivapp.data.Media(se.skrivapp.data.MediaType.IMAGE, p, "bild $i")))
        }
        // Robolectrics grafik kraschar vid avkodning i bakgrundstrådar – avkoda på testtråden.
        coil3.SingletonImageLoader.setUnsafe(
            coil3.ImageLoader.Builder(app)
                .fetcherCoroutineContext(kotlinx.coroutines.Dispatchers.Unconfined)
                .decoderCoroutineContext(kotlinx.coroutines.Dispatchers.Unconfined)
                .build()
        )
        shot("9-arkiv") { ArchiveScreen({}, {}) }
    }

    @Test fun appIcon() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val px = 384
        val out = Bitmap.createBitmap(px * 4 + 60, px + 20, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        canvas.drawColor(0xFF2B2B33.toInt())
        fun layer(id: Int, c: android.graphics.Canvas, tint: Int? = null) {
            val d = ctx.getDrawable(id)!!.mutate()
            // Adaptiva ikoner är 108dp där 72dp syns: skala upp så att de inre 72dp fyller ytan.
            val extra = px * 18 / 72
            d.setBounds(-extra, -extra, px + extra, px + extra)
            if (tint != null) d.setTint(tint)
            d.draw(c)
        }
        fun icon(x: Int, mask: android.graphics.Path, mono: Boolean = false) {
            val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(bmp)
            c.clipPath(mask)
            if (mono) {
                c.drawColor(0xFF3A3F55.toInt())
                layer(se.skrivapp.R.drawable.ic_launcher_monochrome, c, 0xFFD0D8FF.toInt())
            } else {
                layer(se.skrivapp.R.drawable.ic_launcher_background, c)
                layer(se.skrivapp.R.drawable.ic_launcher_foreground, c)
            }
            canvas.drawBitmap(bmp, x.toFloat(), 10f, null)
        }
        val circle = android.graphics.Path().apply { addCircle(px / 2f, px / 2f, px / 2f, android.graphics.Path.Direction.CW) }
        val squircle = android.graphics.Path().apply {
            addRoundRect(0f, 0f, px.toFloat(), px.toFloat(), px * 0.28f, px * 0.28f, android.graphics.Path.Direction.CW)
        }
        icon(10, circle)
        icon(px + 25, squircle)
        icon(2 * px + 40, circle, mono = true)
        // Notisikonen (vit på mörkt), uppskalad.
        val n = ctx.getDrawable(se.skrivapp.R.drawable.ic_notification)!!
        n.setBounds(3 * px + 50 + px / 4, 10 + px / 4, 3 * px + 50 + px * 3 / 4, 10 + px * 3 / 4)
        n.draw(canvas)
        File("build/screens").mkdirs()
        File("build/screens/0-appikon.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test @Config(qualifiers = "w400dp-h3000dp-xxhdpi")
    fun settingsTall() {
        val app = org.robolectric.RuntimeEnvironment.getApplication() as SkrivApp
        val c = app.repo.characters.value
        app.repo.upsertCharacter(c[0].copy(chatProvider = se.skrivapp.data.Provider.OPENAI))
        app.repo.saveSettings(app.repo.settings.value.copy(characterInteraction = se.skrivapp.data.Interaction.CONVERSATION))
        shot("10-installningar-hela") { SettingsScreen {} }
    }

    @Test fun scenarioForm() { shot("12-slumpa") { ScenarioScreen({}, {}) } }

    @Test fun characterEdit() {
        val app = org.robolectric.RuntimeEnvironment.getApplication() as SkrivApp
        val id = app.repo.characters.value[0].id
        shot("6-redigera-karaktar") { CharacterEditScreen(id) {} }
    }
}
