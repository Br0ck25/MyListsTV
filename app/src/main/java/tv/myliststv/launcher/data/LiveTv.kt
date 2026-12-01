package tv.myliststv.launcher.data

import android.content.Context
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * Live TV: the channels of a playlist (an M3U link, or an Xtream login turned into one) and the programme guide (XMLTV) that goes with it.
 * The playlist and the guide are downloaded to files (they can be big) and read again from there until they are a few hours old.
 */
object LiveTv {
    data class Channel(val key: String, val number: Int, val name: String, val logo: String?, val group: String, val url: String, val epgId: String, val userAgent: String? = null)
    data class Programme(val start: Long, val stop: Long, val title: String, val desc: String, val category: String)

    @Volatile var channels: List<Channel> = emptyList(); private set
    @Volatile private var guide: Map<String, List<Programme>> = emptyMap()
    /** The channels the full-screen player moves through with Up and Down: what the page was showing when one was opened. */
    @Volatile var queue: List<Channel> = emptyList()

    private const val PLAYLIST_TTL = 6 * 3600_000L
    private const val GUIDE_TTL = 3 * 3600_000L
    @Volatile private var loading = false
    @Volatile private var loadedAt = 0L

    val configured get() = Prefs.livePlaylist.isNotBlank()

    fun programmes(ch: Channel): List<Programme> = guide[ch.key].orEmpty()
    fun now(ch: Channel, at: Long = System.currentTimeMillis()): Programme? = programmes(ch).firstOrNull { it.start <= at && at < it.stop }
    fun next(ch: Channel, at: Long = System.currentTimeMillis()): Programme? = programmes(ch).firstOrNull { it.start > at }

    // ---- Favourites and groups

    fun favourites(): Set<String> = Prefs.liveFavs.split('\n').filter { it.isNotEmpty() }.toSet()
    fun isFavourite(ch: Channel) = ch.key in favourites()
    fun toggleFavourite(ch: Channel): Boolean {
        val s = favourites().toMutableSet()
        val on = s.add(ch.key); if (!on) s.remove(ch.key)
        Prefs.liveFavs = s.joinToString("\n")
        return on
    }
    fun groups(list: List<Channel> = channels): List<String> = list.map { it.group }.filter { it.isNotEmpty() }.distinct()

    /** Channels of a group ("" is all, [FAVOURITES] the starred ones). */
    const val FAVOURITES = "★ Favorites"
    fun inGroup(group: String): List<Channel> = when (group) {
        "" -> channels
        FAVOURITES -> favourites().let { f -> channels.filter { it.key in f } }
        else -> channels.filter { it.group == group }
    }

    // ---- Setting up

    /** An Xtream Codes login ([server] such as http://host:port) becomes the playlist and guide links the provider serves. */
    fun xtream(server: String, user: String, pass: String) {
        val base = server.trim().trimEnd('/').let { if (it.startsWith("http", true)) it else "http://$it" }
        val q = "username=${java.net.URLEncoder.encode(user.trim(), "UTF-8")}&password=${java.net.URLEncoder.encode(pass, "UTF-8")}"
        Prefs.livePlaylist = "$base/get.php?$q&type=m3u_plus&output=ts"
        Prefs.liveEpg = "$base/xmltv.php?$q"
        reset()
    }

    /** Forget what was downloaded, so the next load fetches both again. */
    fun reset() { loadedAt = 0L; channels = emptyList(); guide = emptyMap(); dirty = true }
    @Volatile private var dirty = false
    fun clear() { Prefs.livePlaylist = ""; Prefs.liveEpg = ""; reset() }

    // ---- Loading

