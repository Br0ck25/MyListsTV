package tv.myliststv.launcher.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import tv.myliststv.launcher.App
import tv.myliststv.launcher.services.RecReceiver
import tv.myliststv.launcher.services.RecListenService
import tv.myliststv.launcher.services.RecService
import tv.myliststv.launcher.ui.Phone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Recording on a share from a box that cannot reach it. A phone away from home that is told to record to the home NAS leaves the recording on the viewer's
 * My Lists account instead ([send]); a TV that can reach the share takes it ([pickup], when it opens and every few minutes by an alarm), schedules it like any
 * recording of its own, and reports how it goes ([install]); the phone sees that ([refresh]) and can cancel it ([cancel]).
 *
 * The stream link can carry an IPTV key, so the server keeps the job encrypted at rest and never sends the link back to the phone. With [fallback] on, the
 * phone also schedules the recording on itself and, when it is due, drops it if the TV has the job or goes ahead if nobody took it ([mayStart]).
 */
object RecJobs {
    const val ACTION_JOBS = "tv.myliststv.launcher.JOBS"
    private const val POLL_MS = 10 * 60_000L
    /** Ids of the recordings made from a job (on the TV) and of the phone's own backup copies. */
    private const val JOB = "job-"
    private const val BACKUP = "fb-"

    private fun sp() = App.instance.getSharedPreferences("sharesync", Context.MODE_PRIVATE)

    /** Record on this box too when the TV has not taken the recording by the time it is due. */
    var fallback: Boolean get() = sp().getBoolean("jobFallback", false); set(v) { sp().edit().putBoolean("jobFallback", v).apply() }

    /** A recording left on the account by this box, and how it is going. */
    class Sent(val id: String, val title: String, val startMs: Long, val stopMs: Long, val state: String, val byName: String, val error: String)

    // ------------------------------------------------------------------ pure parts

    /** A TV that has said it can record onto a share, as the account lists it. */
    class Tv(val id: String, val name: String)

    /** The TVs in the account's answer that can reach the share with [shareKey], by name. Pure. */
    internal fun tvsFrom(o: JSONObject?, shareKey: String): List<Tv> {
        val a = o?.optJSONArray("recorders") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { t ->
            val k = t.optJSONArray("keys"); k != null && (0 until k.length()).any { k.optString(it) == shareKey }
        }.map { Tv(it.optString("id"), it.optString("name").ifEmpty { "A TV" }) }.filter { it.id.isNotEmpty() }.sortedBy { it.name.lowercase() }
    }

    /** The TVs that can record onto [share] (an empty list when the account cannot say, or none has checked in), on the main thread. */
    fun tvsFor(share: SmbShare, done: (List<Tv>) -> Unit) = Http.background {
        val tvs = try { val (code, o) = rec(JSONObject().put("action", "recorders")); if (code in 200..299) tvsFrom(o, ShareSync.key(share)) else emptyList() } catch (_: Exception) { emptyList() }
        Http.post { done(tvs) }
    }

    internal fun jobJson(r: Rec, id: String, shareKey: String, deviceId: String, deviceName: String, forDevice: String = ""): JSONObject = JSONObject().put("id", id).put("title", r.title).put("sub", r.sub).put("poster", r.poster ?: "")
        .put("source", r.source).put("ua", r.userAgent ?: "").put("headers", JSONObject(r.headers)).put("shareKey", shareKey).put("startMs", r.startMs).put("stopMs", r.stopMs)
        .put("progStartMs", r.progStartMs).put("progStopMs", r.progStopMs).put("deviceId", deviceId).put("deviceName", deviceName).also { if (forDevice.isNotEmpty()) it.put("forDevice", forDevice) }

    /** The recording a TV makes of a job it took, onto its own copy of the share. */
    internal fun recOf(o: JSONObject, localShareId: String): Rec? {
        if (!Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(o.optString("source"))) return null   // a job records from the web, never copies a file off this box
        val h = o.optJSONObject("headers")?.let { j -> j.keys().asSequence().associateWith { j.optString(it) } } ?: emptyMap()
        return Rec(JOB + o.optString("id"), "rec", o.optString("title"), o.optString("sub"), o.optString("poster").ifEmpty { null }, source = o.optString("source"), userAgent = o.optString("ua").ifEmpty { null }, headers = h,
            target = "smb:$localShareId", startMs = o.optLong("startMs"), stopMs = o.optLong("stopMs"), progStartMs = o.optLong("progStartMs"), progStopMs = o.optLong("progStopMs"), state = Rec.SCHEDULED)
    }

