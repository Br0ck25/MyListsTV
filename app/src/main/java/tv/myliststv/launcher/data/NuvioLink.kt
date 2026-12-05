package tv.myliststv.launcher.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import tv.myliststv.launcher.App

/**
 * What a Nuvio account keeps besides add-ons, library and watching, kept in step with this box the way the Nuvio apps do it: the Home rows (their order and which
 * are off), the collections, and the player settings the two apps share (subtitle language, skip intro, play the next episode, try another source when one fails).
 * Home rows and settings go both ways ([ThreeWay]); everything else in a Nuvio record (its other settings, rows this box has no add-on for) is sent back untouched,
 * because Nuvio's own call replaces the whole record. Collections are read from the account; they can only be made on Nuvio or on the website.
 */
object NuvioLink {
    private const val PLATFORM_HOME = "home_catalog_shared"
    private const val PLATFORM_SETTINGS = "tv"
    private const val DEBOUNCE_MS = 2_000L
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    @Volatile private var applying = false

    private fun sp(): SharedPreferences = App.instance.getSharedPreferences("nuviolink", Context.MODE_PRIVATE)
    private fun mark(name: String) = Profiles.key("synced_$name")

    // ------------------------------------------------------------------ pure parts

    /** A row of the account's Home setup: a catalog (add-on id, type, catalog id) or a collection (its id). */
    class Row(val addon: String, val type: String, val catalog: String, val enabled: Boolean, val order: Int, val collection: String, val raw: JSONObject)

    internal fun rowsOf(settings: JSONObject?): List<Row> {
        val a = settings?.optJSONArray("items") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { o ->
            Row(o.optString("addon_id"), o.optString("type"), o.optString("catalog_id"), o.optBoolean("enabled", true), o.optInt("order"), if (o.optBoolean("is_collection")) o.optString("collection_id") else "", o)
        }.sortedBy { it.order }
    }

    internal fun catalogKey(addon: String, type: String, catalog: String) = "$addon|$type|$catalog"

    /** The row's title on this box, or null when this box has no such catalog or collection. */
    internal fun titleOf(r: Row, catalogs: Map<String, String>, collections: Map<String, String>): String? =
        if (r.collection.isNotEmpty()) collections[r.collection] else catalogs[catalogKey(r.addon, r.type, r.catalog)]

    /** The two strings compared with the account: the rows (order) and the rows that are off (hidden, sorted). */
    internal fun homeValues(order: List<String>, hidden: Collection<String>) = mapOf("order" to order.joinToString("\n"), "hidden" to hidden.sorted().joinToString("\n"))

    private fun lines(s: String?) = s?.split('\n')?.filter { it.isNotEmpty() } ?: emptyList()

    /**
     * This box's [homeOrder] with the rows in [known] (the catalogs and collections it has) put in the account's order: each of their places is filled in turn, and
     * any left over go on the end. Titles that are not Nuvio rows (Your Apps, Continue Watching) keep their places.
     */
    internal fun reorder(homeOrder: List<String>, remote: List<String>, known: Set<String>): List<String> {
        val queue = ArrayDeque(remote.filter { it in known })
        val out = ArrayList<String>()
        for (t in homeOrder) if (t in known) { queue.removeFirstOrNull()?.let { out += it } } else out += t
        out += queue
        return out.distinct()
    }

    /** The rows to send: this box's, in [order] with [hidden] off, then the account's rows this box cannot show, as they were. */
    internal fun homeItems(order: List<String>, hidden: Set<String>, catalogs: Map<String, String>, collections: Map<String, String>, remote: List<Row>): JSONArray {
        val byTitle = HashMap<String, JSONObject>()
        val titleToKey = catalogs.entries.associate { it.value to it.key }
        val titleToCollection = collections.entries.associate { it.value to it.key }
        val items = JSONArray(); var n = 0
        for (t in order) {
            val prior = remote.firstOrNull { titleOf(it, catalogs, collections) == t }?.raw
            val o = JSONObject(prior?.toString() ?: "{}")
            titleToCollection[t]?.let { id -> o.put("addon_id", "").put("type", "").put("catalog_id", "").put("is_collection", true).put("collection_id", id) }
                ?: titleToKey[t]?.let { k -> val p = k.split('|'); o.put("addon_id", p[0]).put("type", p[1]).put("catalog_id", p[2]).put("is_collection", false).put("collection_id", "") }
                ?: continue
            o.put("enabled", t !in hidden).put("order", n++)
            if (!o.has("custom_title")) o.put("custom_title", "")
            byTitle[t] = o; items.put(o)
        }
        for (r in remote) if (titleOf(r, catalogs, collections) == null) items.put(JSONObject(r.raw.toString()).put("order", n++))
        return items
    }