    /**
     * Makes the channels and the guide ready: downloads them when the saved copies are old (or [force]), reads them, and calls [done] on the main thread with
     * whether there are channels. [guideReady] is called again when the guide has been read (it is slower, and comes after the channels).
     */
    fun load(c: Context, force: Boolean = false, guideReady: () -> Unit = {}, done: (Boolean, String?) -> Unit) {
        if (!configured) { done(false, null); return }
        val force = force || dirty; dirty = false
        if (channels.isNotEmpty() && !force && System.currentTimeMillis() - loadedAt < PLAYLIST_TTL) { done(true, null); return }
        if (loading) return
        loading = true
        val d = File(c.filesDir, "live").also { it.mkdirs() }
        Http.background {
            val pl = File(d, "playlist.m3u")
            var error: String? = null
            if (force || !pl.exists() || System.currentTimeMillis() - pl.lastModified() > PLAYLIST_TTL) {
                error = download(Prefs.livePlaylist, pl)
            }
            val list = if (pl.exists() && pl.length() > 0) try { M3u.parse(pl.readText()) } catch (_: Exception) { emptyList() } else emptyList()
            if (list.isNotEmpty()) { channels = list; loadedAt = System.currentTimeMillis() }
            loading = false
            Http.post { done(list.isNotEmpty(), if (list.isEmpty()) error ?: "The playlist has no channels." else null) }
            if (list.isEmpty()) return@background
            val epgLink = Prefs.liveEpg
            if (epgLink.isBlank()) return@background
            val g = File(d, "guide.xml")
            if (force || !g.exists() || System.currentTimeMillis() - g.lastModified() > GUIDE_TTL) download(epgLink, g)
            if (g.exists() && g.length() > 0) {
                try { g.inputStream().use { guide = Xmltv.parse(it, list, System.currentTimeMillis() - 3 * 3600_000L, System.currentTimeMillis() + 30 * 3600_000L) } } catch (_: Exception) { }
                Http.post { guideReady() }
            }
        }
    }

    /** Downloads [url] to [file] (through a temporary file, so a failed download keeps the old copy). Null when it worked, else a short reason. */
    private fun download(url: String, file: File): String? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 60_000; c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "MyListsTV/0.1"); c.setRequestProperty("Accept-Encoding", "identity")
        if (c.responseCode !in 200..299) "The provider answered with an error (HTTP ${c.responseCode})."
        else {
            val tmp = File(file.parentFile, file.name + ".part")
            c.inputStream.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
            file.delete(); tmp.renameTo(file); null
        }
    } catch (_: Exception) { "Could not reach the provider. Check the link and your network." }
}

/** Reads an M3U playlist: #EXTINF lines (with tvg-id, tvg-name, tvg-logo, tvg-chno and group-title) each followed by the stream's address. */
object M3u {
    private val attr = Regex("""([\w-]+)="([^"]*)"""")

    fun parse(text: String): List<LiveTv.Channel> {
        val out = ArrayList<LiveTv.Channel>()
        var info: String? = null; var group: String? = null; var ua: String? = null
        var seq = 0
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("#EXTINF", true) -> { info = line; group = null; ua = null }
                line.startsWith("#EXTGRP:", true) -> group = line.substringAfter(':').trim()
                line.startsWith("#EXTVLCOPT:http-user-agent=", true) -> ua = line.substringAfter('=').trim()
                line.isEmpty() || line.startsWith("#") -> {}
                info != null -> {
                    val a = attr.findAll(info).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                    val name = (info.substringAfterLast(',', "").trim().ifEmpty { a["tvg-name"] ?: "" }).ifEmpty { "Channel ${seq + 1}" }
                    seq++
                    val number = a["tvg-chno"]?.toDoubleOrNull()?.toInt() ?: seq
                    val epg = a["tvg-id"].orEmpty()
                    out += LiveTv.Channel("$epg|$name", number, name, a["tvg-logo"]?.ifEmpty { null }, (a["group-title"] ?: group).orEmpty().trim(), line, epg, ua)
                    info = null
                }
            }
        }
        return out
    }
}