    /** The state the account is told for a recording made from a job, or null while it has nothing new to say. */
    internal fun stateOf(r: Rec): String? = when (r.state) { Rec.RECORDING -> "RECORDING"; Rec.DONE -> "DONE"; Rec.FAILED -> "FAILED"; else -> null }

    /** The phone's own copy of a recording, saved on this box. */
    internal fun backupOf(r: Rec, jobId: String) = Rec(BACKUP + jobId, "rec", r.title, r.sub, r.poster, source = r.source, userAgent = r.userAgent, headers = r.headers, target = Rec.DEVICE,
        startMs = r.startMs, stopMs = r.stopMs, progStartMs = r.progStartMs, progStopMs = r.progStopMs, state = Rec.SCHEDULED)

    private fun errorOf(code: Int, text: String) = (try { JSONObject(text).optString("error") } catch (_: Exception) { "" }).ifEmpty { "My Lists answered HTTP $code" }

    private fun rec(body: JSONObject): Pair<Int, JSONObject?> {
        val (code, text) = ShareSync.post("rec-jobs", body)
        return code to (try { JSONObject(text) } catch (_: Exception) { null })
    }

    // ------------------------------------------------------------------ the box that cannot reach the share

    /** Can a recording be left on the account? (Signed in.) */
    fun canSend() = Prefs.accountLink.isNotEmpty()

    /** Leaves [r] on the account for a box that can reach [share] ([forDevice] is the one TV to take it, or empty for any). [done] gets null on success, else why not, on the main thread. */
    fun send(c: Context, r: Rec, share: SmbShare, forDevice: String = "", done: (String?) -> Unit) {
        val id = Recs.newId("j")
        Http.background {
            val err = try {
                val (code, o) = rec(JSONObject().put("action", "add").put("job", jobJson(r, id, ShareSync.key(share), ShareSync.deviceId, ShareSync.deviceName, forDevice)))
                if (code in 200..299 && o?.optBoolean("ok") == true) null else errorOf(code, o?.toString() ?: "")
            } catch (e: Exception) { e.message ?: "No connection" }
            if (err == null) {
                if (fallback) RecService.schedule(c.applicationContext, backupOf(r, id))
                refreshNow()
            }
            Http.post { done(err) }
        }
    }

