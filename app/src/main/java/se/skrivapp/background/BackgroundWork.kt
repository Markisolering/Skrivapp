package se.skrivapp.background

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import se.skrivapp.MainActivity
import se.skrivapp.R
import java.util.concurrent.atomic.AtomicInteger

/**
 * Håller reda på pågående AI-jobb. Så länge något jobb körs går en förgrundstjänst
 * med en notis, så att Android inte stänger appen när man lämnar den. När ett jobb
 * blir klart medan appen ligger i bakgrunden visas en notis.
 */
class BackgroundWork(private val context: Context) {

    private val active = mutableMapOf<Int, String>()
    private val ids = AtomicInteger(0)
    private val doneIds = AtomicInteger(1000)

    /** Sätts av appen: ligger någon skärm i förgrunden? */
    @Volatile var appInForeground: Boolean = true

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_WORK, "Pågående generering", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "Visas medan Skrivapp skapar text, bilder eller video" }
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_DONE, "Klart", NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = "När en bild, video eller ett svar är klart" }
            )
        }
    }

    @Synchronized
    fun begin(label: String): Int {
        val id = ids.incrementAndGet()
        val wasIdle = active.isEmpty()
        active[id] = label
        if (wasIdle) {
            GenerationService.stopRequested = false
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, GenerationService::class.java).putExtra(EXTRA_TEXT, label))
            }
        } else {
            update(label)
        }
        return id
    }

    /** Uppdaterar texten i notisen för pågående arbete. */
    fun update(text: String) {
        if (active.isEmpty()) return
        notify(WORK_ID, workNotification(context, text, active.size))
    }

    @Synchronized
    /** @param route skärm att öppna från notisen (t.ex. "scenario"), annars chatten [chatId]. */
    fun end(id: Int, doneText: String? = null, chatId: String? = null, route: String? = null) {
        active.remove(id)
        if (active.isEmpty()) {
            GenerationService.requestStop()
        } else {
            update(active.values.last())
        }
        if (doneText != null && !appInForeground) {
            val n = NotificationCompat.Builder(context, CHANNEL_DONE)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Skrivapp")
                .setContentText(doneText)
                .setStyle(NotificationCompat.BigTextStyle().bigText(doneText))
                .setContentIntent(openApp(context, chatId, route))
                .setAutoCancel(true)
                .build()
            notify(doneIds.incrementAndGet(), n)
        }
    }

    private fun notify(id: Int, n: Notification) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        runCatching { NotificationManagerCompat.from(context).notify(id, n) }
    }

    companion object {
        const val CHANNEL_WORK = "work"
        const val CHANNEL_DONE = "done"
        const val WORK_ID = 1
        const val EXTRA_TEXT = "text"
        const val EXTRA_CHAT = "chatId"
        const val EXTRA_ROUTE = "route"

        fun openApp(context: Context, chatId: String?, route: String? = null): PendingIntent {
            val intent = Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .apply {
                    if (chatId != null) putExtra(EXTRA_CHAT, chatId)
                    if (route != null) putExtra(EXTRA_ROUTE, route)
                }
            return PendingIntent.getActivity(
                context, (route ?: chatId)?.hashCode() ?: 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        fun workNotification(context: Context, text: String, count: Int = 1): Notification =
            NotificationCompat.Builder(context, CHANNEL_WORK)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(if (count > 1) "Skrivapp arbetar ($count)" else "Skrivapp arbetar")
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setProgress(0, 0, true)
                .setContentIntent(openApp(context, null))
                .build()
    }
}

/** Förgrundstjänst som håller appen vid liv medan AI-jobb körs. */
class GenerationService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val text = intent?.getStringExtra(BackgroundWork.EXTRA_TEXT) ?: "Skapar…"
        // startForeground måste alltid anropas efter startForegroundService, även om jobbet redan är klart.
        ServiceCompat.startForeground(
            this, BackgroundWork.WORK_ID, BackgroundWork.workNotification(this, text),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
        )
        synchronized(lock) {
            if (stopRequested) stopNow() else running = this
        }
        return START_NOT_STICKY
    }

    private fun stopNow() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
        running = null
    }

    override fun onDestroy() {
        synchronized(lock) { if (running === this) running = null }
        super.onDestroy()
    }

    companion object {
        private val lock = Any()
        private var running: GenerationService? = null
        @Volatile var stopRequested = false

        /** Stoppar tjänsten – direkt om den har startat, annars så fort den startar. */
        fun requestStop() = synchronized(lock) {
            val s = running
            if (s != null) s.stopNow() else stopRequested = true
        }
    }
}
