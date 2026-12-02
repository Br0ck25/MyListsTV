package tv.myliststv.launcher.services

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import tv.myliststv.launcher.R
import tv.myliststv.launcher.data.Alerts
import tv.myliststv.launcher.data.SportsFollow
import tv.myliststv.launcher.ui.Phone
import tv.myliststv.launcher.ui.SportsHostUi

/**
 * "Remind me" on a game, on a phone: an alarm is set for the moment the reminder is due ([SportsFollow.leadMs] before the start), and when it goes off with the
 * app closed the reminder is posted as an Android notification that pops up on the screen (and goes in the bell). With the app open the on-screen panel of
 * [SportsHostUi] shows it instead, so it never shows twice. A TV has no notifications to show and keeps the panel and the bell.
 */
object SportsReminderNotifier {
    private const val CHANNEL = "sports_reminders"
    private const val REQUEST = 4202

    private fun channel(c: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = c.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(NotificationChannel(CHANNEL, "Game reminders", NotificationManager.IMPORTANCE_HIGH).apply { description = "A game you asked to be reminded of is about to start." })
    }

    private fun allowed(c: Context) = Build.VERSION.SDK_INT < 33 || c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun pending(c: Context) = PendingIntent.getBroadcast(c, REQUEST, Intent(c, SportsReminderReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** Sets the alarm for the soonest reminder (or clears it when there is none). Safe to call whenever reminders change or the app starts. */
    fun arm(c: Context, skipDue: Boolean = false) {
        if (!Phone.isPhone(c)) return
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        val now = System.currentTimeMillis()
        val next = SportsFollow.reminders().map { it.start - SportsFollow.leadMs() }.filter { !skipDue || it > now }.minOrNull()
        if (next == null) { am.cancel(pending(c)); return }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, maxOf(next, now + 1_000L), pending(c))
    }

    /** The words for the toast after "Remind me" is pressed or cancelled; on a phone, turning one on also asks Android 13 and later for the notification permission. */
    fun message(a: android.app.Activity, on: Boolean): String {
        if (!on) return "Reminder cancelled"
        if (!Phone.isPhone(a)) return "You will see this in the bell when it is about to start"
        if (!allowed(a)) a.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), EpisodeNotifier.REQ_PERMISSION)
        return "You will get a notification when it is about to start"
    }

    /** Shows one reminder as a notification that pops up; a tap opens the launcher. */
    fun post(c: Context, r: SportsFollow.Reminder, now: Long) {
        val text = if (r.start > now) "Starts at ${java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault()).format(r.start)}" else "Has started"
        Alerts.add(Alerts.Item("sports:${r.gameId}", r.gameId, "sports", r.title, text))
        if (!allowed(c)) return
        channel(c)
        val tap = PendingIntent.getActivity(c, r.gameId.hashCode(), c.packageManager.getLaunchIntentForPackage(c.packageName), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        @Suppress("DEPRECATION")
        val b = if (Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(c, CHANNEL) else android.app.Notification.Builder(c).setPriority(android.app.Notification.PRIORITY_HIGH).setDefaults(android.app.Notification.DEFAULT_ALL)
        val n = b.setSmallIcon(R.drawable.ic_bell).setContentTitle(r.title).setContentText(text).setContentIntent(tap).setAutoCancel(true).build()
        try { c.getSystemService(NotificationManager::class.java).notify(("sports:" + r.gameId).hashCode(), n) } catch (_: SecurityException) { }
    }
}

/** The alarm going off (or the phone starting up): posts what is due when the app is closed, then sets the alarm for the next one. */
class SportsReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val front = SportsHostUi.inFront()
        if (i.action != Intent.ACTION_BOOT_COMPLETED && !front) {
            val now = System.currentTimeMillis()
            SportsFollow.dueReminders(now).forEach { SportsReminderNotifier.post(c, it, now) }
        }
        SportsReminderNotifier.arm(c, skipDue = front)
    }
}
