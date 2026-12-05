package tv.myliststv.launcher.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import tv.myliststv.launcher.App
import tv.myliststv.launcher.BuildConfig
import tv.myliststv.launcher.data.Tracking.Service
import java.util.concurrent.Executors

/**
 * What goes through the Tracking accounts ([Tracking]), as in Nuvio: the Library (Trakt and MDBList both ways, Simkl adds only), watched titles and episodes
 * (both ways for what is added; marks and un-marks made here go out), where you stopped (taken from the account chosen as the Watch Progress source), the
 * "More like this" row (Trakt), and scrobbling to every connected service while you watch. All of it is best effort and quiet: a service that is down is skipped.
 * Titles are told apart by their IMDb id, as everywhere in the app.
 */
object TrackingSync {
    private const val TRAKT = "https://api.trakt.tv"
    private const val SIMKL = "https://api.simkl.com"
    private const val MDB = "https://api.mdblist.com"
    private val worker = Executors.newSingleThreadExecutor()
    private fun later(block: () -> Unit) { worker.execute { try { block() } catch (e: Exception) { android.util.Log.d("MyListsTV", "tracking: ${e.message}") } } }
    private fun sp() = App.instance.getSharedPreferences("trackingsync", Context.MODE_PRIVATE)
    private fun isTitle(id: String) = Regex("tt\\d+").matches(id)
    private fun connected() = Service.values().filter { Tracking.connected(it) }
    @Volatile private var applying = false

    /** One request to a service with the viewer's token. Returns (0, "") when not connected. For the worker. */
    internal fun call(s: Service, method: String, path: String, body: JSONObject? = null): Pair<Int, String> {
        val tok = Tracking.token(s) ?: return 0 to ""
        val json = "application/json"
        return when (s) {
            Service.TRAKT -> Http.send(method, "$TRAKT$path", body?.toString(), json, Tracking.traktHeaders() + ("Authorization" to "Bearer $tok"))
            Service.SIMKL -> Http.send(method, "$SIMKL$path${if ('?' in path) '&' else '?'}client_id=${Tracking.clientId(s)}&app-name=myliststv&app-version=${BuildConfig.VERSION_NAME}", body?.toString(), json, mapOf("Authorization" to "Bearer $tok", "simkl-api-key" to Tracking.clientId(s)))
            Service.MDBLIST -> if (Tracking.usesKey(s)) Http.send(method, "$MDB$path${if ('?' in path) '&' else '?'}apikey=${java.net.URLEncoder.encode(tok, "UTF-8")}", body?.toString(), json)
                else Http.send(method, "$MDB$path", body?.toString(), json, mapOf("Authorization" to "Bearer $tok"))
        }
    }

    fun forget(s: Service) { sp().edit().remove(Profiles.key("lib_${s.id}")).remove(Profiles.key("watched_${s.id}")).apply() }

    // ------------------------------------------------------------------ bodies (pure)

    internal fun idsOf(id: String) = JSONObject().put("ids", JSONObject().put("imdb", id))

    /** The list body of Trakt, Simkl and MDBList for [ids] of movies and shows. */
    internal fun titlesBody(items: Collection<Pair<String, String>>): JSONObject {
        val m = JSONArray(); val sh = JSONArray()
        items.forEach { (id, type) -> (if (type == "movie") m else sh).put(idsOf(id)) }
        return JSONObject().apply { if (m.length() > 0) put("movies", m); if (sh.length() > 0) put("shows", sh) }
    }

    /** A movie, an episode of a show ([season] and [episode] 0 or more) or a whole show (-1). */
    internal fun watchedBody(id: String, type: String, season: Int, episode: Int, at: String? = null): JSONObject =
        if (type != "series") JSONObject().put("movies", JSONArray().put(idsOf(id).apply { at?.let { put("watched_at", it) } }))
        else JSONObject().put("shows", JSONArray().put(idsOf(id).apply { at?.let { put("watched_at", it) }; if (season >= 0 && episode >= 0) put("seasons", JSONArray().put(JSONObject().put("number", season).put("episodes", JSONArray().put(JSONObject().put("number", episode))))) }))

    internal fun scrobbleBody(e: WatchStore.Entry): JSONObject {
        val pct = (e.fraction * 100.0).coerceIn(0.0, 100.0)
        return (if (e.type != "series") JSONObject().put("movie", idsOf(e.metaId)) else JSONObject().put("show", idsOf(e.metaId)).put("episode", JSONObject().put("season", e.season).put("number", e.episode))).put("progress", pct)
    }

    private fun poster(id: String) = "https://images.metahub.space/poster/medium/$id/img"

