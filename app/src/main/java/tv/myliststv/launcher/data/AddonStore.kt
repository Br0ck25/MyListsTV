package tv.myliststv.launcher.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** The user's installed addons, kept as a list of manifest URLs. Manifests themselves live in the HTTP cache. */
object AddonStore {
    /** The guest default: the public My Lists addon link, whose lists the owner chooses on mylistsaddon.com (admin: Default addon link). */
    const val DEFAULT_URL = "https://mylistsaddon.com/manifest.json"
    /** What the default was before it moved: a list saved with it is read as the new default. */
    private const val OLD_DEFAULT_URL = "https://mylistsaddon.com/nuvio-default/manifest.json"

    data class Saved(val url: String, val enabled: Boolean)

    private lateinit var sp: SharedPreferences
    @Volatile var loaded: List<Addon> = emptyList()
        private set
    /** Set when addons changed behind the home screen's back (a restored backup), so it reloads when it comes back. */
    @Volatile var needsRefresh = false

    fun init(c: Context) {
        sp = c.getSharedPreferences("addons", Context.MODE_PRIVATE)
        if (!sp.contains("list")) write(listOf(Saved(DEFAULT_URL, true))) else if (Secure.needsWrap(sp.getString("list", null))) write(saved())    // wraps an older plain list
    }

    /** Each profile has its own addon list; a new profile starts with just the default. */
    private fun listKey() = Profiles.key("list")
    fun forget(id: String) { sp.edit().remove(Profiles.key("list", id)).apply() }

    /**
     * True when profile [id]'s stored list is wrapped but cannot be opened (the Keystore lost its key). The list then reads as the default, and is never
     * overwritten or sent to the account, until a backup or the account brings it back ([restore]) or the viewer resets it.
     */
    fun locked(id: String = Profiles.activeId): Boolean = sp.getString(Profiles.key("list", id), null)?.let { !Secure.needsWrap(it) && it.isNotEmpty() && Secure.unwrap(it) == null } == true

    /** This profile's own stored list (a new profile starts with just the default). */
    fun ownSaved(id: String = Profiles.activeId): List<Saved> {
        // If a wrapped list cannot be opened (its key is gone), fall back to the default rather than show nothing.
        val raw = sp.getString(Profiles.key("list", id), null)?.let { Secure.unwrap(it) } ?: return listOf(Saved(DEFAULT_URL, true))
        return try {
            val a = JSONArray(raw)
            (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { Saved(it.optString("url").let { u -> if (u == OLD_DEFAULT_URL) DEFAULT_URL else u }, it.optBoolean("on", true)) } }
                .filter { it.url.isNotEmpty() }.distinctBy { it.url }
        } catch (_: Exception) { emptyList() }
    }

    /** The default and the profile's own sign-in link are its own even when it shares; everything else comes from the shared profile. */
    fun isBase(url: String) = url == DEFAULT_URL || url == Prefs.accountLink

    /** The addons in use. A profile that shares another's addons gets its own base entries plus the other profile's list (without that one's sign-in link). */
    fun saved(): List<Saved> {
        val src = Profiles.addonSource() ?: return ownSaved()
        val srcLink = Prefs.accountLinkOf(src)
        return ownSaved().filter { isBase(it.url) }.ifEmpty { listOf(Saved(DEFAULT_URL, true)) } + ownSaved(src).filter { it.url != DEFAULT_URL && it.url != srcLink }
    }

    fun sharing(): Boolean = Profiles.addonSource() != null

    /** The addons profile [id] is using, as [saved] works them out for the profile in use. */
    fun savedOf(id: String): List<Saved> {
        val src = Profiles.addonSource(id) ?: return ownSaved(id)
        val mine = Prefs.accountLinkOf(id); val srcLink = Prefs.accountLinkOf(src)
        return ownSaved(id).filter { it.url == DEFAULT_URL || it.url == mine }.ifEmpty { listOf(Saved(DEFAULT_URL, true)) } + ownSaved(src).filter { it.url != DEFAULT_URL && it.url != srcLink }
    }