    /** The recordings this box left on the account, as last seen. */
    fun sent(): List<Sent> = try {
        val a = JSONArray(sp().getString("sent", "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map { Sent(it.optString("id"), it.optString("title"), it.optLong("startMs"), it.optLong("stopMs"), it.optString("state"), it.optString("byName"), it.optString("error")) }
    } catch (_: Exception) { emptyList() }

    private fun refreshNow() {
        try {
            val (code, o) = rec(JSONObject().put("action", "list"))
            val a = o?.optJSONArray("jobs") ?: return
            if (code !in 200..299) return
            val mine = JSONArray(); val me = ShareSync.deviceId
            for (i in 0 until a.length()) a.optJSONObject(i)?.takeIf { it.optString("from") == me }?.let { mine.put(it) }
            sp().edit().putString("sent", mine.toString()).apply()
        } catch (_: Exception) { }
    }

    /** Asks [deviceId] (a TV of the account) to stop or drop the recording [recId] it set up itself. [done] runs on the main thread with an error, or null. */
    fun stopOn(deviceId: String, recId: String, done: (String?) -> Unit) = Http.background {
        val err = try { val (code, o) = rec(JSONObject().put("action", "stop-local").put("deviceId", deviceId).put("recId", recId)); if (code in 200..299) null else errorOf(code, o?.toString() ?: "") } catch (e: Exception) { e.message ?: "No connection" }
        Http.post { done(err) }
    }

    /** Asks the account how the recordings left by this box are going. [done] runs on the main thread. */
    fun refresh(done: () -> Unit) { if (!Prefs.accountLink.isNotEmpty()) { done(); return }; Http.background { refreshNow(); Http.post(done) } }

    /** Cancels a recording left on the account (at once if nobody took it; the TV that has it stops it) and the phone's own copy. */
    fun cancel(c: Context, id: String, done: (String?) -> Unit) = Http.background {
        val err = try { val (code, o) = rec(JSONObject().put("action", "cancel").put("id", id)); if (code in 200..299) null else errorOf(code, o?.toString() ?: "") } catch (e: Exception) { e.message ?: "No connection" }
        if (err == null) { Recs.remove(BACKUP + id); RecService.arm(c.applicationContext); refreshNow() }
        Http.post { done(err) }
    }

    private val verdicts = ConcurrentHashMap<String, Boolean>()
    private val checking = ConcurrentHashMap.newKeySet<String>()

    /**
     * Called when a recording is due. True for every recording but the phone's own copy of a recording left on the account; that one waits for the account's
     * answer: it goes ahead if nobody took the job (the job is cancelled so nobody will), and is dropped if the TV has it. No answer at all (no connection) goes ahead.
     */
    fun mayStart(c: Context, r: Rec): Boolean {
        if (!r.id.startsWith(BACKUP)) return true
        verdicts[r.id]?.let { return it }
        if (checking.add(r.id)) Http.background {
            val go = try {
                val (code, o) = rec(JSONObject().put("action", "cancel").put("id", r.id.removePrefix(BACKUP)))
                !(code in 200..299 && o?.optString("state") != "CANCELLED")
            } catch (_: Exception) { true }
            if (go) verdicts[r.id] = true else { Recs.remove(r.id); RecService.arm(c.applicationContext) }
            checking.remove(r.id)
        }
        return false
    }

    // ------------------------------------------------------------------ the box that can

    /** A TV (not a phone) that is signed in listens to the account: it takes the recordings left for the shares it holds, and stops one the phone asks it to stop. */
    fun isRecorder(c: Context) = !Phone.isPhone(c) && Prefs.accountLink.isNotEmpty()

    private val picking = AtomicBoolean(false)

    /** Takes the recordings left for the shares this box can reach, and stops the ones the phone cancelled. For a background thread. */
    fun pickup(c: Context) {
        if (!isRecorder(c) || !picking.compareAndSet(false, true)) return
        try {
            val reach = SmbShares.all().filter { ShareSync.reachable(it) }
            val body = JSONObject().put("action", "claim").put("deviceId", ShareSync.deviceId).put("deviceName", ShareSync.deviceName).put("shareKeys", JSONArray(reach.map { ShareSync.key(it) }))
            val (code, o) = rec(body)
            if (code !in 200..299 || o == null) return
            val jobs = o.optJSONArray("jobs") ?: JSONArray()
            for (i in 0 until jobs.length()) {
                val j = jobs.optJSONObject(i) ?: continue
                val share = reach.firstOrNull { ShareSync.key(it) == j.optString("shareKey") } ?: continue
                if (Recs.find(JOB + j.optString("id")) == null) recOf(j, share.id)?.let { RecService.schedule(c.applicationContext, it) }
                reportState(j.optString("id"), "SCHEDULED", "")
            }
            val now = o.optJSONArray("stopLocal") ?: JSONArray()
            for (i in 0 until now.length()) Recs.find(now.optString(i))?.let { if (it.live || it.waiting) RecService.stop(c.applicationContext, it) }   // a recording this TV made itself, stopped from the phone
            val stop = o.optJSONArray("cancel") ?: JSONArray()
            for (i in 0 until stop.length()) {
                val id = stop.optString(i)
                Recs.find(JOB + id)?.let { if (it.live || it.waiting) RecService.stop(c.applicationContext, it) }
                reportState(id, "CANCELLED", "")
            }
        } catch (_: Exception) {
        } finally { picking.set(false) }
    }

    private val told = ConcurrentHashMap<String, String>()
    private val watching = ConcurrentHashMap.newKeySet<String>()

    private fun reportState(jobId: String, state: String, error: String, bytes: Long = 0L) = Http.background {
        try {
            val (code, _) = rec(JSONObject().put("action", "report").put("id", jobId).put("deviceId", ShareSync.deviceId).put("state", state).put("error", error).put("bytes", bytes))
            if (code in 200..299) told[jobId] = state
        } catch (_: Exception) { }
    }

    /** Tells the account when a recording made from a job starts, ends or fails, and when it is taken off the list here. Set up once, at start-up. */
    fun install() {
        Recs.listen {
            val now = Recs.all().filter { it.id.startsWith(JOB) }
            for (r in now) {
                val id = r.id.removePrefix(JOB); val st = stateOf(r)
                if (st == null) { watching += r.id; continue }
                if (told[id] != st) reportState(id, st, if (st == "FAILED") r.error else "", r.bytes)
                if (st != "RECORDING") watching -= r.id else watching += r.id
            }
            watching.filter { w -> now.none { it.id == w } }.forEach { gone -> watching -= gone; if (told[gone.removePrefix(JOB)] != "CANCELLED") reportState(gone.removePrefix(JOB), "CANCELLED", "") }
        }
    }

    /** After the account has been read: set the alarm that looks for recordings, and look now. For a background thread. */
    fun afterSync(c: Context) { arm(c); pickup(c); RecListenService.ensure(c) }

    /** The alarm that looks for recordings left for this TV every few minutes (the box is woken for it), set or cleared. */
    fun arm(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(c, 4313, Intent(c, RecReceiver::class.java).setAction(ACTION_JOBS), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (!isRecorder(c)) { am.cancel(pi); return }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + POLL_MS, pi)
    }
}