    // ------------------------------------------------------------------ watched, from here

    fun markWatched(metaId: String, type: String, season: Int, episode: Int, watched: Boolean) {
        if (!isTitle(metaId)) return
        val at = if (watched) StremioSync.isoOf(System.currentTimeMillis()) else null   // MDBList skips an already-watched title sent without a date
        for (s in connected()) later { call(s, "POST", historyPath(s, watched), watchedBody(metaId, type, season, episode, at)) }
    }

    fun markWholeShow(metaId: String, watched: Boolean) = markWatched(metaId, "series", -1, -1, watched)

    private fun historyPath(s: Service, add: Boolean) = when (s) {
        Service.TRAKT -> if (add) "/sync/history" else "/sync/history/remove"
        Service.SIMKL -> if (add) "/sync/history" else "/sync/history/remove"
        Service.MDBLIST -> if (add) "/sync/watched" else "/sync/watched/remove"
    }

    // ------------------------------------------------------------------ scrobbling

    private var lastScrobble = 0L

    /** Called with the player's progress; every connected Trakt and Simkl hears it. Once a minute while playing, and at once when leaving ([force]). */
    fun report(e: WatchStore.Entry, force: Boolean) {
        if (!isTitle(e.metaId) || e.durationMs < MIN_REAL_MS || e.fraction < 0.01f) return
        val t = System.currentTimeMillis()
        if (!force && t - lastScrobble < 60_000) return
        lastScrobble = t
        val verb = if (!force) "start" else if (e.fraction >= 0.8f) "stop" else "pause"
        val body = scrobbleBody(e)
        for (s in connected().filter { it != Service.MDBLIST }) later { call(s, "POST", "/scrobble/$verb", body) }
    }

    // ------------------------------------------------------------------ pulling

    private var lastPull = 0L
    private var lastSimkl = 0L

    /** Library, watched marks and, when a service is the Watch Progress source, where you stopped. [done] runs on the main thread when something changed. */
    fun pull(done: () -> Unit) {
        if (connected().isEmpty()) return
        val t = System.currentTimeMillis(); if (t - lastPull < 2 * 60_000L) return; lastPull = t
        later {
            var changed = false
            for (s in connected()) {
                if (s == Service.SIMKL && t - lastSimkl < 30 * 60_000L) continue   // Simkl asks apps not to read the whole library often
                if (s == Service.SIMKL) lastSimkl = t
                try { if (syncLibrary(s)) changed = true } catch (_: Exception) {}
                try { if (pullWatched(s)) changed = true } catch (_: Exception) {}
                if (Tracking.progressSource == s.id) try { if (pullProgress(s)) changed = true } catch (_: Exception) {}
            }
            if (changed) Http.post(done)
        }
    }

    private class Remote(val names: Map<String, String>, val types: Map<String, String>)

    private fun titleOf(o: JSONObject?): Triple<String, String, String>? {
        o ?: return null
        val id = o.optJSONObject("ids")?.optString("imdb").orEmpty().ifEmpty { o.optString("imdb_id") }.ifEmpty { o.optString("imdb") }
        return if (isTitle(id)) Triple(id, o.optString("title").ifEmpty { o.optString("name") }.ifEmpty { id }, "") else null
    }

    private fun remoteLibrary(s: Service): Remote? {
        val names = HashMap<String, String>(); val types = HashMap<String, String>()
        fun add(o: JSONObject?, type: String) { titleOf(o)?.let { names[it.first] = it.second; types[it.first] = type } }
        when (s) {
            Service.TRAKT -> for ((p, key, type) in listOf(Triple("movies", "movie", "movie"), Triple("shows", "show", "series"))) {
                val (c, t) = call(s, "GET", "/sync/watchlist/$p"); if (c !in 200..299) return null
                val a = JSONArray(t); for (i in 0 until a.length()) add(a.optJSONObject(i)?.optJSONObject(key), type)
            }
            Service.SIMKL -> for ((p, key, type) in listOf(Triple("movies", "movie", "movie"), Triple("shows", "show", "series"))) {
                val (c, t) = call(s, "GET", "/sync/all-items/$p/plantowatch"); if (c !in 200..299) return null
                val a = JSONObject(t.ifEmpty { "{}" }).optJSONArray(p) ?: JSONArray(); for (i in 0 until a.length()) add(a.optJSONObject(i)?.optJSONObject(key), type)
            }
            Service.MDBLIST -> {
                val (c, t) = call(s, "GET", "/watchlist/items?limit=1000"); if (c !in 200..299) return null
                val root = t.trim()
                if (root.startsWith("[")) { val a = JSONArray(root); for (i in 0 until a.length()) a.optJSONObject(i)?.let { add(it, if (it.optString("mediatype") == "movie") "movie" else "series") } }
                else { val o = JSONObject(root); for ((p, type) in listOf("movies" to "movie", "shows" to "series")) o.optJSONArray(p)?.let { a -> for (i in 0 until a.length()) add(a.optJSONObject(i), type) } }
            }
        }
        return Remote(names, types)
    }

