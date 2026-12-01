package tv.myliststv.launcher.services

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import tv.myliststv.launcher.R
import tv.myliststv.launcher.data.*
import tv.myliststv.launcher.screens.DetailsActivity
import tv.myliststv.launcher.ui.Phone

/**
 * New-episode notifications on a phone: the same alerts the bell holds on a TV ([Alerts]), posted as Android notifications. A job that
 * Android runs about every six hours, with the app closed, looks at the Library's series (and the shows turned on with the bell button on
 * their page); a tap on a notification opens that show. Not used on a TV, which has no notifications to show.
 */
object EpisodeNotifier {
    private const val CHANNEL = "episodes"
    private const val JOB_ID = 4201
    const val REQ_PERMISSION = 77

    /** Whether this box should post them: a phone, with the setting on. */
    fun wanted(c: Context) = Phone.isPhone(c) && Prefs.episodeNotes

    private fun channel(c: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = c.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "New episodes", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "A show in your Library has a new episode out." })
        }
    }

    private fun allowed(c: Context) = Build.VERSION.SDK_INT < 33 || c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Android 13 and later ask before notifications can show. Asked once on its own; turning the setting on asks again. */
    fun askPermission(a: android.app.Activity) {
        if (Build.VERSION.SDK_INT >= 33 && !allowed(a)) a.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), REQ_PERMISSION)
    }

    /** Shows one alert as a notification. Tapping it opens the show. */
    fun post(c: Context, a: Alerts.Item) {
        if (!wanted(c) || !allowed(c)) return
        channel(c)
        val open = Intent(c, DetailsActivity::class.java).putExtra("meta", Json.metaToJson(Meta(a.metaId, a.type, a.title)))
        val tap = PendingIntent.getActivity(c, a.id.hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(c, CHANNEL) else android.app.Notification.Builder(c)
        val n = builder.setSmallIcon(R.drawable.ic_bell).setContentTitle(a.title).setContentText(a.text).setContentIntent(tap).setAutoCancel(true).build()
        try { c.getSystemService(NotificationManager::class.java).notify(a.id.hashCode(), n) } catch (_: SecurityException) { }
    }

    /** Schedules or cancels the six-hourly look to match the setting. Safe to call whenever the setting changes or the app starts. */
    fun apply(c: Context) {
        val js = c.getSystemService(JobScheduler::class.java) ?: return
        if (!wanted(c)) { js.cancel(JOB_ID); return }
        if (js.getPendingJob(JOB_ID) != null) return
        js.schedule(JobInfo.Builder(JOB_ID, ComponentName(c, EpisodeJob::class.java)).setPeriodic(6 * 3600_000L).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build())
    }
}

/** The six-hourly look: loads the addons, asks each followed show for its episodes, and lets [Alerts] post what is new. */
class EpisodeJob : JobService() {
    private val handler = Handler(Looper.getMainLooper())

    override fun onStartJob(p: JobParameters): Boolean {
        if (!EpisodeNotifier.wanted(this)) return false
        var ended = false
        val finish = { if (!ended) { ended = true; jobFinished(p, false) } }
        // The answers come in on their own as each show replies: give them 40 seconds, and never hold the job longer than 90.
        AddonStore.load { Alerts.check(force = true) { }; handler.postDelayed({ finish() }, 40_000) }
        handler.postDelayed({ finish() }, 90_000)
        return true
    }

    override fun onStopJob(p: JobParameters) = false
}
