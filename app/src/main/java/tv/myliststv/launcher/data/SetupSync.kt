package tv.myliststv.launcher.data

import org.json.JSONArray
import org.json.JSONObject
import tv.myliststv.launcher.App

/**
 * Keeps a signed-in profile's stream addons, Live TV playlists and guides and Sports and Live TV settings ([PrefsSync]) on its account, so a new TV only needs the sign-in. The account's
 * own addon link (it holds this TV's pairing secret) and the default addon are not sent: each TV has its own. The server stores
 * the list encrypted at rest. Changes are pushed at once; the account is read when the launcher opens and after signing in.
 */
object SetupSync {
    private const val ORIGIN = "https://mylistsaddon.com"
    /** True while a pulled list is being applied, so applying it does not send it straight back. */
    @Volatile var applying = false

    private fun sp() = App.instance.getSharedPreferences("setupsync", android.content.Context.MODE_PRIVATE)
    private fun on() = Prefs.accountLink.isNotEmpty()
    private fun post(o: JSONObject): Pair<Int, String> = Http.send("POST", "$ORIGIN/api/nuvio-tv/setup", o.put("targetId", Pairing.targetOf(Prefs.accountLink)).toString())
    private fun isShared(url: String) = url != AddonStore.DEFAULT_URL && url != Prefs.accountLink

    /** Called when the addon list changes by the viewer's own doing. */
    fun changed() { if (!applying) push() }

    /**
     * What is sent: the profile's own addons (not the account link or the default), and its Live TV playlists and guides. The Live TV part is left out
     * until this profile has joined with the account (or has some of its own), so a box that has never set any cannot empty the account's.
     */
    internal fun payload(): JSONObject = JSONObject().put("action", "set")
        .put("addons", JSONArray().also { a -> AddonStore.ownSaved().filter { isShared(it.url) }.forEach { a.put(JSONObject().put("url", it.url).put("on", it.enabled)) } })
        .also { o -> if (Prefs.liveTouched || LiveTv.playlists().isNotEmpty() || LiveTv.epgs().isNotEmpty()) o.put("live", liveJson()) }
        .also { o -> if (PrefsSync.hasAny() || SettingsSync.hasAny() || sp().getBoolean(Profiles.key("prefsJoined"), false)) o.put("prefs", PrefsSync.toJson().also { p -> SettingsSync.toJson().let { s -> s.keys().forEach { k -> p.put(k, s.get(k)) } } }) }   // Sports and Live TV settings, and the look and choices (SettingsSync)

    private fun liveJson() = JSONObject()
        .put("playlists", JSONArray().also { a -> LiveTv.playlists().forEach { a.put(JSONObject().put("name", it.name).put("url", it.url)) } })
        .put("epgs", JSONArray(LiveTv.epgs()))

    /** A new pairing: forget the old marks so this box joins the account again (see [SyncJoin]). */
    private fun rejoin() { if (SyncJoin.repaired("setup")) sp().edit().remove(Profiles.key("dirty")).remove(Profiles.key("syncedAt")).remove(Profiles.key("prefsJoined")).apply() }

    fun push() {
        if (!on() || AddonStore.locked()) return   // a list this box cannot open must not replace the account's
        rejoin()
        val dirty = Profiles.key("dirty"); val at = Profiles.key("syncedAt")
        val body = payload()
        sp().edit().putBoolean(dirty, true).apply()
        Http.background {
            try {
                val (code, text) = post(body)
                if (code in 200..299) sp().edit().putLong(at, JSONObject(text).optLong("updatedAt")).putBoolean(dirty, false).apply()
            } catch (_: Exception) {}
        }
    }

    /** Brings the account's lists in. The first time the two are joined; after that the newer side wins. [changed] runs on the main thread if the local lists changed. */
    fun pull(changed: () -> Unit) {
        if (!on()) return
        rejoin()
        ShareSync.pull()   // the network shares and the recordings left for this TV
        if (sp().getBoolean(Profiles.key("dirty"), false)) { push(); return }
        Http.background {
            try {
                val (code, text) = post(JSONObject().put("action", "get"))
                if (code !in 200..299) return@background
                val o = JSONObject(text); o.optString("username").takeIf { it.isNotEmpty() }?.let { Prefs.accountName = it }; val at = o.optLong("updatedAt")
                val theirs = o.optJSONArray("addons") ?: JSONArray()
                val remoteAddons = (0 until theirs.length()).mapNotNull { theirs.optJSONObject(it) }.map { AddonStore.Saved(it.optString("url"), it.optBoolean("on", true)) }.filter { it.url.isNotEmpty() }
                // The account's Live TV lists (absent from an older server, which then leaves this profile's alone).
                val liveObj = o.optJSONObject("live")
                val remoteP = liveObj?.optJSONArray("playlists")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { LiveTv.Source(it.optString("name"), it.optString("url")) }.filter { it.url.isNotEmpty() } }
                val remoteE = liveObj?.optJSONArray("epgs")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() } }
                val first = sp().getLong(Profiles.key("syncedAt"), 0L) == 0L
                if (!first && at <= sp().getLong(Profiles.key("syncedAt"), 0L)) return@background
                val mineAddons = AddonStore.ownSaved()
                val base = mineAddons.filter { !isShared(it.url) }
                val addons = base + if (first) remoteAddons + mineAddons.filter { m -> isShared(m.url) && remoteAddons.none { it.url == m.url } } else remoteAddons
                applying = true
                try { AddonStore.restore(addons) } finally { applying = false }
                // The account's Sports and Live TV settings (absent from an older server). A box that has none takes the account's; one that has its own keeps them the first time and sends them.
                var prefsSent = false
                val remotePrefs = o.optJSONObject("prefs")
                if (remotePrefs != null && PrefsSync.has(remotePrefs) && (!first || !PrefsSync.hasAny())) PrefsSync.apply(remotePrefs)
                else if (first && PrefsSync.hasAny()) prefsSent = true
                if (remotePrefs != null) sp().edit().putBoolean(Profiles.key("prefsJoined"), true).apply()
                val settingsOnlyHere = remotePrefs != null && SettingsSync.apply(remotePrefs, keepMine = first)   // the look and choices: the account's where it has them; this box's own are sent
                var liveSent = false
                if (remoteP != null && remoteE != null) {
                    val mineP = LiveTv.playlists(); val mineE = LiveTv.epgs()
                    val newP = if (first) remoteP + mineP.filter { m -> remoteP.none { it.url == m.url } } else remoteP
                    val newE = if (first) remoteE + mineE.filter { it !in remoteE } else remoteE
                    if (newP != mineP || newE != mineE) LiveTv.restore(newP, newE) else Prefs.liveTouched = true
                    liveSent = first && (newP.size != remoteP.size || newE.size != remoteE.size)   // this box had some the account did not: send the joined lists
                }
                if ((first && (addons.size - base.size != remoteAddons.size || at == 0L || liveSent || prefsSent)) || settingsOnlyHere) push() else sp().edit().putLong(Profiles.key("syncedAt"), at).apply()
                Http.post(changed)
            } catch (_: Exception) {}
        }
    }
}