    private fun readSet(key: String): Set<String>? = sp().getString(key, null)?.let { j -> try { JSONArray(j).let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } } catch (_: Exception) { null } }
    private fun writeSet(key: String, v: Set<String>) { sp().edit().putString(key, JSONArray(v.toList()).toString()).apply() }

    /**
     * The Library with one service: titles added or taken off on one side go to the other. A service that is the chosen Library source also changes this box's list;
     * the others only receive. Simkl cannot take a title off a list, so it only receives additions. Returns true if this box's list changed.
     */
    private fun syncLibrary(s: Service): Boolean {
        val remote = remoteLibrary(s) ?: return false
        val key = Profiles.key("lib_${s.id}"); val synced = readSet(key)
        val local = Library.all().filter { isTitle(it.id) }
        val localIds = local.map { it.id }.toSet(); val remoteIds = remote.names.keys
        val take = Tracking.librarySource == s.id
        val plan = plan(synced, remoteIds, localIds)
        val toRemote = plan.addRemote.map { id -> id to (local.firstOrNull { it.id == id }?.type ?: "movie") }
        if (toRemote.isNotEmpty()) call(s, "POST", if (s == Service.SIMKL) "/sync/add-to-list" else if (s == Service.MDBLIST) "/watchlist/items/add" else "/sync/watchlist", if (s == Service.SIMKL) simklAdd(toRemote) else titlesBody(toRemote))
        if (plan.removeRemote.isNotEmpty() && s != Service.SIMKL) call(s, "POST", if (s == Service.MDBLIST) "/watchlist/items/remove" else "/sync/watchlist/remove", titlesBody(plan.removeRemote.map { it to "movie" } + plan.removeRemote.map { it to "series" }))
        var changed = false
        if (take && (plan.addLocal.isNotEmpty() || plan.removeLocal.isNotEmpty())) {
            val now = local.filter { it.id !in plan.removeLocal } + plan.addLocal.map { id -> Meta(id, remote.types[id] ?: "movie", remote.names[id] ?: id, poster(id)) }
            applying = true
            try { Library.setFromAccount(now + Library.all().filter { !isTitle(it.id) }) } finally { applying = false }
            changed = true
        }
        writeSet(key, if (take) (localIds + plan.addLocal - plan.removeLocal) else localIds)
        return changed
    }

    private fun simklAdd(items: List<Pair<String, String>>): JSONObject {
        val b = titlesBody(items)
        for (k in listOf("movies", "shows")) b.optJSONArray(k)?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).put("to", "plantowatch") }
        return b
    }

    internal class Plan(val addRemote: Set<String>, val removeRemote: Set<String>, val addLocal: Set<String>, val removeLocal: Set<String>)

    /** What to change on each side, from what the two last agreed on ([synced], null on the first join, which keeps both sides' titles). */
    internal fun plan(synced: Set<String>?, remote: Set<String>, local: Set<String>): Plan {
        val l = (local.associateWith { "1" } + (synced.orEmpty() - local).associateWith { "0" })
        val r = (remote.associateWith { "1" } + (synced.orEmpty() - remote).associateWith { "0" })
        val res = ThreeWay.resolve(synced?.associateWith { "1" }, r, l)
        return Plan(res.remote.filterValues { it == "1" }.keys, res.remote.filterValues { it == "0" }.keys, res.local.filterValues { it == "1" }.keys, res.local.filterValues { it == "0" }.keys)
    }

    /** A change made here to the Library goes out soon (a burst of changes is one). */
    fun libraryChanged() {
        if (applying || connected().isEmpty()) return
        later { for (s in connected()) try { syncLibrary(s) } catch (_: Exception) {} }
    }

    // ------------------------------------------------------------------ watched, from the services

    /** Titles and episodes the services say are watched, added here. Never takes a check off. Returns true if any was added. */
    private fun pullWatched(s: Service): Boolean {
        var any = false
        fun mark(id: String, vid: String) { if (!Watched.of(id).contains(vid)) { Watched.set(id, vid, true); any = true } }
        fun episodes(id: String, seasons: JSONArray?) { if (seasons != null) for (i in 0 until seasons.length()) { val se = seasons.optJSONObject(i) ?: continue; val n = se.optInt("number"); val eps = se.optJSONArray("episodes") ?: continue; for (j in 0 until eps.length()) mark(id, "$id:$n:${eps.optJSONObject(j)?.optInt("number")}") } }
        when (s) {
            Service.TRAKT -> {
                var (c, t) = call(s, "GET", "/sync/watched/movies"); if (c !in 200..299) return false
                JSONArray(t).let { a -> for (i in 0 until a.length()) titleOf(a.optJSONObject(i)?.optJSONObject("movie"))?.let { mark(it.first, it.first) } }
                val r = call(s, "GET", "/sync/watched/shows"); c = r.first; t = r.second; if (c !in 200..299) return any
                JSONArray(t).let { a -> for (i in 0 until a.length()) { val o = a.optJSONObject(i) ?: continue; titleOf(o.optJSONObject("show"))?.let { episodes(it.first, o.optJSONArray("seasons")) } } }
            }
            Service.SIMKL -> {
                val (c, t) = call(s, "GET", "/sync/all-items/movies/completed"); if (c !in 200..299) return false
                JSONObject(t.ifEmpty { "{}" }).optJSONArray("movies")?.let { a -> for (i in 0 until a.length()) titleOf(a.optJSONObject(i)?.optJSONObject("movie"))?.let { mark(it.first, it.first) } }
                val r = call(s, "GET", "/sync/all-items/shows?extended=full&episode_watched_at=yes&include_all_episodes=yes"); if (r.first !in 200..299) return any
                JSONObject(r.second.ifEmpty { "{}" }).optJSONArray("shows")?.let { a -> for (i in 0 until a.length()) { val o = a.optJSONObject(i) ?: continue; titleOf(o.optJSONObject("show"))?.let { episodes(it.first, o.optJSONArray("seasons")) } } }
            }
            Service.MDBLIST -> {
                val (c, t) = call(s, "GET", "/sync/watched?limit=1000&mediatype=movie"); if (c !in 200..299) return false
                JSONObject(t.ifEmpty { "{}" }).optJSONArray("movies")?.let { a -> for (i in 0 until a.length()) titleOf(a.optJSONObject(i)?.optJSONObject("movie"))?.let { mark(it.first, it.first) } }
            }
        }
        return any
    }

    // ------------------------------------------------------------------ where you stopped (Trakt)

    private fun pullProgress(s: Service): Boolean {
        if (s != Service.TRAKT) return false
        val (c, t) = call(s, "GET", "/sync/playback"); if (c !in 200..299) return false
        val a = JSONArray(t); var any = false
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val pct = o.optDouble("progress", 0.0); if (pct < 2.0 || pct > 92.0) continue
            val at = o.optString("paused_at").let { StremioSync.msOf(it) }.takeIf { it > 0 } ?: System.currentTimeMillis()
            val e = if (o.optString("type") == "movie") titleOf(o.optJSONObject("movie"))?.let { WatchStore.Entry(it.first, "movie", it.second, poster(it.first), null, it.first, -1, -1, null, 0L, 0L, at) }
            else titleOf(o.optJSONObject("show"))?.let { sh -> o.optJSONObject("episode")?.let { ep -> WatchStore.Entry(sh.first, "series", sh.second, poster(sh.first), null, "${sh.first}:${ep.optInt("season")}:${ep.optInt("number")}", ep.optInt("season"), ep.optInt("number"), ep.optString("title").ifEmpty { null }, 0L, 0L, at) } }
            e ?: continue
            val mine = WatchStore.forMeta(e.metaId)
            if (mine == null || e.updated > mine.updated + 2000) { WatchStore.save(e); any = true }
        }
        return any
    }

    // ------------------------------------------------------------------ More like this (Trakt)

    /** Titles Trakt says are like [m]; [cb] runs on the main thread (null when Trakt could not say). */
    fun related(m: Meta, cb: (List<Meta>?) -> Unit) {
        if (!isTitle(m.id) || !Tracking.connected(Service.TRAKT)) { cb(null); return }
        later {
            val p = if (m.type == "movie") "movies" else "shows"
            val out = try {
                val (c, t) = call(Service.TRAKT, "GET", "/$p/${m.id}/related?limit=24")
                if (c !in 200..299) null else JSONArray(t).let { a -> (0 until a.length()).mapNotNull { titleOf(a.optJSONObject(it)) }.map { Meta(it.first, m.type, it.second, poster(it.first)) } }
            } catch (_: Exception) { null }
            Http.post { cb(out) }
        }
    }
}
