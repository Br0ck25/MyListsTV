package tv.myliststv.launcher.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import tv.myliststv.launcher.App

/**
 * What each box of the viewer's account has scheduled, is recording or has just finished, so the phone can say what the TV is doing (and the other way round):
 * a recording set up on the TV and forgotten about shows on the phone's Media page. Only titles, times and where it is saved are shared, never the stream link.
 * Each box tells the account its own list after any change ([install]); the Media page reads the other boxes' lists ([fetch]).
 */
object RecStatus {
    private const val ORIGIN = "https://mylistsaddon.com"
    private const val DAY = 24 * 3600_000L

    /** One recording of another box. */
    class Item(val id: String, val title: String, val sub: String, val poster: String?, val state: String, val startMs: Long, val stopMs: Long, val where: String, val error: String)
    class Other(val id: String, val name: String, val items: List<Item>)

    private fun sp() = App.instance.getSharedPreferences("recstatus", Context.MODE_PRIVATE)

    // ------------------------------------------------------------------ pure parts

    /** What this box tells the account: its recordings that are waiting, going, or ended in the last day. Downloads are not recordings and stay out. */
    internal fun itemsOf(recs: List<Rec>, now: Long, whereOf: (Rec) -> String): JSONArray = JSONArray().also { a ->
        recs.filter { it.isRec && (it.state == Rec.SCHEDULED || it.state == Rec.RECORDING || ((it.state == Rec.DONE || it.state == Rec.FAILED) && now - maxOf(it.stopMs, it.createdAt) < DAY)) }
            .sortedBy { it.startMs }.take(40).forEach { r ->
                a.put(JSONObject().put("id", r.id).put("title", r.title).put("sub", r.sub).put("poster", r.poster ?: "").put("state", r.state)
                    .put("startMs", r.startMs).put("stopMs", r.stopMs).put("where", whereOf(r)).put("error", if (r.state == Rec.FAILED) r.error.take(150) else ""))
            }
    }

    /** The other boxes in the account's answer, with the recordings still worth showing: not ended more than a day ago. */
    internal fun othersFrom(o: JSONObject?, ownId: String, now: Long): List<Other> {
        val a = o?.optJSONArray("devices") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optString("id") != ownId }.mapNotNull { d ->
            val items = d.optJSONArray("items") ?: return@mapNotNull null
            val list = (0 until items.length()).mapNotNull { items.optJSONObject(it) }.map { i ->
                Item(i.optString("id"), i.optString("title"), i.optString("sub"), i.optString("poster").ifEmpty { null }, i.optString("state"), i.optLong("startMs"), i.optLong("stopMs"), i.optString("where"), i.optString("error"))
            }.filter { it.id.isNotEmpty() && (it.state == Rec.SCHEDULED || it.state == Rec.RECORDING || now - it.stopMs < DAY) }
                .filter { !(it.state == Rec.SCHEDULED && it.stopMs in 1 until now) }   // a recording that never started and is long past is not "scheduled"
            if (list.isEmpty()) null else Other(d.optString("id"), d.optString("name").ifEmpty { "Another device" }, list)
        }
    }

    // ------------------------------------------------------------------ this box tells the account

    private var seq = 0
    private val mainHandler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

    private fun whereOf(r: Rec): String = try { RecStorage.choices(App.instance).firstOrNull { it.id == r.target }?.label } catch (_: Throwable) { null } ?: if (r.target.startsWith("smb:")) "Network share" else if (r.target.startsWith("usb:")) "USB drive" else "This device"

    /** Tells the account this box's list now (only when it differs from what it last said). For a background thread. */
    fun publish(force: Boolean = false) {
        if (Prefs.accountLink.isEmpty()) return
        val items = itemsOf(Recs.all(), System.currentTimeMillis(), ::whereOf)
        val sig = (0 until items.length()).joinToString("|") { i -> items.getJSONObject(i).let { it.optString("id") + it.optString("state") + it.optLong("startMs") + it.optLong("stopMs") + it.optString("title") } }
        val key = Profiles.key("sig")
        if (!force && sig == sp().getString(key, null)) return
        try {
            val body = JSONObject().put("action", "status-put").put("deviceId", ShareSync.deviceId).put("deviceName", ShareSync.deviceName).put("items", items)
            val (code, _) = ShareSync.post("rec-jobs", body)
            if (code in 200..299) sp().edit().putString(key, sig).apply()
        } catch (_: Exception) {}
    }

    /** Tells the account after every change to the recordings, a few seconds later so a burst is one message. Set up once, at start-up. */
    fun install() {
        Recs.listen { val mine = ++seq; mainHandler.postDelayed({ if (mine == seq) Http.background { publish() } }, 4_000L) }
    }

    // ------------------------------------------------------------------ the other boxes

    @Volatile private var last: List<Other> = emptyList()
    fun others(): List<Other> = last

    /** Asks the account what the other boxes have. [done] runs on the main thread with them (the last known when the account cannot be reached). */
    fun fetch(done: (List<Other>) -> Unit) {
        if (Prefs.accountLink.isEmpty()) { last = emptyList(); done(last); return }
        Http.background {
            try {
                val (code, text) = ShareSync.post("rec-jobs", JSONObject().put("action", "status-get"))
                if (code in 200..299) last = othersFrom(JSONObject(text), ShareSync.deviceId, System.currentTimeMillis())
            } catch (_: Exception) {}
            Http.post { done(last) }
        }
    }
}
