package tv.myliststv.launcher.data

import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * Keeps a signed-in Nuvio account (one of its profiles) and this box in step, both ways, with no My Lists account involved, the way the Nuvio apps do:
 * add-ons come here once; the library, the watched marks (marked or unmarked) and where things stopped go both ways. See [StremioSync], which does the same for Stremio.
 * Everything that writes goes through one thread.
 */
object NuvioSync {
    private val worker = Executors.newSingleThreadExecutor()
    private fun later(block: () -> Unit) { worker.execute { try { block() } catch (e: Exception) { android.util.Log.d("MyListsTV", "nuvio: ${e.message}") } } }

    private fun on() = NuvioApi.signedIn() && NuvioApi.profile() > 0
    private fun isTitle(id: String) = Regex("tt\\d+").matches(id)

    // ------------------------------------------------------------ pure parts (tested)

    /** What a row of Nuvio's watched list says is watched: the title's id for a movie, "tt:S:E" for an episode. */
    fun watchedKey(contentId: String, season: Int?, episode: Int?) = if (season != null && episode != null) "$contentId:$season:$episode" else contentId

    /** The watched marks by title. */
    fun watchedByTitle(rows: List<JSONObject>): Map<String, Set<String>> {
        val out = HashMap<String, MutableSet<String>>()
        for (r in rows) {
            val id = r.optString("content_id"); if (!isTitleId(id)) continue
            val s = if (r.has("season") && !r.isNull("season")) r.optInt("season") else null; val e = if (r.has("episode") && !r.isNull("episode")) r.optInt("episode") else null
            out.getOrPut(id) { HashSet() } += watchedKey(id, s, e)
        }
        return out
    }
    private fun isTitleId(id: String) = Regex("tt\\d+").matches(id)

    /** How Nuvio names a progress entry: the title's id for a movie, "id_sSeE" for an episode. */
    fun progressKey(id: String, season: Int, episode: Int) = if (season >= 0 && episode >= 0) "${id}_s${season}e$episode" else id

    private fun kindOf(t: String) = if (t.equals("movie", true)) "movie" else "series"

    /** A progress row of the account as a Continue Watching entry (it carries no name or poster, so those come from [name] and [poster]); null when not worth resuming. */
    fun entryOf(row: JSONObject, name: String, poster: String?): WatchStore.Entry? {
        val id = row.optString("content_id"); if (!isTitleId(id)) return null
        val pos = row.optLong("position"); val dur = row.optLong("duration")
        if (pos <= 0 || dur < MIN_REAL_MS || pos.toFloat() / dur >= 0.9f) return null
        val type = kindOf(row.optString("content_type"))
        val season = if (type == "series" && !row.isNull("season")) row.optInt("season", -1) else -1
        val ep = if (type == "series" && !row.isNull("episode")) row.optInt("episode", -1) else -1
        val vid = row.optString("video_id").takeIf { it.isNotEmpty() } ?: if (season >= 0 && ep >= 0) "$id:$season:$ep" else id
        return WatchStore.Entry(id, type, name, poster, poster, vid, season, ep, null, pos, dur, row.optLong("last_watched"))
    }

    /** A library item as Nuvio stores it. */
    fun libraryRow(m: Meta, addedAt: Long): JSONObject = JSONObject().put("content_id", m.id).put("content_type", m.type).put("name", m.name)
        .put("poster", m.poster ?: JSONObject.NULL).put("poster_shape", "POSTER").put("background", m.background ?: JSONObject.NULL).put("description", JSONObject.NULL)
        .put("release_info", JSONObject.NULL).put("imdb_rating", JSONObject.NULL).put("genres", org.json.JSONArray()).put("addon_base_url", JSONObject.NULL).put("added_at", addedAt)

    private fun watchedRow(id: String, type: String, title: String, season: Int?, episode: Int?, at: Long) = JSONObject().put("content_id", id).put("content_type", type).put("title", title).put("watched_at", at)
        .also { if (season != null && episode != null) it.put("season", season).put("episode", episode) }

    private fun watchedKeyRow(key: String): JSONObject { val p = key.split(':'); return if (p.size == 3) JSONObject().put("content_id", p[0]).put("season", p[1].toInt()).put("episode", p[2].toInt()) else JSONObject().put("content_id", key) }

    // ------------------------------------------------------------ sign-in and pulling

    /** Signs in and lists the account's profiles. [done] runs on the main thread: (what went wrong or null, the profiles). */
    fun signIn(email: String, password: String, done: (String?, List<Pair<Int, String>>) -> Unit) {
        Http.background {
            try { NuvioApi.signIn(email, password); val p = NuvioApi.profiles(); Http.post { done(null, p) } }
            catch (e: NuvioApi.Failure) { Http.post { done(e.message, emptyList()) } }
            catch (e: Exception) { Http.post { done("Could not reach Nuvio", emptyList()) } }
        }
    }

    /** Which of the account's profiles this app profile follows; then everything is brought in. */
    fun choose(profile: Int, done: (String) -> Unit) { NuvioApi.setProfile(profile); NuvioApi.resetSync(); pull(done = done) }

    fun signOut() { NuvioApi.signOut() }

