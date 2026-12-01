package se.skrivapp

import android.app.Application
import se.skrivapp.ai.AiService
import se.skrivapp.data.Repository
import se.skrivapp.studio.Studio
import se.skrivapp.update.Updater

class SkrivApp : Application() {
    lateinit var repo: Repository
        private set
    lateinit var ai: AiService
        private set
    lateinit var updater: Updater
        private set
    lateinit var studio: Studio
        private set

    override fun onCreate() {
        super.onCreate()
        repo = Repository(filesDir).also { it.load() }
        ai = AiService(repo)
        updater = Updater(this, repo)
        studio = Studio(repo, ai)
    }
}
