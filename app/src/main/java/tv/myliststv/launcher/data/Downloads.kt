package tv.myliststv.launcher.data

import android.app.Activity
import tv.myliststv.launcher.services.RecService
import tv.myliststv.launcher.ui.PlaySession
import tv.myliststv.launcher.ui.Pop

/** Starts downloads: a source of a movie or an episode, the best source the box can find, or a copy of a recording kept somewhere else to this device. */
object Downloads {
    /** A source can be saved only when it is a plain web link (a torrent with no link has nothing to download). */
    fun saveable(s: StreamItem) = s.url.startsWith("http://") || s.url.startsWith("https://")

    private fun episodeLabel(v: Video): String = "S%02dE%02d".format(v.season, v.episode) + (v.title?.takeIf { it.isNotBlank() }?.let { " - $it" } ?: "")

    private fun say(act: Activity, text: String, long: Boolean = false) { if (!act.isFinishing && !act.isDestroyed) Pop.toast(act, text, long) }

    /** Puts [s] in the download queue for [meta] (and the episode [v] for a series). [quiet]: no message (a season is being queued). */
    fun start(act: Activity, meta: Meta, v: Video?, s: StreamItem, quiet: Boolean = false): Boolean {
        if (!saveable(s)) { if (!quiet) say(act, "This source has no direct link to download"); return false }
        val vid = v?.id ?: meta.id
        val have = Recs.downloadOf(meta.id, vid)
        if (have != null) { if (!quiet) say(act, if (have.done) "Already downloaded" else "Already in the downloads"); return false }
        val series = meta.type == "series" && v != null
        val r = Rec(Recs.newId("d"), "dl", meta.name, if (series) episodeLabel(v!!) else (meta.year ?: ""), meta.poster ?: meta.background, meta.id, if (series) "series" else "movie", vid,
            source = s.url, headers = s.headers, target = Recs.dlTarget, state = Rec.QUEUED)
        RecService.enqueue(act, r)
        if (!quiet) say(act, "Downloading " + meta.name + (if (series) " " + episodeLabel(v!!).substringBefore(" -") else ""))
        return true
    }

    /** The best source the box can find for [v] (or the movie), downloaded without asking. [then] says whether it was queued. */
    fun best(act: Activity, meta: Meta, v: Video?, quiet: Boolean = false, then: (Boolean) -> Unit = {}) {
        val vid = v?.id ?: meta.id
        Recs.downloadOf(meta.id, vid)?.let { if (!quiet) say(act, if (it.done) "Already downloaded" else "Already in the downloads"); then(false); return }
        if (!quiet) say(act, "Finding the best source…")
        val s = StreamResolver.Session(onUpdate = { _, _ -> }, onDone = { l, _ ->
            val ranked = DeviceRank.forThisBox(StreamRank.sorted(l, Prefs.effectiveMaxResolution()))
            val pick = ranked.firstOrNull { saveable(it) }
            if (pick == null) { if (!quiet) say(act, if (ranked.isEmpty()) "No source found to download" else "None of the sources has a direct link to download", true); then(false) }
            else then(start(act, meta, v, pick, quiet))
        })
        StreamResolver.resolve(StreamResolver.typeFor(meta.type, meta.id, vid), vid, StreamResolver.DEFAULT_TIMEOUT_MS, s)
    }

    /** Queues the best source of each of [episodes] that has aired and is not saved yet, one after another (each needs its own search for sources). */
    fun season(act: Activity, meta: Meta, episodes: List<Video>) {
        val now = System.currentTimeMillis()
        val todo = episodes.filter { (it.airDate()?.time ?: 0L) <= now && Recs.downloadOf(meta.id, it.id) == null }.sortedWith(compareBy({ it.season }, { it.episode }))
        if (todo.isEmpty()) { say(act, "Nothing new to download"); return }
        say(act, "Finding sources for ${todo.size} episode${if (todo.size == 1) "" else "s"}…", true)
        var queued = 0
        fun next(i: Int) {
            if (i >= todo.size) { say(act, "Downloading $queued of ${todo.size} episodes" + (if (queued < todo.size) " (the rest had no direct link)" else ""), true); return }
            best(act, meta, todo[i], quiet = true) { ok -> if (ok) queued++; next(i + 1) }
        }
        next(0)
    }

