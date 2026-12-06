package se.skrivapp.chat

import android.os.Looper
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import se.skrivapp.SkrivApp
import se.skrivapp.ai.ScenarioRequest
import se.skrivapp.ai.ScenarioSlot
import se.skrivapp.background.BackgroundWork
import se.skrivapp.data.Provider
import se.skrivapp.studio.ScenarioMaker
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScenarioBackgroundTest {
    private val json = """{"title":"Test","setting":"S","goal":"","characters":[{"name":"Ada","gender":"female","appearance":"a","persona":"p"}],"relationships":[]}"""
        .replace("\"", "\\\"")

    private fun server(delayMs: Long = 0) = MockWebServer().apply {
        enqueue(MockResponse().setBodyDelay(delayMs, TimeUnit.MILLISECONDS)
            .setBody("data: {\"choices\":[{\"delta\":{\"content\":\"$json\"}}]}\n\ndata: [DONE]\n\n"))
        start()
    }

    private fun pump(ms: Long, until: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end && !until()) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun runsInBackgroundWithChosenAi() {
        val app = RuntimeEnvironment.getApplication() as SkrivApp
        val openAi = server(); val grok = server(delayMs = 500)
        app.repo.saveSettings(app.repo.settings.value.copy(
            chatProvider = Provider.OPENAI,
            openAiApiKey = "k", openAiBaseUrl = openAi.url("/v1").toString(),
            grokApiKey = "k", grokBaseUrl = grok.url("/v1").toString(),
        ))
        assertEquals(listOf(Provider.OPENAI, Provider.GROK), app.ai.scenarioProviders())

        // Du väljer Grok fast standard är OpenAI.
        app.scenarios.generate(ScenarioRequest(slots = listOf(ScenarioSlot())), Provider.GROK)
        assertTrue(app.scenarios.state.value is ScenarioMaker.State.Running)
        pump(10_000) { app.scenarios.state.value !is ScenarioMaker.State.Running }

        val done = app.scenarios.state.value as ScenarioMaker.State.Done
        assertEquals(Provider.GROK, done.provider)
        assertEquals("Ada", done.scenario.characters.single().name)
        assertEquals(1, grok.requestCount)
        assertEquals(0, openAi.requestCount)
        // Formuläret och valet finns kvar till nästa gång.
        assertEquals(Provider.GROK, app.scenarios.lastProvider)
        openAi.shutdown(); grok.shutdown()
    }

    @Test
    fun cancelStops() {
        val app = RuntimeEnvironment.getApplication() as SkrivApp
        val slow = server(delayMs = 5_000)
        app.repo.saveSettings(app.repo.settings.value.copy(openAiApiKey = "k", openAiBaseUrl = slow.url("/v1").toString()))
        app.scenarios.generate(ScenarioRequest(slots = listOf(ScenarioSlot())), Provider.OPENAI)
        pump(300) { false }
        app.scenarios.cancel()
        pump(300) { false }
        assertTrue(app.scenarios.state.value is ScenarioMaker.State.Idle)
        slow.shutdown()
    }

    @Test
    fun notificationOpensScenarioScreen() {
        val app = RuntimeEnvironment.getApplication()
        val pi = BackgroundWork.openApp(app, null, "scenario")
        val intent = shadowOf(pi).savedIntent
        assertEquals("scenario", intent.getStringExtra(BackgroundWork.EXTRA_ROUTE))
    }
}