    /** What this box can use of the account's player settings, as our names and text values. */
    internal val settingMap = listOf(
        Triple("subLang", "subtitle_preferred_language", 's'), Triple("skipIntro", "skip_intro_enabled", 'b'), Triple("autoNext", "stream_auto_play_next_episode_enabled", 'b'),
        Triple("fallbackOn", "stream_auto_play_fallback_on_failure", 'b'), Triple("fallbackTries", "stream_auto_play_fallback_max_sources", 'n'),
        Triple("startupTimeout", "stream_auto_play_fallback_startup_timeout_seconds", 'n'),
    )

    internal fun encodeSetting(kind: Char, v: String): JSONObject = when (kind) {
        'b' -> JSONObject().put("type", "boolean").put("value", v == "true")
        'n' -> JSONObject().put("type", "int").put("value", v.toIntOrNull() ?: 0)
        else -> JSONObject().put("type", "string").put("value", v)
    }

    // ------------------------------------------------------------------ one sync

    /** Brings the account's Home rows, player settings and collections in and sends what this box changed. For a background thread. */
    fun sync(p: Int): Boolean {
        val a = try { collections(p) } catch (_: Exception) { false }
        val b = try { home(p) } catch (_: Exception) { false }
        val c = try { settings(p) } catch (_: Exception) { false }
        return a || b || c
    }

    private fun loadMarks(name: String): Map<String, String>? = try {
        sp().getString(mark(name), null)?.let { JSONObject(it) }?.let { o -> o.keys().asSequence().associateWith { o.getString(it) } }
    } catch (_: Exception) { null }

    private fun saveMarks(name: String, m: Map<String, String>) { sp().edit().putString(mark(name), JSONObject(m).toString()).apply() }

    /** Forgets what was agreed (a sign-out or another profile), so the next sync is a first join. */
    fun forget() { sp().edit().remove(mark("home")).remove(mark("settings")).remove(mark("collections")).apply() }

    private fun home(p: Int): Boolean {
        val catalogs = Catalogs.browseRows(null, 400).associate { (a, c) -> catalogKey(a.manifest.id, c.type, c.id) to Catalogs.rowTitle(c) }
        if (catalogs.isEmpty()) return false
        val cols = Collections.knownIds
        val known = (catalogs.values + cols.values).toSet()
        val settings = NuvioApi.homeSettings(p)
        val remoteRows = rowsOf(settings)
        val remote = if (settings == null || remoteRows.isEmpty()) emptyMap() else {
            val titles = remoteRows.mapNotNull { r -> titleOf(r, catalogs, cols)?.let { it to r.enabled } }
            homeValues(titles.map { it.first }, titles.filter { !it.second }.map { it.first })
        }
        val order = known.sortedBy { Prefs.homeRank(it) }
        val local = homeValues(order, Prefs.homeHidden.filter { it in known })
        val r = ThreeWay.resolve(loadMarks("home"), remote, local)
        r.local["order"]?.let { v ->
            applying = true
            try { Prefs.homeOrder = reorder(Prefs.homeOrder, lines(v), known) } finally { applying = false }
        }
        r.local["hidden"]?.let { v ->
            val mentioned = if (remote.isEmpty()) known else remoteRows.mapNotNull { titleOf(it, catalogs, cols) }.toSet()
            applying = true
            try { Prefs.homeHidden = (Prefs.homeHidden.filter { it !in mentioned } + lines(v)).distinct() } finally { applying = false }
        }
        if (r.remote.isNotEmpty()) {
            val finalOrder = lines(r.next["order"]).ifEmpty { order }
            val body = JSONObject(settings?.toString() ?: "{}").put("items", homeItems(finalOrder, lines(r.next["hidden"]).toSet(), catalogs, cols, remoteRows))
            NuvioApi.pushHome(p, body)
        }
        saveMarks("home", r.next)
        return r.local.isNotEmpty()
    }

