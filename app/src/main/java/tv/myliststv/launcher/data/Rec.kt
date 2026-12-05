package tv.myliststv.launcher.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList

/**
 * One saved thing: a Live TV or Sports recording (kind "rec": a channel written to a file between two times) or a download (kind "dl": a movie, an episode, or a
 * copy of a recording that lives somewhere else). Both are a file in a place the viewer chose ([target]: this device, a USB drive or a network share), and both
 * are listed on the Media page. [startMs] and [stopMs] are when a recording really runs (the early start and late end are already in them); the show's own
 * times are in [progStartMs] and [progStopMs].
 */
class Rec(
    val id: String,
    val kind: String,
    var title: String,
    var sub: String = "",
    var poster: String? = null,
    /** What a download is of (the title's id and type), so its page can tell it is saved. */
    var metaId: String = "",
    var metaType: String = "",
    var videoId: String = "",
    /** The series rule that scheduled this recording (see [RecRules]), or empty. */
    var seriesId: String = "",
    /** What to read: a web link for a channel or a stream, or an smb:// address when this is a copy of a file on a share. */
    var source: String = "",
    var userAgent: String? = null,
    var headers: Map<String, String> = emptyMap(),
    /** Where it is saved: "device", "usb:<id>" or "smb:<share id>". */
    var target: String = DEVICE,
    /** The file: a full path on this device or a drive, or a path inside the share. Empty until the file is made. */
    var location: String = "",
    var startMs: Long = 0L,
    var stopMs: Long = 0L,
    var progStartMs: Long = 0L,
    var progStopMs: Long = 0L,
    var state: String = SCHEDULED,
    var bytes: Long = 0L,
    var total: Long = 0L,
    var error: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    /** A move in progress: the saved item this is a copy of, deleted when the copy is whole. */
    var moveOf: String = "",
    /** "rec" for a copy of a recording (it is filed and listed with the recordings). */
    var origin: String = "",
) {
    val recordingLike get() = isRec || origin == "rec"
    val isRec get() = kind == "rec"
    val live get() = state == RECORDING || state == DOWNLOADING
    val waiting get() = state == SCHEDULED || state == QUEUED
    val done get() = state == DONE

    fun json(): JSONObject = JSONObject().put("id", id).put("kind", kind).put("title", title).put("sub", sub).put("poster", poster ?: "").put("metaId", metaId).put("metaType", metaType).put("videoId", videoId).put("series", seriesId)
        .put("source", source).put("ua", userAgent ?: "").put("headers", JSONObject(headers)).put("target", target).put("location", location)
        .put("start", startMs).put("stop", stopMs).put("pstart", progStartMs).put("pstop", progStopMs).put("state", state).put("bytes", bytes).put("total", total).put("error", error).put("created", createdAt).put("moveOf", moveOf).put("origin", origin)

    companion object {
        const val DEVICE = "device"
        const val SCHEDULED = "SCHEDULED"; const val RECORDING = "RECORDING"; const val QUEUED = "QUEUED"; const val DOWNLOADING = "DOWNLOADING"
        const val DONE = "DONE"; const val FAILED = "FAILED"

        fun from(o: JSONObject): Rec? = try {
            val h = o.optJSONObject("headers")?.let { j -> j.keys().asSequence().associateWith { j.optString(it) } } ?: emptyMap()
            Rec(o.getString("id"), o.optString("kind", "dl"), o.optString("title"), o.optString("sub"), o.optString("poster").ifEmpty { null }, o.optString("metaId"), o.optString("metaType"), o.optString("videoId"), o.optString("series"),
                o.optString("source"), o.optString("ua").ifEmpty { null }, h, o.optString("target", DEVICE), o.optString("location"), o.optLong("start"), o.optLong("stop"), o.optLong("pstart"), o.optLong("pstop"),
                o.optString("state", FAILED), o.optLong("bytes"), o.optLong("total"), o.optString("error"), o.optLong("created", System.currentTimeMillis()), o.optString("moveOf"), o.optString("origin"))
        } catch (_: Exception) { null }
    }
}

/** The list of [Rec]s, kept on this device (not on the account: a file only exists where it was saved). Changes are told to the page that shows them. */
object Recs {
    private lateinit var sp: SharedPreferences
    private val list = CopyOnWriteArrayList<Rec>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    private var saving = false

    fun init(c: Context) {
        sp = c.getSharedPreferences("recs", Context.MODE_PRIVATE)
        list.clear(); sealed = HashMap()
        var plain = false
        try { val a = JSONArray(sp.getString("list", "[]")); for (i in 0 until a.length()) { val o = a.getJSONObject(i); plain = plain || !o.has("sec"); Rec.from(open(o))?.let { list += it } } } catch (_: Exception) { }
        if (plain && list.isNotEmpty()) flush()   // a list saved before the links were wrapped
    }