    /** The add-ons, both ways (see [AddonLink]). Returns how many came in. */
    private fun importAddons(p: Int): Int {
        val rows = NuvioApi.addonRows(p)
        val names = rows.associate { AddonLink.key(it.optString("url")) to it.optString("name") }
        val out = AddonLink.reconcile("nuvio", true, rows.map { it.optString("url") to it.optBoolean("enabled", true) }, NuvioApi.getSet("addonsSeen")) { o ->
            NuvioApi.pushAddons(p, o.entries.mapIndexed { i, e -> JSONObject().put("url", e.url).put("sort_order", i).put("enabled", e.enabled).also { j -> names[e.key]?.takeIf { it.isNotBlank() }?.let { j.put("name", it) } } })
        }
        return out?.added ?: 0
    }

    /** After a change here to the Home rows or a shared setting: reads the account and sends what differs. */
    fun syncLink() { if (on()) later { try { NuvioLink.sync(NuvioApi.profile()) } catch (_: Exception) {} } }

    /** After a change here: reads the account and sends what differs. */
    fun syncAddons() { if (on()) later { try { importAddons(NuvioApi.profile()) } catch (_: Exception) {} } }

    fun pull(done: (String) -> Unit = {}) {
        if (!on()) { done("Not signed in to Nuvio"); return }
        later {
            val summary = ArrayList<String>()
            try {
                val p = NuvioApi.profile(); val now = System.currentTimeMillis()
                val addedAddons = importAddons(p)
                if (NuvioLink.sync(p)) summary += "Home rows and settings updated"
                if (addedAddons > 0) summary += "$addedAddons add-on${if (addedAddons == 1) "" else "s"}"
                // Library
                val rows = NuvioApi.library(p).filter { isTitleId(it.optString("content_id")) }.sortedByDescending { it.optLong("added_at") }
                val byId = rows.associateBy { it.optString("content_id") }
                val local = Library.all()
                val m = StremioSync.merge(local.map { it.id }, rows.map { it.optString("content_id") }, if (NuvioApi.getSet("syncedOnce") == null) null else NuvioApi.getSet("synced") ?: emptySet())
                val merged = m.library.mapNotNull { id -> local.firstOrNull { it.id == id } ?: byId[id]?.let { r -> Meta(id, kindOf(r.optString("content_type")), r.optString("name").ifEmpty { id }, r.optString("poster").takeIf { it.isNotEmpty() && it != "null" }) } }
                if (merged.map { it.id } != local.map { it.id }) { Library.setFromAccount(merged); summary += "Library updated" }
                NuvioApi.pushLibrary(p, m.addRemote.mapNotNull { id -> merged.firstOrNull { it.id == id } }.map { libraryRow(it, now) })
                NuvioApi.deleteLibrary(p, m.removeRemote.map { id -> JSONObject().put("content_id", id).put("content_type", byId[id]?.optString("content_type")?.ifEmpty { null } ?: local.firstOrNull { it.id == id }?.type ?: "movie") })
                NuvioApi.putSet("synced", merged.map { it.id }.filter(::isTitle).toSet()); NuvioApi.putSet("syncedOnce", setOf("1"))
                // Watched, title by title (see SyncMath)
                val remote = watchedByTitle(NuvioApi.watched(p))
                val synced = NuvioApi.getMap("wsynced").toMutableMap()
                fun keys(t: String?): Set<String>? = t?.let { if (it.isEmpty()) emptySet() else it.split(' ').toSet() }
                var marked = 0; var unmarked = 0
                val push = ArrayList<JSONObject>(); val drop = ArrayList<JSONObject>()
                for (id in (remote.keys + Watched.all().keys.filter(::isTitle)).toSet()) {
                    val mine = Watched.of(id).filter { it == id || it.count { c -> c == ':' } == 2 }.toSet()
                    val d = SyncMath.delta(mine, remote[id] ?: emptySet(), keys(synced[id]))
                    val type = if (mine.any { it != id } || remote[id]?.any { it != id } == true) "series" else "movie"
                    d.localAdd.forEach { Watched.set(id, it, true) }; d.localRemove.forEach { Watched.set(id, it, false) }
                    marked += d.localAdd.size; unmarked += d.localRemove.size
                    val title = Library.all().firstOrNull { it.id == id }?.name ?: WatchStore.forMeta(id)?.name ?: ""
                    d.remoteAdd.forEach { k -> val q = k.split(':'); push += if (q.size == 3) watchedRow(id, "series", title, q[1].toInt(), q[2].toInt(), now) else watchedRow(id, type, title, null, null, now) }
                    d.remoteRemove.forEach { drop += watchedKeyRow(it) }
                    synced[id] = SyncMath.after(mine, d).joinToString(" ")
                }
                NuvioApi.pushWatched(p, push); NuvioApi.deleteWatched(p, drop)
                NuvioApi.putMap("wsynced", synced)
                if (marked > 0) summary += "$marked watched mark${if (marked == 1) "" else "s"}"
                if (unmarked > 0) summary += "$unmarked unmarked"
                // Continue Watching
                var resumed = 0
                for (r in NuvioApi.progress(p).sortedByDescending { it.optLong("last_watched") }.take(60)) {
                    val id = r.optString("content_id"); if (!isTitleId(id)) continue
                    val at = r.optLong("last_watched"); val mine = WatchStore.forMeta(id)
                    if (mine != null && at <= mine.updated + 2000) continue
                    if (entryOf(r, "", null) == null) continue
                    val sh = StremioSync.show(id, kindOf(r.optString("content_type"))) ?: continue
                    entryOf(r, sh.name, sh.poster)?.let { WatchStore.save(it); resumed++ }
                    if (resumed >= 15) break
                }
                if (resumed > 0) summary += "$resumed to continue"
                if (summary.isEmpty()) summary += "Up to date"
            } catch (e: NuvioApi.Failure) { summary.clear(); summary += (e.message ?: "Nuvio refused") }
            catch (e: Exception) { summary.clear(); summary += "Could not reach Nuvio" }
            done(summary.joinToString(", "))
        }
    }

