package tv.myliststv.launcher.services

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import tv.myliststv.launcher.R
import tv.myliststv.launcher.data.Rec
import tv.myliststv.launcher.data.Logs
import tv.myliststv.launcher.data.AddonChannels
import tv.myliststv.launcher.data.StreamItem
import tv.myliststv.launcher.data.LiveTv
import tv.myliststv.launcher.data.RecEngine
import tv.myliststv.launcher.data.RecJobs
import tv.myliststv.launcher.data.RecRules
import tv.myliststv.launcher.data.RecStorage
import tv.myliststv.launcher.data.Recs
import java.util.concurrent.ConcurrentHashMap

/**
 * Runs the recordings and downloads. While anything is going (or is about to start) it is a foreground service, so the system keeps the app, the network and the
 * box awake; when nothing is left it stops itself and an alarm is set for the next scheduled recording. Each recording or download has a worker thread that
 * writes to the place the viewer chose ([RecStorage]); a downloads queue runs two at a time. A worker that is found missing (the app was killed part way) is
 * started again and carries on from the file it had.
 */
class RecService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val workers = ConcurrentHashMap<String, Thread>()
    private var lock: PowerManager.WakeLock? = null
    private var tickOn = false

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        channel(this)
        val n = note(this, "Starting…")
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTE_ID, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)   // no daily time limit, unlike data sync on Android 15
            else if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE_ID, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(NOTE_ID, n)
        } catch (_: Exception) { stopSelf(); return START_NOT_STICKY }
        if (i?.action == ACTION_RULES) checkRules()
        if (i?.action == RecJobs.ACTION_JOBS && jobsOn.compareAndSet(false, true)) { val ctx = applicationContext; Thread { try { RecJobs.pickup(ctx) } finally { RecJobs.arm(ctx); jobsOn.set(false) } }.start() }
        if (!tickOn) { tickOn = true; main.post(tick) }
        return START_STICKY
    }

    override fun onDestroy() { main.removeCallbacksAndMessages(null); tickOn = false; release(); super.onDestroy() }

    private val tick = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            var running = 0; var downloads = 0; var waiting = 0
            for (r in Recs.all()) {
                when {
                    r.state == Rec.SCHEDULED && r.stopMs <= now -> { r.state = Rec.FAILED; r.error = "Missed: the box was off or busy when it was due"; Recs.changed() }
                    r.state == Rec.SCHEDULED && r.startMs <= now -> if (RecJobs.mayStart(applicationContext, r)) launch(r)
                    r.state == Rec.QUEUED -> if (downloadsRunning() < MAX_DOWNLOADS && allowedNow()) launch(r) else waiting++
                    (r.state == Rec.RECORDING || r.state == Rec.DOWNLOADING) && !workers.containsKey(r.id) -> if (r.isRec && r.stopMs <= now) finishLeft(r) else launch(r)
                }
                if (workers.containsKey(r.id)) { if (r.isRec) running++ else downloads++ }
                if (r.state == Rec.SCHEDULED && r.startMs - now < 60_000L) waiting++
            }
            val busy = running + downloads
            if (busy > 0) hold() else release()
            if (rulesOn.get() || jobsOn.get()) waiting++
            if (busy == 0 && waiting == 0) { arm(this@RecService); stopSelf(); return }
            val text = listOfNotNull(if (running > 0) "Recording $running" else null, if (downloads > 0) "Downloading $downloads" else null, if (waiting > 0) "$waiting waiting" else null).joinToString("  ·  ")
            try { getSystemService(NotificationManager::class.java).notify(NOTE_ID, note(this@RecService, text.ifEmpty { "Waiting" })) } catch (_: Exception) { }
            main.postDelayed(this, 2_000L)
        }
    }

    private val rulesOn = java.util.concurrent.atomic.AtomicBoolean(false)
    /** The account's recording jobs are being fetched ([RecJobs.pickup]). */
    private val jobsOn = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Loads the guide and schedules what the series rules find in it (the app may be closed); gives up after a minute and a half. */
    private fun checkRules() {
        if (RecRules.all().isEmpty() || !rulesOn.compareAndSet(false, true)) return
        val ctx = applicationContext; val once = java.util.concurrent.atomic.AtomicBoolean(false)
        val finish = { if (once.compareAndSet(false, true)) { Thread { try { RecRules.scan(ctx) } finally { rulesOn.set(false) } }.start() } }
        main.postDelayed({ finish() }, 90_000L)
        LiveTv.load(ctx, false, { finish() }) { ok, _ -> if (!ok) finish() }
    }

    private fun downloadsRunning() = Recs.all().count { workers.containsKey(it.id) && !it.isRec }

    private fun allowedNow(): Boolean {
        if (!Recs.dlWifiOnly) return true
        val cm = getSystemService(ConnectivityManager::class.java); val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    @Suppress("DEPRECATION")
    private fun hold() {
        if (lock == null) lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mylists:rec").also { it.setReferenceCounted(false); it.acquire(12 * 3600_000L) }
    }
    private fun release() { try { lock?.takeIf { it.isHeld }?.release() } catch (_: Exception) { }; lock = null }

    /** A recording whose time ended while the app was not running: what it has is kept. */
    private fun finishLeft(r: Rec) {
        r.bytes = RecStorage.sizeOf(this, r)
        if (r.bytes > 0) { r.state = Rec.DONE } else { r.state = Rec.FAILED; r.error = "Nothing was recorded" }
        Recs.changed()
    }

    private fun launch(r: Rec) {
        val ctx = applicationContext
        val t = Thread({ work(ctx, r) }, "rec-" + r.id)
        if (workers.putIfAbsent(r.id, t) == null) t.start()
    }

    private fun work(c: Context, r: Rec) {
        try {
            if (r.isRec && AddonChannels.isAddress(r.source)) {   // an addon's game: its stream is looked up now, and again for a while if it is not up yet
                var pick: StreamItem? = null
                // The stream of a game that has not started is often not there yet: ask again every 20 seconds until the recording's time is over (not a fixed number of times),
                // and say so while waiting, so a recording that is still looking is not mistaken for one that never started.
                r.error = "Waiting for the stream to go up"; Recs.changed()
                while (pick == null && System.currentTimeMillis() < r.stopMs && r.id !in stopped && Recs.find(r.id) != null) {
                    val latch = java.util.concurrent.CountDownLatch(1)
                    try { AddonChannels.resolve(r.source) { pick = it; latch.countDown() } } catch (e: Exception) { Logs.d("rec: addon stream: $e"); latch.countDown() }
                    latch.await(45, java.util.concurrent.TimeUnit.SECONDS)
                    if (pick == null) Thread.sleep(20_000L)
                }
                r.error = ""
                val got = pick
                if (got == null) { fail(r, "The addon had no stream for this game"); return }
                r.source = got.url; r.headers = got.headers; Recs.changed()
            }
            val resume = r.location.isNotEmpty()
            r.state = if (r.isRec) Rec.RECORDING else Rec.DOWNLOADING; r.error = ""; Recs.changed()
            val sink = try { RecStorage.open(c, r, extFor(r), resume) } catch (e: Exception) { fail(r, "Cannot save there: " + (e.message ?: e.javaClass.simpleName)); return }
            var last = 0L
            val from = if (!r.isRec && resume) sink.written else 0L
            val err = RecEngine.run(r, sink, from, if (r.isRec) r.stopMs else Long.MAX_VALUE, { r.id in stopped || Recs.find(r.id) == null }) { bytes, total ->
                r.bytes = bytes; if (total > 0) r.total = total
                val now = System.currentTimeMillis(); if (now - last > 1_000L) { last = now; Recs.changed() }
            }
            r.bytes = sink.written
            sink.close()
            if (Recs.find(r.id) == null) { RecStorage.delete(c, r); return }   // deleted while it ran
            when {
                r.id in stopped -> if (r.isRec) { if (r.bytes > 0) r.state = Rec.DONE else { r.state = Rec.FAILED; r.error = "Stopped before anything was recorded" } } else { RecStorage.delete(c, r); Recs.remove(r.id); return }
                err != null -> { r.state = Rec.FAILED; r.error = err }
                r.bytes <= 0L -> { r.state = Rec.FAILED; r.error = if (r.isRec) "Nothing was recorded (the channel did not answer)" else "Nothing came through" }
                else -> { r.state = Rec.DONE; if (!r.isRec) r.total = r.bytes }
            }
            if (r.state == Rec.DONE && r.moveOf.isNotEmpty()) {   // a move: the copy is whole, so the original goes
                Recs.find(r.moveOf)?.let { o -> RecStorage.delete(c, o); Recs.remove(o.id) }
                r.moveOf = ""
            }
            Recs.changed()
        } catch (e: Throwable) { fail(r, e.message ?: e.javaClass.simpleName) }
        finally { workers.remove(r.id); stopped.remove(r.id); Recs.flush() }
    }

    private fun fail(r: Rec, why: String) { r.state = Rec.FAILED; r.error = why; Recs.changed(); workers.remove(r.id) }

    companion object {
        private const val NOTE_ID = 4310
        private const val CHANNEL = "recordings"
        const val ACTION_RULES = "tv.myliststv.launcher.RULES"
        private const val MAX_DOWNLOADS = 2
        /** Recordings and downloads the viewer asked to stop. */
        val stopped: MutableSet<String> = ConcurrentHashMap.newKeySet()

        private fun channel(c: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val nm = c.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(NotificationChannel(CHANNEL, "Recordings and downloads", NotificationManager.IMPORTANCE_LOW).apply { description = "Shown while something is recording or downloading." })
        }

        private fun note(c: Context, text: String): Notification {
            val tap = PendingIntent.getActivity(c, 0, c.packageManager.getLaunchIntentForPackage(c.packageName), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            @Suppress("DEPRECATION")
            val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, CHANNEL) else Notification.Builder(c)
            return b.setSmallIcon(R.drawable.ic_bell).setContentTitle("My Lists TV").setContentText(text).setContentIntent(tap).setOngoing(true).build()
        }

        /** The file's ending: what a link says it is, else .mkv; a recording is a transport stream. */
        fun extFor(r: Rec): String {
            if (r.isRec) return "ts"
            val path = r.source.substringBefore('?').lowercase()
            if (path.endsWith(".m3u8")) return "ts"
            val e = path.substringAfterLast('.', "")
            return if (e in setOf("mkv", "mp4", "m4v", "avi", "mov", "ts", "webm", "mpg", "mpeg", "wmv", "flv")) e else "mkv"
        }

        /** Sets the service going (it works out what to do), or does nothing when the system will not allow it right now. */
        fun kick(c: Context, rules: Boolean = false, jobs: Boolean = false) {
            try {
                val i = Intent(c.applicationContext, RecService::class.java).also { if (rules) it.action = ACTION_RULES; if (jobs) it.action = RecJobs.ACTION_JOBS }
                if (Build.VERSION.SDK_INT >= 26) c.applicationContext.startForegroundService(i) else c.applicationContext.startService(i)
            } catch (_: Exception) { }
        }

        /** The alarm for the next scheduled recording, set or cleared. */
        fun arm(c: Context) {
            val am = c.getSystemService(AlarmManager::class.java) ?: return
            val pi = PendingIntent.getBroadcast(c, 4311, Intent(c, RecReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val next = Recs.all().filter { it.state == Rec.SCHEDULED }.minOfOrNull { it.startMs }
            if (next == null) { am.cancel(pi); return }
            val at = maxOf(next, System.currentTimeMillis() + 1_000L)
            try {
                if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } catch (_: SecurityException) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) }
        }

        /** Looks at the guide for the series rules every few hours (set again after each look, at start-up and after a reboot). */
        fun armRules(c: Context) {
            val am = c.getSystemService(AlarmManager::class.java) ?: return
            val pi = PendingIntent.getBroadcast(c, 4312, Intent(c, RecReceiver::class.java).setAction(ACTION_RULES), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            if (RecRules.all().isEmpty()) { am.cancel(pi); return }
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 6 * 3600_000L, pi)
        }

        /** Puts a recording on the schedule (it starts by itself, even with the app closed). */
        fun schedule(c: Context, r: Rec) { Recs.add(r); Recs.flush(); arm(c); (c as? android.app.Activity)?.let { ExactAlarm.askOnce(it) }; if (r.startMs <= System.currentTimeMillis() + 5_000L) kick(c) }

        /** Puts a download in the queue. */
        fun enqueue(c: Context, r: Rec) { Recs.add(r); Recs.flush(); kick(c) }

        /** Ends a recording now (what is saved so far is kept) or cancels a download. */
        fun stop(c: Context, r: Rec) {
            if (r.waiting) { if (r.seriesId.isNotEmpty() && r.isRec) RecRules.skip(r.seriesId, r.progStartMs); Recs.remove(r.id); arm(c) } else { stopped += r.id; kick(c) }
        }

        /** Takes it off the list and deletes its file. */
        fun delete(c: Context, r: Rec) {
            if (r.seriesId.isNotEmpty() && r.state == Rec.SCHEDULED) RecRules.skip(r.seriesId, r.progStartMs)   // cancelled by the viewer: the rule does not put it back
            stopped += r.id; Recs.remove(r.id); Recs.flush(); arm(c)
            Thread { RecStorage.delete(c.applicationContext, r) }.start()
        }
    }
}

/** The alarm for a scheduled recording, and the box starting up: sets the service going so what is due begins and what was cut off carries on. */
class RecReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == RecJobs.ACTION_JOBS) { RecJobs.arm(c); RecService.kick(c, jobs = true); return }   // the service fetches them: a receiver has only seconds
        if (i.action == RecService.ACTION_RULES) { RecService.kick(c, rules = true); RecService.armRules(c); return }
        RecService.armRules(c); RecJobs.arm(c); RecListenService.ensure(c)
        val any = Recs.all().any { it.state == Rec.SCHEDULED || it.state == Rec.QUEUED || it.state == Rec.RECORDING || it.state == Rec.DOWNLOADING }
        if (any) RecService.kick(c) else RecService.arm(c)
    }
}