    /**
     * A recording's link and headers can carry a key (an IPTV login, a debrid token), so on disk they are one value wrapped by [Secure] ("sec"); the rest stays
     * readable. Each is wrapped once and remembered here, because the list is saved every second or so while a download runs.
     */
    private var sealed = HashMap<String, String>()

    private fun open(o: JSONObject): JSONObject {
        val sec = Secure.unwrap(o.optString("sec").ifEmpty { return o })?.let { JSONObject(it) } ?: return o   // the key is gone: the title stays, without its link
        return o.put("source", sec.optString("source")).put("headers", sec.optJSONObject("headers") ?: JSONObject())
    }

    fun all(): List<Rec> = list.toList()
    fun find(id: String): Rec? = list.firstOrNull { it.id == id }
    fun add(r: Rec) { list.removeAll { it.id == r.id }; list += r; changed() }
    fun remove(id: String) { list.removeAll { it.id == id }; changed() }

    /** Saves the list a moment after a change (a download reports every second; the disk is written once). */
    @Synchronized fun changed() {
        if (!saving) { saving = true; main.postDelayed({ flush() }, 800) }
        main.post { listeners.forEach { it() } }
    }

    @Synchronized fun flush() {
        saving = false
        if (!this::sp.isInitialized) return
        val a = JSONArray(); val keep = HashMap<String, String>()
        list.forEach { r ->
            val o = r.json()
            val plain = JSONObject().put("source", o.remove("source")).put("headers", o.remove("headers")).toString()
            a.put(o.put("sec", keep.getOrPut(plain) { sealed[plain] ?: Secure.wrap(plain) }))
        }
        sealed = keep
        sp.edit().putString("list", a.toString()).apply()
    }

    fun listen(l: () -> Unit) { listeners += l }
    fun unlisten(l: () -> Unit) { listeners -= l }

    /** Is this title (or episode: [videoId]) already downloaded, or being? */
    fun downloadOf(metaId: String, videoId: String): Rec? = list.firstOrNull { it.kind == "dl" && it.metaId == metaId && it.videoId == videoId && it.state != Rec.FAILED }

    // ---- Settings (this device only)

    private fun set(): SharedPreferences = sp
    /** Minutes to start recording before a show starts, and to keep going after it ends (shows run over, and the guide is not always right). */
    var preMin: Int get() = set().getInt("recPre", 2); set(v) { set().edit().putInt("recPre", v).apply() }
    var postMin: Int get() = set().getInt("recPost", 5); set(v) { set().edit().putInt("recPost", v).apply() }
    /** Sports start this many minutes early at least (pre-game and a late kick-off), and run this long after the usual length. */
    var sportsPreMin: Int get() = set().getInt("recSportsPre", 5); set(v) { set().edit().putInt("recSportsPre", v).apply() }
    var sportsPostMin: Int get() = set().getInt("recSportsPost", 30); set(v) { set().edit().putInt("recSportsPost", v).apply() }
    var recTarget: String get() = set().getString("recTarget", Rec.DEVICE) ?: Rec.DEVICE; set(v) { set().edit().putString("recTarget", v).apply() }
    var dlTarget: String get() = set().getString("dlTarget", Rec.DEVICE) ?: Rec.DEVICE; set(v) { set().edit().putString("dlTarget", v).apply() }
    /** The folder inside a place (this device, a drive or a share) that recordings and downloads go into; each place keeps its own. */
    /** A share that opens at a folder of its own (".../media/My Lists TV") gets plain Recordings and Downloads inside it, not another "MyListsTV" folder the viewer did not make. */
    private fun ownFolder(place: String) = place.startsWith("smb:") && SmbShares.all().any { "smb:" + it.id == place && it.startPath.trim('/', '\\').isNotEmpty() }
    fun recFolder(place: String): String = set().getString("recFolder:$place", null)?.takeIf { it.isNotBlank() } ?: if (ownFolder(place)) "Recordings" else "MyListsTV/Recordings"
    fun dlFolder(place: String): String = set().getString("dlFolder:$place", null)?.takeIf { it.isNotBlank() } ?: if (ownFolder(place)) "Downloads" else "MyListsTV/Downloads"
    fun setRecFolder(place: String, v: String) { set().edit().putString("recFolder:$place", v).apply() }
    fun setDlFolder(place: String, v: String) { set().edit().putString("dlFolder:$place", v).apply() }
    /** Local drives the owner switched off in Settings so they are not listed on Downloads (a share has its own switch). */
    var hiddenSources: Set<String> get() = set().getStringSet("hiddenSrc", emptySet()) ?: emptySet(); set(v) { set().edit().putStringSet("hiddenSrc", v).apply() }

    /** Download only over Wi-Fi or a cable. */
    var dlWifiOnly: Boolean get() = set().getBoolean("dlWifiOnly", false); set(v) { set().edit().putBoolean("dlWifiOnly", v).apply() }

    fun newId(prefix: String) = prefix + System.currentTimeMillis().toString(36) + (Math.random() * 1000).toInt().toString(36)
}