    // ------------------------------------------------------------ changes made here, sent to the account

    fun libraryChanged() {
        if (!on()) return
        later {
            if (NuvioApi.getSet("syncedOnce") == null) return@later
            val last = NuvioApi.getSet("synced") ?: emptySet(); val p = NuvioApi.profile(); val now = System.currentTimeMillis()
            val local = Library.all().filter { isTitle(it.id) }; val ids = local.map { it.id }.toSet()
            NuvioApi.pushLibrary(p, local.filter { it.id !in last }.map { libraryRow(it, now) })
            NuvioApi.deleteLibrary(p, (last - ids).flatMap { id -> listOf("movie", "series").map { t -> JSONObject().put("content_id", id).put("content_type", t) } })   // the type is not kept, so both are named; deleting what is not there does nothing
            NuvioApi.putSet("synced", ids)
        }
    }

    private fun remember(id: String, key: String, on: Boolean) {
        val m = NuvioApi.getMap("wsynced").toMutableMap(); val cur = (m[id] ?: "").split(' ').filter { it.isNotEmpty() }.toMutableSet()
        if (on) cur += key else cur -= key
        m[id] = cur.joinToString(" "); NuvioApi.putMap("wsynced", m)
    }

    fun markWatched(metaId: String, type: String, season: Int, episode: Int, watched: Boolean) {
        if (!on() || !isTitle(metaId)) return
        later {
            val p = NuvioApi.profile(); val now = System.currentTimeMillis()
            val ep = type == "series" && season >= 0 && episode >= 0
            val title = Library.all().firstOrNull { it.id == metaId }?.name ?: WatchStore.forMeta(metaId)?.name ?: ""
            val key = if (ep) "$metaId:$season:$episode" else metaId
            if (watched) { NuvioApi.pushWatched(p, listOf(watchedRow(metaId, if (ep) "series" else "movie", title, if (ep) season else null, if (ep) episode else null, now))); NuvioApi.deleteProgress(p, listOf(progressKey(metaId, if (ep) season else -1, if (ep) episode else -1))) }
            else NuvioApi.deleteWatched(p, listOf(watchedKeyRow(key)))
            remember(metaId, key, watched)
        }
    }

    fun markWholeShow(metaId: String, watched: Boolean) {
        if (!on() || !isTitle(metaId)) return
        later {
            val p = NuvioApi.profile(); val now = System.currentTimeMillis()
            val sh = StremioSync.show(metaId, "series") ?: return@later
            val eps = sh.aired.filter { it.count { c -> c == ':' } == 2 }
            if (watched) NuvioApi.pushWatched(p, eps.map { val q = it.split(':'); watchedRow(metaId, "series", sh.name, q[1].toInt(), q[2].toInt(), now) })
            else NuvioApi.deleteWatched(p, sh.videos.filter { it.count { c -> c == ':' } == 2 }.map(::watchedKeyRow))
            val m = NuvioApi.getMap("wsynced").toMutableMap(); m[metaId] = if (watched) eps.joinToString(" ") else ""; NuvioApi.putMap("wsynced", m)
        }
    }

    private var lastProgress = 0L

    fun reportProgress(e: WatchStore.Entry, force: Boolean) {
        if (!on() || !isTitle(e.metaId) || e.durationMs < MIN_REAL_MS || e.fraction < 0.02f) return
        val t = System.currentTimeMillis()
        if (!force && t - lastProgress < 60_000) return
        lastProgress = t
        if (e.fraction >= 0.9f) { markWatched(e.metaId, e.type, e.season, e.episode, true); return }
        later {
            val ep = e.type == "series" && e.season >= 0 && e.episode >= 0
            NuvioApi.pushProgress(NuvioApi.profile(), listOf(JSONObject().put("content_id", e.metaId).put("content_type", if (ep) "series" else "movie").put("video_id", e.videoId.ifEmpty { e.metaId })
                .also { if (ep) it.put("season", e.season).put("episode", e.episode) }.put("position", e.positionMs).put("duration", e.durationMs).put("last_watched", t)
                .put("progress_key", progressKey(e.metaId, if (ep) e.season else -1, if (ep) e.episode else -1))))
        }
    }
}
