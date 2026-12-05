package tv.myliststv.launcher.services

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import org.json.JSONObject
import tv.myliststv.launcher.R
import tv.myliststv.launcher.data.RecJobs
import tv.myliststv.launcher.data.ShareSync

/**
 * Keeps one request open to the viewer's account while this TV can record, so a recording left from the phone (away from home) reaches the TV in seconds instead of at
 * the next timed check. The account answers the request when something was left; this TV then takes its jobs the usual way ([RecJobs.pickup]). When the line drops it is
 * made again after a pause that grows to five minutes, and the timed check ([RecJobs.arm]) still runs, so a missed answer only delays a recording.
 */
class RecListenService : Service() {
    @Volatile private var running = false
    private var thread: Thread? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        channel(this)
        try {
            val n = note(this)
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTE_ID, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(NOTE_ID, n)
        } catch (_: Exception) { stopSelf(); return START_NOT_STICKY }
        if (!running) { running = true; thread = Thread { listen(applicationContext) }.also { it.isDaemon = true; it.start() } }
        return START_STICKY
    }

    override fun onDestroy() { running = false; thread?.interrupt(); super.onDestroy() }

    private fun listen(c: Context) {
        var since = ""; var pause = 15_000L
        while (running) {
            if (!RecJobs.isRecorder(c)) { stopSelf(); return }
            try {
                val (code, text) = ShareSync.post("rec-jobs", JSONObject().put("action", "wait").put("since", since), readMs = 75_000)
                val o = if (code in 200..299) JSONObject(text) else null
                if (o == null) throw IllegalStateException("HTTP $code")
                val ping = o.optString("ping")
                if (since.isEmpty() || o.optBoolean("changed")) RecJobs.pickup(c)   // the first answer just says where things stand; look anyway in case something is waiting
                since = ping.ifEmpty { "0" }; pause = 15_000L
            } catch (_: InterruptedException) { return
            } catch (_: Exception) {
                try { Thread.sleep(pause) } catch (_: InterruptedException) { return }
                pause = minOf(pause * 2, 300_000L)
            }
        }
    }

    companion object {
        private const val NOTE_ID = 4312
        private const val CHANNEL = "listening"

        /** Starts listening when this box is a TV that can record, or does nothing (the system may refuse a start from the background; the timed check covers that). */
        fun ensure(c: Context) {
            try {
                if (!RecJobs.isRecorder(c)) { c.applicationContext.stopService(Intent(c.applicationContext, RecListenService::class.java)); return }
                val i = Intent(c.applicationContext, RecListenService::class.java)
                if (Build.VERSION.SDK_INT >= 26) c.applicationContext.startForegroundService(i) else c.applicationContext.startService(i)
            } catch (_: Exception) { }
        }

        private fun channel(c: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val nm = c.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(NotificationChannel(CHANNEL, "Ready for recordings", NotificationManager.IMPORTANCE_MIN).apply { description = "Lets a recording left on your account from your phone reach this TV right away." })
        }

        private fun note(c: Context): Notification {
            @Suppress("DEPRECATION")
            val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, CHANNEL) else Notification.Builder(c)
            return b.setSmallIcon(R.drawable.ic_bell).setContentTitle("My Lists TV").setContentText("Ready to take recordings from your phone").setOngoing(true).build()
        }
    }
}
