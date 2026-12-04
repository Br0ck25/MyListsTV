package tv.myliststv.launcher.data

import android.content.Context
import java.util.concurrent.ConcurrentHashMap

/**
 * Finds the file the viewer already has for a film or an episode, so playing it from any page (Home, Continue Watching, Search, the title's page, the next episode)
 * starts that file instead of looking for a source on the internet. The files are the videos on this box and its drives and the ones found on the saved network
 * shares ([FileIndex]), matched by name: the title (in the file's name or in the folders it is in) and the year of a film, or the season and episode of an episode.
 * A file on a share that cannot be reached right now (away from home) does not count, so the play carries on the way it always did.
 */
object LocalLookup {
    private const val REACH_TTL_MS = 60_000L
    private val reach = ConcurrentHashMap<String, Pair<Boolean, Long>>()
    private val extra = Regex("""(?i)\b(sample|trailer|featurette|behind the scenes)\b""")
    private val trivialFolder = Regex("""(?i)^(subs?|subtitles?|extras?|featurettes?|samples?|behind the scenes|sample)$""")

    /** The title's id with the season and episode it names ("tt0903747:1:2"), for a page that has not loaded the episode list yet. */
    internal fun episodeOf(videoId: String): Pair<Int, Int>? {
        val p = videoId.split(':'); if (p.size < 3) return null
        val s = p[p.size - 2].toIntOrNull() ?: return null; val e = p[p.size - 1].toIntOrNull() ?: return null
        return s to e
    }

    /**
     * [cb] gets, on the main thread, the file to play for [videoId] of [meta] (the film itself, or an episode), or null: nothing of it is here, or it is on a share that
     * cannot be reached. With no share saved and no local videos allowed, the answer is null at once.
     */
    fun playable(c: Context, meta: Meta, videoId: String, v: Video?, cb: (FileItem?) -> Unit) {
        val known = LocalMedia.find(videoId)
        if (known == null && SmbShares.all().isEmpty() && !LocalFiles.allowed(c)) { cb(null); return }
        Http.background {
            val f = try { resolve(c, meta, videoId, v, known) } catch (_: Throwable) { null }
            Http.post { cb(f) }
        }
    }

    private fun resolve(c: Context, meta: Meta, videoId: String, v: Video?, known: FileItem?): FileItem? {
        if (known != null && usable(known)) return known
        val ep = if (meta.type == "series") (v?.let { it.season to it.episode } ?: episodeOf(videoId)) else null
        if (meta.type == "series" && ep == null) return null
        val year = meta.year?.let { Regex("""\d{4}""").find(it)?.value?.toIntOrNull() }
        val found = ArrayList<FileItem>()
        if (LocalFiles.allowed(c)) LocalFiles.scan(c).filter { matches(it.path.ifEmpty { it.name }, meta.name, year, ep?.first, ep?.second) }.mapTo(found) { FileItem(it.name, false, it.size, path = it.path, uri = it.uri) }
        for (s in SmbShares.all()) { FileIndex.ensure(s); FileIndex.indexed(s).filterTo(found) { matches(it.path.ifEmpty { it.name }, meta.name, year, ep?.first, ep?.second) } }
        val hit = ordered(found).firstOrNull { usable(it) } ?: return null
        LocalMedia.put(videoId, hit)   // the next play is instant
        return hit
    }

    /** Files on this box first (always there), then the biggest. */
    internal fun ordered(l: List<FileItem>): List<FileItem> = l.sortedWith(compareBy<FileItem> { it.uri.startsWith("smb://") }.thenByDescending { it.size })

    /** A file on this box is playable; one on a share only when the share answers. */
    private fun usable(f: FileItem): Boolean {
        if (!f.uri.startsWith("smb://")) return true
        val u = try { java.net.URI(f.uri) } catch (_: Exception) { return false }
        val share = SmbShares.find(u.host.orEmpty(), if (u.port > 0) u.port else 445, (u.path ?: "").split('/').firstOrNull { it.isNotEmpty() }?.let { java.net.URLDecoder.decode(it, "UTF-8") }.orEmpty()) ?: return false
        val k = ShareSync.key(share); val now = System.currentTimeMillis()
        reach[k]?.takeIf { now - it.second < REACH_TTL_MS }?.let { return it.first }
        return ShareSync.reachable(share, 1_500).also { reach[k] = it to now }
    }

    // ------------------------------------------------------------------ matching by name

    /**
     * Whether the file at [path] is the film [title] ([year], when known, within a year) or, with [season] and [episode], that episode of the show [title].
     * The title may be in the file's name or in a folder above it ("Inception (2010)/movie.mkv", "Show/Season 1/S01E02.mkv"). A sample or a trailer is not it.
     */
    internal fun matches(path: String, title: String, year: Int?, season: Int?, episode: Int?): Boolean {
        val segs = path.replace('\\', '/').split('/').filter { it.isNotEmpty() }
        val file = segs.lastOrNull() ?: return false
        if (!VideoFiles.isVideo(file) || extra.containsMatchIn(file)) return false
        val want = FileMeta.normalize(title)
        if (want.isEmpty()) return false
        val parents = segs.dropLast(1).takeLast(3).reversed()
        val fg = FileMeta.guess(file)
        if (season == null || episode == null) {
            if (fg?.isEpisode == true) return false
            return (listOfNotNull(fg) + parents.take(2).mapNotNull { FileMeta.guess(it)?.takeIf { g -> !g.isEpisode } })
                .any { FileMeta.normalize(it.title) == want && (year == null || it.year == null || Math.abs(it.year - year) <= 1) }
        }
        val eg = fg?.takeIf { it.isEpisode } ?: parents.firstNotNullOfOrNull { p -> FileMeta.guess("$p $file")?.takeIf { it.isEpisode } } ?: return false
        if (eg.season != season || eg.episode != episode) return false
        return FileMeta.normalize(eg.title) == want || fg?.let { FileMeta.normalize(it.title) == want } == true || parents.any { p -> FileMeta.showTitle(p)?.let { FileMeta.normalize(it) == want } == true }
    }

    // ------------------------------------------------------------------ a folder that holds one film

    /**
     * The film in a folder that holds just one: its biggest video that is not a sample, when no other video is nearly as big, and the folder has no folders but
     * subtitles and extras. Null for a folder of several films, of episodes, or with folders in it.
     */
    internal fun movieFile(items: List<FileItem>): FileItem? {
        if (items.any { it.isDir && !trivialFolder.matches(it.name.trim()) }) return null
        val videos = items.filter { !it.isDir && VideoFiles.isVideo(it.name) && !extra.containsMatchIn(it.name) }
        val biggest = videos.maxByOrNull { it.size } ?: return null
        val main = videos.filter { it.size >= biggest.size / 2 }
        if (main.size != 1) return null
        if (videos.any { it.name != biggest.name && FileMeta.guess(it.name)?.isEpisode == true } || FileMeta.guess(biggest.name)?.isEpisode == true) return null
        return biggest
    }
}
