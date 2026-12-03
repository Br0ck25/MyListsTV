package tv.myliststv.launcher.data

import org.json.JSONObject
import tv.myliststv.launcher.App

/**
 * Which of a title's films and episodes are files the viewer already has (on this device, a drive or a network share). The Media page records each file it matches
 * to a title; the title's page then plays that file instead of looking for a source, and any episode of a show can be played from the show's page without opening
 * its season folders. Keyed by the video id the title's page uses: the title's id for a film, "id:season:episode" for an episode.
 */
object LocalMedia {
    private fun sp() = App.instance.getSharedPreferences("localmedia", android.content.Context.MODE_PRIVATE)

    fun episodeId(metaId: String, season: Int, episode: Int) = "$metaId:$season:$episode"

    fun put(videoId: String, f: FileItem) { sp().edit().putString(videoId, JSONObject().put("n", f.name).put("u", f.uri).put("s", f.size).toString()).apply() }

    fun find(videoId: String): FileItem? = try {
        sp().getString(videoId, null)?.let { JSONObject(it) }?.let { FileItem(it.getString("n"), false, it.optLong("s"), uri = it.getString("u")) }
    } catch (_: Exception) { null }

    /** Whether any film or episode of [metaId] is a file here. */
    fun has(metaId: String) = sp().all.keys.any { it == metaId || it.startsWith("$metaId:") }

    /** Records [f] against the title [metaId] as the film, or the episode its name says. Returns whether the name said enough. */
    fun record(metaId: String, f: FileItem, film: Boolean): Boolean {
        if (film) { put(metaId, f); return true }
        val g = FileMeta.guess(f.name)?.takeIf { it.isEpisode } ?: return false
        put(episodeId(metaId, g.season!!, g.episode!!), f); return true
    }

    /** Every episode file under the folder [dir] of this device's videos, recorded against [metaId]. */
    fun indexLocal(metaId: String, videos: List<LocalFiles.Video>, dir: String): Int {
        val prefix = dir.trimEnd('/') + "/"; var n = 0
        for (v in videos) if (v.path.startsWith(prefix) && record(metaId, FileItem(v.name, false, v.size, uri = v.uri, path = v.path), false)) n++
        return n
    }

    /** Every episode file under [dir] on a network share, three folders deep at most. Slow: call it off the main thread. */
    fun indexShare(metaId: String, share: SmbShare, dir: String, depth: Int = 3): Int {
        var n = 0
        val items = try { SmbClients.list(share, dir) } catch (_: Exception) { return 0 }
        for (f in items) {
            if (f.isDir) { if (depth > 1) n += indexShare(metaId, share, f.path, depth - 1) }
            else if (record(metaId, f, false)) n++
        }
        return n
    }
}