    /** The source list, to save the one the viewer picks. */
    fun choose(act: Activity, meta: Meta, videoId: String) {
        act.startActivity(android.content.Intent(act, tv.myliststv.launcher.screens.StreamsActivity::class.java).putExtra("meta", Json.metaToJson(meta)).putExtra("videoId", videoId).putExtra("download", true))
    }

    /**
     * What can be downloaded: a movie (best source, or choose one), an episode ([v]: the same), or a series (each season, or all of them). A series from a poster has no
     * episode list yet, so it is fetched first.
     */
    fun menu(act: Activity, meta0: Meta, v: Video? = null) {
        if (meta0.type == "series" && meta0.videos.isEmpty()) {
            say(act, "Loading the episodes…")
            Catalogs.meta(meta0.type, meta0.id, meta0) { m -> if (m != null && m.videos.isNotEmpty()) menu(act, m, v) else say(act, "This show has no episodes to download", true) }
            return
        }
        val meta = meta0
        val items = ArrayList<Pair<String, () -> Unit>>()
        val label = if (v != null) "S${v.season} E${v.episode}  ·  " else ""
        if (meta.type != "series" || v != null) {
            items += (label + "Best source") to { best(act, meta, v) }
            items += (label + "Choose a source") to { choose(act, meta, v?.id ?: meta.id) }
        }
        if (meta.type == "series") {
            val bySeason = meta.videos.filter { it.season > 0 }.groupBy { it.season }.toSortedMap()
            bySeason.forEach { (n, eps) -> items += "Season $n  ·  ${eps.size} episode${if (eps.size == 1) "" else "s"}" to { season(act, meta, eps) } }
            if (bySeason.size > 1) items += "All seasons" to { season(act, meta, bySeason.values.flatten()) }
        }
        tv.myliststv.launcher.ui.Sheet.menu(act, "Download", meta.name, items)
    }

    /** Copies a saved recording or download to [placeId] (this device, a drive or a share); with [move], the original is deleted once the copy is whole. */
    fun transfer(act: Activity, r: Rec, placeId: String, move: Boolean) {
        val src = RecStorage.uriOf(act, r)
        val place = RecStorage.choices(act).firstOrNull { it.id == placeId }?.label ?: "there"
        val copy = Rec(Recs.newId("d"), "dl", r.title, r.sub, r.poster, r.metaId, r.metaType, r.videoId, source = src, target = placeId, state = Rec.QUEUED, total = r.bytes,
            progStartMs = r.progStartMs, startMs = r.startMs, moveOf = if (move) r.id else "", origin = if (r.recordingLike) "rec" else r.origin)
        RecService.enqueue(act, copy)
        Pop.toast(act, (if (move) "Moving to " else "Copying to ") + place)
    }

    /** Plays the saved file (also one still being recorded), from where it was left. */
    fun play(act: Activity, r: Rec) {
        Http.background {
            val ok = RecStorage.exists(act, r)
            Http.post {
                if (!ok) { Pop.toast(act, "The file is not there (the drive or share may be unplugged)", true); return@post }
                val uri = RecStorage.uriOf(act, r)
                val id = if (r.metaId.isNotEmpty()) r.metaId else VideoFiles.playId(uri)
                val resume = WatchStore.forMeta(id)
                val stream = StreamItem("Downloads", "", uri, r.title, "", r.title, null, 0, r.bytes, false, false, null)
                val ep = Regex("""S(\d+)E(\d+)""").find(r.sub)
                PlaySession.apply {
                    meta = Meta(id, if (r.metaType.isNotEmpty()) r.metaType else "movie", r.title + (if (r.metaType != "series" && r.isRec && r.sub.isNotEmpty()) " · " + r.sub else ""), r.poster)
                    videoId = if (r.videoId.isNotEmpty()) r.videoId else uri
                    season = ep?.groupValues?.get(1)?.toIntOrNull() ?: -1; episode = ep?.groupValues?.get(2)?.toIntOrNull() ?: -1; episodeTitle = null
                    ranked = listOf(stream); current = stream; autoSelected = false; resolving = false; noStreams = null
                    resumeMs = if (resume != null && resume.fraction in 0.02f..0.93f) resume.positionMs else 0L
                }
                act.startActivity(android.content.Intent(act, tv.myliststv.launcher.screens.PlayerActivity::class.java))
            }
        }
    }

}
