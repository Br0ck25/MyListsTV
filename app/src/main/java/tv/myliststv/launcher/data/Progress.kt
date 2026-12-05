package tv.myliststv.launcher.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Tells My Lists where this box stopped, for a signed-in account only: part way through goes to /progress (the website's
 * Continue Watching), 90% or more goes to /history (watched). Nothing is sent when signed out. Fire and forget on a background
 * thread; a failure is ignored, the box keeps its own history either way.
 */
object Progress {
    private const val ORIGIN = "https://mylistsaddon.com"
    private var lastSent = 0L

    /** The request for this play, or null when it should not be sent (no account, no IMDb id, a start, or live TV). */
    fun request(link: String, e: WatchStore.Entry): Pair<String, String>? {
        if (link.isEmpty() || !Regex("tt\\d+").matches(e.metaId) || e.durationMs < MIN_REAL_MS) return null
        val series = e.type == "series"
        val o = JSONObject().put("targetId", Pairing.targetOf(link)).put("type", if (series) "series" else "movie").put("imdbId", e.metaId)
        if (series) o.put("season", e.season).put("episode", e.episode)
        if (e.fraction >= 0.9f) return "$ORIGIN/api/nuvio-tv/history" to o.put("completed", true).put("watchedAt", e.updated).toString()
        if (e.fraction < 0.02f) return null
        o.put("name", if (series) e.episodeTitle ?: e.name else e.name).put("showTitle", e.name).put("poster", e.poster ?: "")
            .put("positionMs", e.positionMs).put("durationMs", e.durationMs)
        return "$ORIGIN/api/nuvio-tv/progress" to o.toString()
    }

    /** The account's Continue Watching as a launcher entry. A next-up episode has no length (durationMs 0). */
    data class Airing(val id: String, val name: String, val poster: String?, val still: String?, val season: Int, val episode: Int, val airDate: String, val premiere: Boolean, val finale: Boolean)

