package tv.myliststv.launcher.data

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Keeps a signed-in Stremio account and this box in step, both ways, with no My Lists account involved:
 * - add-ons: the account's add-ons are added here once (one the viewer removes here stays removed),
 * - Library: titles saved here appear in the account's library and the other way round; a title taken off on one side is taken off on the other,
 * - watched: a movie or episode marked or finished here is marked in the account (and the account's marks come here),
 * - Continue Watching: where the viewer stopped goes to the account, and where the account's apps stopped comes here.
 * Everything that writes goes through one thread so two writes to the same record never cross.
 */
object StremioSync {
    private val worker = Executors.newSingleThreadExecutor()
    private fun later(block: () -> Unit) { worker.execute { try { block() } catch (e: Exception) { android.util.Log.d("MyListsTV", "stremio: ${e.message}") } } }

    private fun on() = StremioApi.signedIn()
    private fun isTitle(id: String) = Regex("tt\\d+").matches(id)

    // ------------------------------------------------------------ pure parts (tested)

    class Merge(val library: List<String>, val addRemote: Set<String>, val removeRemote: Set<String>)

    /**
     * Joins the box's list ([local]), the account's ([remote]) and what both held after the last sync ([last], null the first time).
     * The first time the two are joined. After that what was added or removed on one side since [last] is done on the other, and a title the
     * viewer took off here is not brought back by the account (nor the other way round).
     */
    fun merge(local: List<String>, remote: List<String>, last: Set<String>?): Merge {
        val l = local.toSet(); val r = remote.toSet()
        if (last == null) return Merge(remote.filter { it !in l } + local, l - r, emptySet())
        val addedRemote = r - last; val removedRemote = last - r
        val addedLocal = l - last; val removedLocal = last - l
        return Merge(addedRemote.filter { it !in l }.toList() + local.filter { it !in removedRemote || it in addedLocal }, addedLocal - r, removedLocal.filter { it in r }.toSet())
    }

    private val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    fun isoOf(ms: Long): String = synchronized(iso) { iso.format(Date(ms)) }
    private val plain = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    fun msOf(s: String?): Long = if (s == null || s.length < 19) 0L else try {
        val ms = if (s.length > 20 && s[19] == '.') s.substring(20).takeWhile { it.isDigit() }.take(3).padEnd(3, '0').toLong() else 0L
        synchronized(plain) { plain.parse(s.substring(0, 19))!!.time } + ms
    } catch (_: Exception) { 0L }

    /** A record for a title the account has none for. [saved]: it is in the library; otherwise it is only history (what Stremio calls temporary). */
    fun newItem(id: String, type: String, name: String, poster: String?, saved: Boolean, now: Long): JSONObject = JSONObject()
        .put("_id", id).put("name", name).put("type", type).put("poster", poster ?: "").put("posterShape", "poster")
        .put("removed", !saved).put("temp", !saved).put("_ctime", isoOf(now)).put("_mtime", isoOf(now))
        .put("state", JSONObject().put("lastWatched", JSONObject.NULL).put("timeWatched", 0).put("timeOffset", 0).put("overallTimeWatched", 0)
            .put("timesWatched", 0).put("flaggedWatched", 0).put("duration", 0).put("video_id", JSONObject.NULL).put("watched", JSONObject.NULL).put("noNotif", false))

    fun setSaved(o: JSONObject, saved: Boolean, now: Long) { o.put("removed", !saved).put("temp", false); o.put("_mtime", isoOf(now)) }

    /** A movie marked watched (counted once more, no resume point) or not watched (count back to none). */
    fun markMovie(o: JSONObject, watched: Boolean, now: Long) {
        val s = o.getJSONObject("state")
        if (watched) { s.put("timesWatched", s.optInt("timesWatched") + 1).put("lastWatched", isoOf(now)).put("timeOffset", 0) } else s.put("timesWatched", 0).put("timeOffset", 0)
        o.put("_mtime", isoOf(now))
    }

    /** Episodes of a show marked or unmarked: the record's watched text is rewritten for the show's video list. */
    fun markEpisodes(o: JSONObject, ids: Collection<String>, videoIds: List<String>, watched: Boolean, now: Long) {
        val s = o.getJSONObject("state")
        val have = StremioBits.watchedIds(s.optString("watched").takeIf { it != "null" }, videoIds).toMutableSet()
        if (watched) have += ids else have -= ids.toSet()
        s.put("watched", StremioBits.write(have, videoIds))
        if (watched) s.put("lastWatched", isoOf(now)).put("timeOffset", 0)
        o.put("_mtime", isoOf(now))
    }

    /** Where the viewer stopped, written into the record the way the Stremio apps do. */
    fun setProgress(o: JSONObject, videoId: String, positionMs: Long, durationMs: Long, now: Long) {
        val s = o.getJSONObject("state")
        val sameVideo = s.optString("video_id") == videoId
        s.put("video_id", videoId).put("timeOffset", positionMs).put("duration", durationMs).put("lastWatched", isoOf(now))
        s.put("timeWatched", if (sameVideo) maxOf(s.optLong("timeWatched"), positionMs) else positionMs)
        o.put("_mtime", isoOf(now))
    }

    /** What the account holds as "stopped part way" for a title, as a Continue Watching entry; null when there is none worth showing. */
    fun entryOf(o: JSONObject): WatchStore.Entry? {
        val id = o.optString("_id"); val type = o.optString("type")
        if (!isTitle(id) || (type != "movie" && type != "series")) return null
        if (o.optBoolean("removed") && !o.optBoolean("temp")) return null
        val s = o.optJSONObject("state") ?: return null
        val pos = s.optLong("timeOffset"); val dur = s.optLong("duration")
        if (pos <= 0 || dur < MIN_REAL_MS || pos.toFloat() / dur >= 0.9f) return null
        val vid = s.optString("video_id").takeIf { it.isNotEmpty() && it != "null" } ?: id
        val p = vid.split(':'); val season = if (type == "series" && p.size == 3) p[1].toIntOrNull() ?: -1 else -1; val ep = if (type == "series" && p.size == 3) p[2].toIntOrNull() ?: -1 else -1
        val poster = o.optString("poster").takeIf { it.isNotEmpty() && it != "null" }
        return WatchStore.Entry(id, type, o.optString("name").ifEmpty { id }, poster, poster, vid, season, ep, null, pos, dur, msOf(s.optString("lastWatched")).takeIf { it > 0 } ?: msOf(o.optString("_mtime")))
    }

    // ------------------------------------------------------------ what a show's videos are called (Cinemeta, which Stremio itself uses)

    class Show(val name: String, val poster: String?, val videos: List<String>, val aired: List<String>)

    internal fun show(id: String, type: String): Show? {
        val latch = CountDownLatch(1); var out: Show? = null
        Http.get("https://v3-cinemeta.strem.io/meta/$type/$id.json", 24L * 3600_000) { body, _, _ ->
            if (out == null && body != null) try {
                val m = JSONObject(body).optJSONObject("meta")
                if (m != null) {
                    val v = m.optJSONArray("videos"); val ids = ArrayList<String>(); val aired = ArrayList<String>(); val now = isoOf(System.currentTimeMillis())
                    if (v != null) for (i in 0 until v.length()) v.optJSONObject(i)?.let { vi -> val vid = vi.optString("id"); if (vid.isNotEmpty()) { ids += vid; val rel = vi.optString("released"); if (!vid.contains(":0:") && (rel.isEmpty() || rel <= now)) aired += vid } }
                    out = Show(m.optString("name").ifEmpty { id }, m.optString("poster").ifEmpty { null }, ids, aired)
                    latch.countDown()
                }
            } catch (_: Exception) {}
            if (body == null) latch.countDown()
        }
        latch.await(20, TimeUnit.SECONDS)
        return out
    }

    // ------------------------------------------------------------ sign-in and the first pull

    /** Signs in, then brings everything in. [done] runs on the main thread: null on success, else what went wrong. */
    fun signIn(email: String, password: String, done: (String?) -> Unit) {
        Http.background {
            val err = try { StremioApi.signIn(email, password); null } catch (e: StremioApi.Failure) { e.message } catch (e: Exception) { "Could not reach Stremio" }
            if (err != null) { Http.post { done(err) }; return@background }
            pull(true) { Http.post { done(null) } }
        }
    }

    fun signOut() { StremioApi.signOut() }

    /** The add-ons of the account that this box does not have yet (and has not been offered before). Returns how many were added. */
    /** The add-ons, both ways (see [AddonLink]); the account's own ones that are protected or point at Stremio's helper on another computer stay as they are. Returns how many came in. */
    private fun importAddons(): Int {
        val raw = StremioApi.addonDescriptors()
        fun hidden(o: JSONObject) = o.optString("transportUrl").let { it.contains("127.0.0.1") || it.contains("localhost") } || o.optJSONObject("flags")?.optBoolean("protected") == true
        val shown = raw.filter { !(it.optString("transportUrl").let { u -> u.contains("127.0.0.1") || u.contains("localhost") }) }
        val byKey = raw.associateBy { AddonLink.key(it.optString("transportUrl")) }
        val out = AddonLink.reconcile("stremio", false, shown.map { it.optString("transportUrl") to true }, StremioApi.getSet("addonsSeen")) { o ->
            val list = ArrayList<JSONObject>(); val used = HashSet<String>()
            for (e in o.entries) {
                val d = byKey[e.key] ?: try { JSONObject().put("transportUrl", e.url).put("transportName", "").put("manifest", JSONObject(Http.fetchBlocking(e.url, 8_000, 10_000))).put("flags", JSONObject()) } catch (_: Exception) { null } ?: continue
                list += d; used += e.key
            }
            raw.filter { hidden(it) && AddonLink.key(it.optString("transportUrl")) !in used }.let { list += it }
            if (list.isNotEmpty()) StremioApi.setAddons(list)
        }
        return out?.added ?: 0
    }

    /** After a change here: reads the account and sends what differs. */
    fun syncAddons() { if (on()) later { try { importAddons() } catch (_: Exception) {} } }

    /** Reads the account and brings it in: add-ons, Library (joined with this box's, changes sent back), what is watched and where things stopped. [done] gets a short summary. */
    fun pull(addons: Boolean = false, done: (String) -> Unit = {}) {
        if (!on()) { done("Not signed in to Stremio"); return }
        later {
            val summary = ArrayList<String>()
            try {
                val addedAddons = importAddons()
                if (addedAddons > 0) summary += "$addedAddons add-on${if (addedAddons == 1) "" else "s"}"
                val items = StremioApi.library()
                val now = System.currentTimeMillis()
                // Library
                val remoteIds = items.filter { !it.optBoolean("removed") && !it.optBoolean("temp") && isTitle(it.optString("_id")) && it.optString("type").let { t -> t == "movie" || t == "series" } }
                    .sortedByDescending { it.optString("_mtime") }.map { it.optString("_id") }
                val local = Library.all()
                val m = merge(local.map { it.id }, remoteIds, StremioApi.getSet("synced"))
                val byId = items.associateBy { it.optString("_id") }
                val merged = m.library.mapNotNull { id -> local.firstOrNull { it.id == id } ?: byId[id]?.let { o -> Meta(id, o.optString("type"), o.optString("name").ifEmpty { id }, o.optString("poster").ifEmpty { null }) } }
                if (merged.map { it.id } != local.map { it.id }) { Library.setFromAccount(merged); summary += "Library updated" }
                val changes = ArrayList<JSONObject>()
                m.addRemote.forEach { id -> val meta = merged.firstOrNull { it.id == id } ?: return@forEach; changes += (byId[id] ?: newItem(id, meta.type, meta.name, meta.poster, true, now)).also { setSaved(it, true, now) } }
                m.removeRemote.forEach { id -> byId[id]?.let { setSaved(it, false, now); changes += it } }
                StremioApi.put(changes)
                StremioApi.putSet("synced", merged.map { it.id }.filter(::isTitle).toSet())
                // Watched: what was marked or unmarked on one side since the last sync is done on the other (see SyncMath)
                var marked = 0; var unmarked = 0
                val synced = StremioApi.getMap("wsynced").toMutableMap()   // title -> the marks both sides held after the last sync, space separated
                val seen = StremioApi.getMap("seen").toMutableMap()
                val writes = ArrayList<JSONObject>(); var shows = 0
                fun keys(text: String?): Set<String>? = text?.let { if (it.isEmpty()) emptySet() else it.split(' ').toSet() }
                for (o in items) {
                    val id = o.optString("_id"); val type = o.optString("type"); val st = o.optJSONObject("state") ?: continue
                    if (!isTitle(id)) continue
                    if (type == "movie") {
                        val remote = if (st.optInt("timesWatched") > 0 || st.optInt("flaggedWatched") > 0) setOf(id) else emptySet()
                        val mine = if (id in Watched.of(id)) setOf(id) else emptySet()
                        val d = SyncMath.delta(mine, remote, keys(synced[id]))
                        if (d.localAdd.isNotEmpty()) { Watched.set(id, id, true); marked++ }
                        if (d.localRemove.isNotEmpty()) { Watched.set(id, id, false); unmarked++ }
                        if (d.remoteAdd.isNotEmpty()) { markMovie(o, true, now); writes += o }
                        if (d.remoteRemove.isNotEmpty()) { markMovie(o, false, now); writes += o }
                        synced[id] = SyncMath.after(mine, d).joinToString(" ")
                    } else if (type == "series" && shows < 25 && (seen[id] != o.optString("_mtime") || id !in synced)) {
                        shows++
                        val sh = show(id, "series") ?: continue
                        val w = st.optString("watched").takeIf { it.isNotEmpty() && it != "null" }
                        val remote = StremioBits.watchedIds(w, sh.videos).filter { it.count { c -> c == ':' } == 2 }.toSet()
                        val mine = Watched.of(id).filter { it.count { c -> c == ':' } == 2 }.toSet()
                        val d = SyncMath.delta(mine, remote, keys(synced[id]))
                        d.localAdd.forEach { Watched.set(id, it, true) }; d.localRemove.forEach { Watched.set(id, it, false) }
                        marked += d.localAdd.size; unmarked += d.localRemove.size
                        if (d.remoteAdd.isNotEmpty()) markEpisodes(o, d.remoteAdd, sh.videos, true, now)
                        if (d.remoteRemove.isNotEmpty()) markEpisodes(o, d.remoteRemove, sh.videos, false, now)
                        if (d.remoteAdd.isNotEmpty() || d.remoteRemove.isNotEmpty()) writes += o
                        synced[id] = SyncMath.after(mine, d).joinToString(" ")
                        seen[id] = o.optString("_mtime")
                    }
                }
                writes.chunked(50).forEach { StremioApi.put(it) }
                StremioApi.putMap("wsynced", synced); StremioApi.putMap("seen", seen)
                if (marked > 0) summary += "$marked watched mark${if (marked == 1) "" else "s"}"
                if (unmarked > 0) summary += "$unmarked unmarked"
                // Continue Watching
                var resumed = 0
                for (o in items) {
                    val e = entryOf(o) ?: continue
                    val mine = WatchStore.forMeta(e.metaId)
                    if (mine == null || e.updated > mine.updated + 2000) { WatchStore.save(e); resumed++ }
                }
                if (resumed > 0) summary += "$resumed to continue"
                if (summary.isEmpty()) summary += "Up to date"
            } catch (e: StremioApi.Failure) { summary.clear(); summary += (e.message ?: "Stremio refused") }
            catch (e: Exception) { summary.clear(); summary += "Could not reach Stremio" }
            done(summary.joinToString(", "))
        }
    }

    // ------------------------------------------------------------ changes made here, sent to the account

    /** The Library here changed (a title added or taken off): the same is done in the account. */
    fun libraryChanged() {
        if (!on()) return
        later {
            val last = StremioApi.getSet("synced") ?: return@later   // never joined yet: the first pull does it
            val local = Library.all().filter { isTitle(it.id) }
            val ids = local.map { it.id }.toSet(); val now = System.currentTimeMillis()
            val changes = ArrayList<JSONObject>()
            local.filter { it.id !in last }.forEach { m -> changes += (StremioApi.item(m.id) ?: newItem(m.id, m.type, m.name, m.poster, true, now)).also { setSaved(it, true, now) } }
            (last - ids).forEach { id -> StremioApi.item(id)?.let { setSaved(it, false, now); changes += it } }
            StremioApi.put(changes)
            StremioApi.putSet("synced", ids)
        }
    }

    /** A movie or episode marked watched (or not) here. [season] and [episode] are -1 for a movie. */
    fun markWatched(metaId: String, type: String, season: Int, episode: Int, watched: Boolean) {
        if (!on() || !isTitle(metaId)) return
        later {
            val now = System.currentTimeMillis()
            if (type != "series" || season < 0 || episode < 0) {
                val o = StremioApi.item(metaId) ?: if (!watched) return@later else newItem(metaId, "movie", Library.all().firstOrNull { it.id == metaId }?.name ?: show(metaId, "movie")?.name ?: metaId, Library.all().firstOrNull { it.id == metaId }?.poster, false, now)
                markMovie(o, watched, now); StremioApi.put(listOf(o))
            } else {
                val sh = show(metaId, "series") ?: return@later
                val o = StremioApi.item(metaId) ?: if (!watched) return@later else newItem(metaId, "series", sh.name, sh.poster, false, now)
                markEpisodes(o, listOf("$metaId:$season:$episode"), sh.videos, watched, now); StremioApi.put(listOf(o))
            }
        }
    }

    /** Every aired episode of a show marked watched (or taken all off). */
    fun markWholeShow(metaId: String, watched: Boolean) {
        if (!on() || !isTitle(metaId)) return
        later {
            val now = System.currentTimeMillis()
            val sh = show(metaId, "series") ?: return@later
            val o = StremioApi.item(metaId) ?: if (!watched) return@later else newItem(metaId, "series", sh.name, sh.poster, false, now)
            markEpisodes(o, sh.aired, sh.videos, watched, now); StremioApi.put(listOf(o))
        }
    }

    private var lastProgress = 0L

    /** Where the viewer stopped, sent at most once a minute (always when [force]). Finished (90% or more) counts as watched instead. */
    fun reportProgress(e: WatchStore.Entry, force: Boolean) {
        if (!on() || !isTitle(e.metaId) || e.durationMs < MIN_REAL_MS || e.fraction < 0.02f) return
        val t = System.currentTimeMillis()
        if (!force && t - lastProgress < 60_000) return
        lastProgress = t
        if (e.fraction >= 0.9f) { markWatched(e.metaId, e.type, e.season, e.episode, true); return }
        later {
            val o = StremioApi.item(e.metaId) ?: newItem(e.metaId, e.type, e.name, e.poster, false, t)
            setProgress(o, e.videoId.ifEmpty { e.metaId }, e.positionMs, e.durationMs, t)
            StremioApi.put(listOf(o))
        }
    }
}
