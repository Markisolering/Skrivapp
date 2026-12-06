package se.skrivapp

import android.app.Activity
import android.app.Application
import android.os.Bundle
import se.skrivapp.ai.AiService
import se.skrivapp.background.BackgroundWork
import se.skrivapp.chat.ChatEngine
import se.skrivapp.data.Repository
import se.skrivapp.studio.ScenarioMaker
import se.skrivapp.studio.Studio
import se.skrivapp.update.Updater

class SkrivApp : Application() {
    lateinit var repo: Repository
        private set
    lateinit var ai: AiService
        private set
    lateinit var updater: Updater
        private set
    lateinit var work: BackgroundWork
        private set
    lateinit var engine: ChatEngine
        private set
    lateinit var studio: Studio
        private set
    lateinit var scenarios: ScenarioMaker
        private set

    override fun onCreate() {
        super.onCreate()
        repo = Repository(filesDir).also { it.load() }
        ai = AiService(repo)
        updater = Updater(this, repo)
        work = BackgroundWork(this)
        engine = ChatEngine(repo, ai, work)
        studio = Studio(repo, ai, work)
        scenarios = ScenarioMaker(repo, ai, work)

        // Håll koll på om appen syns, så att notiser bara visas när den ligger i bakgrunden.
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var started = 0
            override fun onActivityStarted(activity: Activity) { started++; work.appInForeground = true }
            override fun onActivityStopped(activity: Activity) { started--; work.appInForeground = started > 0 }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }
}
