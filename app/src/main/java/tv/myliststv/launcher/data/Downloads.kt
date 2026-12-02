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

    /** Puts [s] in the download queue for [meta] (and the episode [v] for a series). */
    fun start(act: Activity, meta: Meta, v: Video?, s: StreamItem): Boolean {
        if (!saveable(s)) { Pop.toast(act, "This source has no direct link to download"); return false }
        val vid = v?.id ?: meta.id
        val have = Recs.downloadOf(meta.id, vid)
        if (have != null) { Pop.toast(act, if (have.done) "Already downloaded" else "Already in the downloads"); return false }
        val series = meta.type == "series" && v != null
        val r = Rec(Recs.newId("d"), "dl", meta.name, if (series) episodeLabel(v!!) else (meta.year ?: ""), meta.poster ?: meta.background, meta.id, if (series) "series" else "movie", vid,
            s.url, null, s.headers, Recs.dlTarget, state = Rec.QUEUED)
        RecService.enqueue(act, r)
        Pop.toast(act, "Downloading " + meta.name + (if (series) " " + episodeLabel(v!!).substringBefore(" -") else ""))
        return true
    }

    /** The best source the box can find for [v] (or the movie), downloaded without asking. */
    fun best(act: Activity, meta: Meta, v: Video?) {
        val vid = v?.id ?: meta.id
        Recs.downloadOf(meta.id, vid)?.let { Pop.toast(act, if (it.done) "Already downloaded" else "Already in the downloads"); return }
        Pop.toast(act, "Finding the best source…")
        val s = StreamResolver.Session(onUpdate = { _, _ -> }, onDone = { l, _ ->
            val ranked = DeviceRank.forThisBox(StreamRank.sorted(l, Prefs.effectiveMaxResolution()))
            val pick = ranked.firstOrNull { saveable(it) }
            if (pick == null) Pop.toast(act, if (ranked.isEmpty()) "No source found to download" else "None of the sources has a direct link to download", true) else start(act, meta, v, pick)
        })
        StreamResolver.resolve(StreamResolver.typeFor(meta.type, meta.id, vid), vid, StreamResolver.DEFAULT_TIMEOUT_MS, s)
    }

    /** Copies a recording or download that is on a share or a drive to this device. */
    fun copyHere(act: Activity, r: Rec) {
        val src = RecStorage.uriOf(act, r)
        val copy = Rec(Recs.newId("d"), "dl", r.title, r.sub, r.poster, r.metaId, r.metaType, r.videoId, src, null, emptyMap(), Rec.DEVICE, state = Rec.QUEUED, total = r.bytes,
            progStartMs = r.progStartMs, startMs = r.startMs)
        RecService.enqueue(act, copy)
        Pop.toast(act, "Copying to this device")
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