    /** Stores [list] as profile [id]'s own addons (a copy made from another profile). */
    fun setFor(id: String, list: List<Saved>) {
        val a = JSONArray(); list.forEach { a.put(JSONObject().put("url", it.url).put("on", it.enabled)) }
        sp.edit().putString(Profiles.key("list", id), Secure.wrap(a.toString())).apply()
    }

    /** Stops sharing: the profile keeps a copy of what it was using. */
    fun stopSharing(id: String) { if (id == Profiles.activeId) write(saved(), force = true) ; Profiles.shareAddons(id, null) }

    private fun write(list: List<Saved>, force: Boolean = false, unlock: Boolean = false) {
        if (!unlock && locked()) return   // a list that cannot be opened is kept as it is, so a backup can still bring it back
        // A profile that shares addons cannot change the shared list; only its own base entries are stored.
        if (!force && sharing()) { storeOwn(list.filter { isBase(it.url) }); return }
        storeOwn(list)
    }

    private fun storeOwn(list: List<Saved>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("url", it.url).put("on", it.enabled)) }
        sp.edit().putString(listKey(), Secure.wrap(a.toString())).apply()
        SetupSync.changed(); ProfileCopy.changed(ProfileCopy.Part.ADDONS); AddonLink.changed()
    }

    /** Accepts stremio:// links and bare folders. Returns null if it cannot be an addon URL. */
    fun normalize(input: String): String? {
        var s = input.trim()
        if (s.isEmpty()) return null
        if (s.startsWith("stremio://")) s = "https://" + s.removePrefix("stremio://")
        if (!s.startsWith("http://") && !s.startsWith("https://")) return null
        if (!s.endsWith("/manifest.json")) s = s.trimEnd('/') + "/manifest.json"
        return s
    }

    /** A warning for a link that is not encrypted (http): a key in it can be read by anyone on the network. Null for https. */
    fun plainWarning(url: String): String? = if (url.startsWith("http://", true)) "This addon's link is not encrypted (http), so a key in it can be read on your network. Use its https link if it has one." else null

    fun restore(list: List<Saved>) { if (list.isNotEmpty()) write(list, unlock = true) }

    /** Back to just the default My Lists addon. */
    fun reset() { write(listOf(Saved(DEFAULT_URL, true)), unlock = true) }
    fun add(url: String) { val l = saved(); if (l.none { it.url == url }) write(l + Saved(url, true)) }
    fun remove(url: String) { write(saved().filter { it.url != url }) }
    fun setEnabled(url: String, on: Boolean) { write(saved().map { if (it.url == url) it.copy(enabled = on) else it }) }
    fun move(url: String, delta: Int) {
        val l = saved().toMutableList(); val i = l.indexOfFirst { it.url == url }
        val j = i + delta
        if (i < 0 || j < 0 || j >= l.size) return
        val x = l.removeAt(i); l.add(j, x); write(l)
    }

    /** Fetches every saved manifest (from cache first), then calls [cb] once on the main thread with those that loaded. */
    fun load(cb: (List<Addon>) -> Unit) {
        val list = saved()
        if (list.isEmpty()) { loaded = emptyList(); cb(emptyList()); return }
        val results = arrayOfNulls<Addon>(list.size)
        var pending = list.size
        list.forEachIndexed { idx, s ->
            var done = false
            Http.get(s.url, 5L * 60_000) { body, _, _ ->
                if (done) return@get
                done = true
                if (body != null) {
                    try { results[idx] = Addon(s.url, Json.parseManifest(body), s.enabled) } catch (_: Exception) {}
                }
                if (--pending == 0) {
                    loaded = results.filterNotNull()
                    cb(loaded)
                }
            }
        }
    }

    /** Fetches a manifest to check it before installing. */
    fun probe(url: String, cb: (Manifest?, String?) -> Unit) {
        Http.background {
            try {
                val m = Json.parseManifest(Http.fetchBlocking(url, 8000, 10000))
                if (m.resources.isEmpty() && m.catalogs.isEmpty()) Http.post { cb(null, "This is not an addon manifest.") }
                else Http.post { cb(m, null) }
            } catch (e: Exception) {
                Http.post { cb(null, "Could not load it: ${e.message ?: "unknown error"}") }
            }
        }
    }
}