    private fun settings(p: Int): Boolean {
        val blob = NuvioApi.profileSettings(p)
        val features = blob?.optJSONObject("features")
        val player = features?.optJSONObject("player_settings")
        val ours = SettingsSync.toJson()
        val remote = HashMap<String, String>(); val local = HashMap<String, String>()
        for ((name, nuvio, _) in settingMap) {
            player?.optJSONObject(nuvio)?.opt("value")?.let { remote[name] = it.toString() }
            if (ours.has(name)) local[name] = ours.get(name).toString()
        }
        val r = ThreeWay.resolve(loadMarks("settings"), remote, local)
        if (r.local.isNotEmpty()) {
            val o = JSONObject()
            for ((name, _, kind) in settingMap) {
                val v = r.local[name] ?: continue
                when (kind) { 'b' -> o.put(name, v == "true"); 'n' -> v.toIntOrNull()?.let { o.put(name, it) }; else -> o.put(name, v) }
            }
            applying = true
            try { SettingsSync.apply(o, false) } finally { applying = false }
        }
        if (r.remote.isNotEmpty() && blob != null) {
            val body = JSONObject(blob.toString())
            val f = body.optJSONObject("features") ?: JSONObject().also { body.put("features", it) }
            val pl = f.optJSONObject("player_settings") ?: JSONObject().also { f.put("player_settings", it) }
            for ((name, nuvio, kind) in settingMap) r.remote[name]?.let { pl.put(nuvio, encodeSetting(kind, it)) }
            if (!body.has("version")) body.put("version", 1)
            NuvioApi.pushProfileSettings(p, body)
        }
        saveMarks("settings", r.next)
        return r.local.isNotEmpty()
    }

    // ------------------------------------------------------------------ collections

    /** The account's collections, as the website's addon-shaped list [Collections.parse] reads, or empty. */
    fun collections(): List<Collections.Collection> = try {
        sp().getString(Profiles.key("collections"), null)?.let { Collections.parse(JSONObject().put("collections", JSONArray(it)).toString()).map { c -> c.copy(own = true) } } ?: emptyList()
    } catch (_: Exception) { emptyList() }

    /** One Nuvio collection read the way the rest of this app does: its add-on catalog sources become catalogSources named after the catalog; other kinds of source are left out. */
    internal fun readable(c: JSONObject, nameOf: (String, String, String) -> String?): JSONObject {
        val out = JSONObject(c.toString()); val fs = JSONArray()
        val folders = c.optJSONArray("folders") ?: JSONArray()
        for (i in 0 until folders.length()) {
            val f = folders.optJSONObject(i) ?: continue
            val g = JSONObject(f.toString()); val srcs = JSONArray()
            fun add(addon: String, type: String, id: String) { if (id.isNotEmpty()) srcs.put(JSONObject().put("addonId", addon).put("type", type).put("catalogId", id).put("name", nameOf(addon, type, id) ?: id)) }
            f.optJSONArray("catalogSources")?.let { a -> for (k in 0 until a.length()) a.optJSONObject(k)?.let { add(it.optString("addonId"), it.optString("type", "movie"), it.optString("catalogId")) } }
            f.optJSONArray("sources")?.let { a -> for (k in 0 until a.length()) a.optJSONObject(k)?.takeIf { it.optString("provider", "addon") == "addon" }?.let { add(it.optString("addonId"), it.optString("type", "movie"), it.optString("catalogId")) } }
            g.put("catalogSources", srcs); fs.put(g)
        }
        return out.put("folders", fs)
    }

    private fun collections(p: Int): Boolean {
        val raw = NuvioApi.collectionsJson(p) ?: return false
        val named = JSONArray()
        for (i in 0 until raw.length()) raw.optJSONObject(i)?.let { c ->
            named.put(readable(c) { addon, type, id -> Catalogs.enabled().firstOrNull { it.manifest.id == addon }?.manifest?.catalogs?.firstOrNull { it.type == type && it.id == id }?.name })
        }
        val was = sp().getString(Profiles.key("collections"), null)
        if (named.toString() == was) return false
        sp().edit().putString(Profiles.key("collections"), named.toString()).apply()
        return true
    }

    // ------------------------------------------------------------------ changes made here

    private val watched = setOf("homeOrder", "homeHidden", "subLang", "skipIntro", "autoNext", "fallbackOn", "fallbackTries", "startupTimeout")
    private val keep = ArrayList<SharedPreferences.OnSharedPreferenceChangeListener>()
    private val send = Runnable { if (NuvioApi.signedIn()) NuvioSync.syncLink() }

    /** Looks for changes made by the viewer and sends them a moment later. Call once at start-up. */
    fun install() {
        val l = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (applying || key == null || key !in watched) return@OnSharedPreferenceChangeListener
            handler.removeCallbacks(send); handler.postDelayed(send, DEBOUNCE_MS)
        }
        keep += l; App.instance.getSharedPreferences("settings", Context.MODE_PRIVATE).registerOnSharedPreferenceChangeListener(l)
    }
}
