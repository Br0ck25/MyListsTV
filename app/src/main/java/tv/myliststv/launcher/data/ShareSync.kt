package tv.myliststv.launcher.data

import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import tv.myliststv.launcher.App
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Keeps the network shares (address, folder, sign-in and password) on the viewer's My Lists account, so a share is set up once and every box (the TV, the
 * phone) has it. The server stores the list encrypted at rest, like the addon list ([SetupSync]); a password is never logged. A share is the same share on
 * every box when its host, port and name match ([key]); each box keeps its own id and its own "shown on Media" switch. Changes are pushed at once; the
 * account is read when the launcher opens. After the first join the account's list wins, so a share removed on one box goes from the others.
 */
object ShareSync {
    private const val ORIGIN = "https://mylistsaddon.com"
    /** True while the account's list is being applied, so applying it does not send it straight back. */
    @Volatile var applying = false

    private fun sp() = App.instance.getSharedPreferences("sharesync", Context.MODE_PRIVATE)
    private fun on() = Prefs.accountLink.isNotEmpty()

    /** This box's name for the account's lists of recordings ("Chromecast", "Pixel 8"). */
    val deviceName: String get() = (Build.MODEL ?: "").trim().take(60).ifEmpty { "Android" }

    /** Told apart from the other boxes of the account; made once. */
    val deviceId: String get() = sp().getString("deviceId", null) ?: ("d" + java.util.UUID.randomUUID().toString().replace("-", "").take(20)).also { sp().edit().putString("deviceId", it).apply() }

    /**
     * The same share on every box: host, port, name and the folder it opens at, not case. Two shares on one NAS that open at different folders (Movies and TV Shows
     * inside one "server" share) are two shares. A share that opens at its top has just host, port and name. The worker makes the same key.
     */
    fun key(s: SmbShare): String {
        val path = s.startPath.replace('\\', '/').split('/').filter { it.isNotEmpty() }.joinToString("/").lowercase()
        return "${s.host.lowercase()}:${s.port}/${s.share.lowercase()}${if (path.isEmpty()) "" else "/$path"}"
    }

    /** Forgets what this box last agreed with the account for its shares, so the next pull joins the two lists: both kept, and the joined list sent up. */
    fun joinAgain() { sp().edit().remove(Profiles.key("sharesDirty")).remove(Profiles.key("sharesAt")).apply() }

    /** One request to the account's recordings and shares routes, for a background thread. */
    internal fun post(path: String, o: JSONObject, readMs: Int = 20_000): Pair<Int, String> = Http.send("POST", "$ORIGIN/api/nuvio-tv/$path", o.put("targetId", Pairing.targetOf(Prefs.accountLink)).toString(), readMs = readMs)

    /** Can this box reach the share's computer right now? (A phone away from home cannot.) For a background thread. */
    fun reachable(s: SmbShare, ms: Int = 3_000): Boolean = try { Socket().use { it.connect(InetSocketAddress(s.host, s.port), ms); true } } catch (_: Exception) { false }

    internal fun toJson(l: List<SmbShare>): JSONArray = JSONArray().also { a -> l.forEach { s -> a.put(JSONObject().put("name", s.name).put("host", s.host).put("port", s.port).put("share", s.share).put("user", s.user).put("password", s.password).put("domain", s.domain).put("startPath", s.startPath)) } }

    /** The account's shares as this box's: a share it already has keeps its id and its "shown" switch. */
    internal fun fromJson(a: JSONArray?, mine: List<SmbShare>, stamp: Long): List<SmbShare> = (0 until (a?.length() ?: 0)).mapNotNull { a!!.optJSONObject(it) }.mapIndexedNotNull { i, o ->
        val host = o.optString("host"); val share = o.optString("share")
        if (host.isEmpty() || share.isEmpty()) return@mapIndexedNotNull null
        val s = SmbShare("s$stamp$i", o.optString("name").ifEmpty { "$share on $host" }, host, share, o.optString("user"), o.optString("password"), o.optString("domain"), o.optInt("port", 445).takeIf { it in 1..65535 } ?: 445, o.optString("startPath"))
        mine.firstOrNull { key(it) == key(s) }?.let { s.copy(id = it.id, shown = it.shown) } ?: s
    }

    /**
     * What this box should hold: the first time, the account's shares plus the ones only this box has (they are then sent up); after that, the account's.
     */
    internal fun merged(first: Boolean, remote: List<SmbShare>, mine: List<SmbShare>): List<SmbShare> =
        if (first) remote + mine.filter { m -> remote.none { key(it) == key(m) } } else remote

    /** Called when the shares change by the viewer's own doing. */
    fun changed() { if (!applying) push() }

    /** A new pairing: forget the old marks so this box joins the account again (see [SyncJoin]). */
    private fun rejoin() { if (SyncJoin.repaired("shares")) sp().edit().remove(Profiles.key("sharesDirty")).remove(Profiles.key("sharesAt")).apply() }

    fun push() {
        if (!on()) return
        rejoin()
        val dirty = Profiles.key("sharesDirty"); val at = Profiles.key("sharesAt")
        val body = JSONObject().put("action", "set").put("shares", toJson(SmbShares.all()))
        sp().edit().putBoolean(dirty, true).apply()
        Http.background {
            try {
                val (code, text) = post("shares", body)
                if (code in 200..299) sp().edit().putLong(at, JSONObject(text).optLong("updatedAt")).putBoolean(dirty, false).apply()
            } catch (_: Exception) {}
        }
    }

    /** Brings the account's shares in, then (on a TV) takes the recordings left for it. Runs on a background thread. [changed] runs on the main thread if the shares changed. */
    fun pull(changed: () -> Unit = {}) {
        if (!on()) return
        rejoin()
        if (sp().getBoolean(Profiles.key("sharesDirty"), false)) { push(); return }
        Http.background {
            try {
                val (code, text) = post("shares", JSONObject().put("action", "get"))
                if (code in 200..299) apply(JSONObject(text), changed)
            } catch (_: Exception) {}
            RecJobs.afterSync(App.instance)
        }
    }

    private fun apply(o: JSONObject, changed: () -> Unit) {
        val at = o.optLong("updatedAt"); val seen = sp().getLong(Profiles.key("sharesAt"), 0L)
        val first = seen == 0L
        if (!first && at <= seen) return
        val mine = SmbShares.all()
        val remote = fromJson(o.optJSONArray("shares"), mine, System.currentTimeMillis())
        val now = merged(first, remote, mine)
        applying = true
        try {
            now.filter { n -> mine.none { it == n } }.forEach { SmbShares.save(it) }
            mine.filter { m -> now.none { it.id == m.id } }.forEach { gone ->
                SmbShares.remove(gone.id)
                if (Recs.recTarget == "smb:" + gone.id) Recs.recTarget = Rec.DEVICE
                if (Recs.dlTarget == "smb:" + gone.id) Recs.dlTarget = Rec.DEVICE
            }
        } finally { applying = false }
        if (first && now.size != remote.size) push() else sp().edit().putLong(Profiles.key("sharesAt"), at).apply()   // this box had some the account did not: send the joined list
        if (now != mine) Http.post(changed)
    }
}