    /** The saved Airing Next answer, soonest first, without dates already past. */
    fun airing(today: String = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())): List<Airing> = try {
        val a = JSONArray(Prefs.airingJson.ifEmpty { "[]" })
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optString("id").startsWith("tt") && it.optString("airDate") >= today }
            .map { Airing(it.getString("id"), it.optString("name").ifEmpty { it.getString("id") }, it.optString("poster").ifEmpty { null }, it.optString("still").ifEmpty { null }, it.optInt("season"), it.optInt("episode"), it.optString("airDate"), it.optBoolean("premiere"), it.optBoolean("finale")) }
            .sortedBy { it.airDate }
    } catch (_: Exception) { emptyList() }

    /** Takes a show off Airing Next: off the saved list at once, and off the account (the website and every TV) in the background. It stays off until a newer episode is watched. */
    fun removeAiring(metaId: String) {
        try {
            val a = JSONArray(Prefs.airingJson.ifEmpty { "[]" }); val kept = JSONArray()
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { if (it.optString("id") != metaId) kept.put(it) }
            Prefs.airingJson = kept.toString()
        } catch (_: Exception) { }
        val link = Prefs.accountLink
        if (link.isEmpty()) return
        val body = JSONObject().put("targetId", Pairing.targetOf(link)).put("action", "removeAiring").put("imdbId", metaId).toString()
        Http.background { try { Http.send("POST", "$ORIGIN/api/nuvio-tv/progress", body) } catch (_: Exception) {} }
    }

    /** [index] is the place in the account's list: an entry with no date keeps the account's order by getting a date just under the one before it. */
    fun entryFrom(o: JSONObject, index: Int = 0): WatchStore.Entry? {
        val id = o.optString("id").takeIf { it.startsWith("tt") } ?: return null
        val series = o.optString("type") == "series"; val s = o.optInt("season"); val e = o.optInt("episode")
        val poster = o.optString("poster").ifEmpty { null }
        return WatchStore.Entry(id, if (series) "series" else "movie", o.optString("name").ifEmpty { id }, poster, o.optString("thumbnail").ifEmpty { poster },
            if (series && e > 0) "$id:$s:$e" else id, if (series && e > 0) s else -1, if (series && e > 0) e else -1, o.optString("episodeName").ifEmpty { null },
            o.optLong("positionMs"), o.optLong("durationMs"), o.optLong("watchedAt").takeIf { it > 0 } ?: (System.currentTimeMillis() - 86_400_000L - index * 1000L))
    }

    /** Brings the account's Continue Watching in (the website's and the other TVs'), keeping whichever entry for a title is newer. [changed] runs on the main thread. */
    fun pull(changed: () -> Unit) {
        if (Prefs.accountLink.isEmpty()) return
        Http.background {
            try {
                val (code, text) = Http.send("POST", "$ORIGIN/api/nuvio-tv/progress", JSONObject().put("targetId", Pairing.targetOf(Prefs.accountLink)).put("action", "get").toString())
                if (code !in 200..299) return@background
                val o = JSONObject(text); o.optString("username").takeIf { it.isNotEmpty() }?.let { Prefs.accountName = it }
                val air = o.optJSONArray("airing") ?: JSONArray()
                val newAiring = air.toString()
                var any = newAiring != Prefs.airingJson.ifEmpty { "[]" }
                if (any) Prefs.airingJson = newAiring
                val a = o.optJSONArray("items") ?: JSONArray()
                for (i in 0 until a.length()) {
                    val e = entryFrom(a.getJSONObject(i), i) ?: continue
                    val mine = WatchStore.forMeta(e.metaId)
                    if (mine == null || e.updated > mine.updated) { WatchStore.save(e); any = true }
                }
                if (any) Http.post(changed)
            } catch (_: Exception) {}
        }
    }

    /** The request that adds a title or episode to the account's watched history, or removes it, or null when it should not be sent (signed out, or no IMDb id). */
    fun watchedRequest(link: String, metaId: String, type: String, season: Int, episode: Int, watched: Boolean, now: Long): Pair<String, String>? {
        if (link.isEmpty() || !Regex("tt\\d+").matches(metaId)) return null
        val series = type == "series" && season >= 0 && episode >= 0
        val o = JSONObject().put("targetId", Pairing.targetOf(link)).put("type", if (type == "series") "series" else "movie").put("imdbId", metaId)
        if (series) o.put("season", season).put("episode", episode)
        if (watched) o.put("completed", true).put("watchedAt", now)
        return "$ORIGIN/api/nuvio-tv/history${if (watched) "" else "/remove"}" to o.toString()
    }

    /** The request that marks a whole show watched (every aired episode) or takes it all off, or null when signed out or not an IMDb title. */
    fun wholeShowRequest(link: String, metaId: String, watched: Boolean, now: Long): Pair<String, String>? {
        if (link.isEmpty() || !Regex("tt\\d+").matches(metaId)) return null
        val o = JSONObject().put("targetId", Pairing.targetOf(link)).put("type", "series").put("imdbId", metaId).put("whole", true)
        if (watched) o.put("completed", true).put("watchedAt", now)
        return "$ORIGIN/api/nuvio-tv/history${if (watched) "" else "/remove"}" to o.toString()
    }

    fun markWholeShow(metaId: String, watched: Boolean) {
        StremioSync.markWholeShow(metaId, watched); NuvioSync.markWholeShow(metaId, watched); TrackingSync.markWholeShow(metaId, watched)
        val (url, body) = wholeShowRequest(Prefs.accountLink, metaId, watched, System.currentTimeMillis()) ?: return
        Http.background { try { Http.send("POST", url, body) } catch (_: Exception) {} }
    }

    /** A title or episode marked watched (or not watched) by hand also goes to the account's watched history, so the website and other TVs agree. Does nothing signed out. */
    fun markWatched(metaId: String, type: String, season: Int, episode: Int, watched: Boolean, result: ((Boolean, String) -> Unit)? = null) {
        StremioSync.markWatched(metaId, type, season, episode, watched); NuvioSync.markWatched(metaId, type, season, episode, watched); TrackingSync.markWatched(metaId, type, season, episode, watched)
        val (url, body) = watchedRequest(Prefs.accountLink, metaId, type, season, episode, watched, System.currentTimeMillis()) ?: return
        send(url, body, result)
    }

    /** Sends one request to the account and says how it went: [result] gets (accepted, a short reason) on the main thread. The reply is logged (never the token). */
    private fun send(url: String, body: String, result: ((Boolean, String) -> Unit)?) {
        Http.background {
            var ok = false; var why = "no answer"
            try {
                val (code, text) = Http.send("POST", url, body)
                ok = code in 200..299 && (try { JSONObject(text).optBoolean("ok", true) } catch (_: Exception) { true })
                why = if (ok) "ok" else "HTTP $code ${text.take(120)}"
                android.util.Log.d("MyListsTV", "${url.substringAfter("/api/")} -> $code ${text.take(160)}")
            } catch (e: Exception) { why = e.message ?: "network error"; android.util.Log.d("MyListsTV", "${url.substringAfter("/api/")} failed: $why") }
            if (result != null) Http.post { result(ok, why) }
        }
    }

    /** Sends at most once a minute unless [force] (leaving the player, or the end of the title). */
    fun report(e: WatchStore.Entry, force: Boolean) {
        StremioSync.reportProgress(e, force); NuvioSync.reportProgress(e, force); TrackingSync.report(e, force)
        val now = System.currentTimeMillis()
        if (!force && now - lastSent < 60_000) return
        val (url, body) = request(Prefs.accountLink, e) ?: return
        lastSent = now
        Http.background { try { Http.send("POST", url, body) } catch (_: Exception) {} }
    }
}