/** Reads an XMLTV guide, keeping only the programmes of the playlist's channels that fall between [from] and [to] (the guide can hold weeks for thousands of channels). */
object Xmltv {
    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    fun parse(raw: InputStream, channels: List<LiveTv.Channel>, from: Long, to: Long): Map<String, List<LiveTv.Programme>> {
        val byId = HashMap<String, MutableList<String>>(); val byName = HashMap<String, MutableList<String>>()
        for (c in channels) {
            if (c.epgId.isNotEmpty()) byId.getOrPut(c.epgId) { ArrayList() } += c.key
            byName.getOrPut(norm(c.name)) { ArrayList() } += c.key
        }
        // The guide's own channel names, so a playlist without tvg-id still finds its channel.
        val aliases = HashMap<String, MutableList<String>>()
        val b = BufferedInputStream(raw, 64 * 1024); b.mark(2)
        val b0 = b.read(); val b1 = b.read(); b.reset()
        val input = if (b0 == 0x1f && b1 == 0x8b) GZIPInputStream(b, 64 * 1024) else b
        val p = android.util.Xml.newPullParser()
        p.setInput(input, null)
        val out = HashMap<String, MutableList<LiveTv.Programme>>()
        var ev = p.eventType
        var chId = ""
        while (ev != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            if (ev == org.xmlpull.v1.XmlPullParser.START_TAG) when (p.name) {
                "channel" -> chId = p.getAttributeValue(null, "id").orEmpty()
                "display-name" -> {
                    val n = norm(runCatching { p.nextText() }.getOrDefault(""))
                    if (chId.isNotEmpty() && n.isNotEmpty()) byName[n]?.let { keys -> aliases.getOrPut(chId) { ArrayList() }.addAll(keys) }
                }
                "programme" -> {
                    val cid = p.getAttributeValue(null, "channel").orEmpty()
                    val start = time(p.getAttributeValue(null, "start")); val stop = time(p.getAttributeValue(null, "stop"))
                    val keys = (byId[cid].orEmpty() + aliases[cid].orEmpty()).distinct()
                    var title = ""; var desc = ""; var cat = ""
                    // Read the programme's own tags to its end.
                    var depth = 1
                    while (depth > 0) {
                        ev = p.next()
                        if (ev == org.xmlpull.v1.XmlPullParser.START_TAG) {
                            depth++
                            when (p.name) {
                                "title" -> { title = runCatching { p.nextText() }.getOrDefault(""); depth-- }
                                "desc" -> { desc = runCatching { p.nextText() }.getOrDefault(""); depth-- }
                                "category" -> { val t = runCatching { p.nextText() }.getOrDefault(""); if (cat.isEmpty()) cat = t; depth-- }
                            }
                        } else if (ev == org.xmlpull.v1.XmlPullParser.END_TAG) depth--
                        else if (ev == org.xmlpull.v1.XmlPullParser.END_DOCUMENT) break
                    }
                    if (keys.isNotEmpty() && start > 0 && stop > start && stop > from && start < to) {
                        val prog = LiveTv.Programme(start, stop, title.trim(), desc.trim(), cat.trim())
                        keys.forEach { out.getOrPut(it) { ArrayList() } += prog }
                    }
                }
            }
            ev = p.next()
        }
        return out.mapValues { (_, l) -> l.sortedBy { it.start } }
    }

    /** "20241201155500 +0000" (the zone is optional and means UTC) as epoch milliseconds, or 0. */
    fun time(s: String?): Long {
        if (s == null || s.length < 12) return 0
        return try {
            val d = s.trim()
            val cal = java.util.GregorianCalendar(java.util.TimeZone.getTimeZone("UTC"))
            cal.clear()
            cal.set(d.substring(0, 4).toInt(), d.substring(4, 6).toInt() - 1, d.substring(6, 8).toInt(), d.substring(8, 10).toInt(), d.substring(10, 12).toInt(), if (d.length >= 14) d.substring(12, 14).toInt() else 0)
            val zone = d.substring(minOf(d.length, 14)).trim()
            var offset = 0L
            if (zone.length >= 5 && (zone[0] == '+' || zone[0] == '-')) {
                offset = (zone.substring(1, 3).toInt() * 60L + zone.substring(3, 5).toInt()) * 60_000L * (if (zone[0] == '-') -1 else 1)
            }
            cal.timeInMillis - offset
        } catch (_: Exception) { 0 }
    }
}
