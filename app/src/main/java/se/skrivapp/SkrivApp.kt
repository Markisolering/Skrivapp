package se.skrivapp

import android.app.Application
import se.skrivapp.ai.AiService
import se.skrivapp.data.Repository

class SkrivApp : Application() {
    lateinit var repo: Repository
        private set
    lateinit var ai: AiService
        private set

    override fun onCreate() {
        super.onCreate()
        repo = Repository(filesDir).also { it.load() }
        ai = AiService(repo)
    }
}
