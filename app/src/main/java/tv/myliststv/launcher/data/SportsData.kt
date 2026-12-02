package tv.myliststv.launcher.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** What a league's file gave, kept small: its games (this week's, plus up to a week of older ones seen before), the teams seen, and when it was fetched. */
class SportsSnapshot(val league: String, val name: String, val games: List<SportsGame>, val teams: List<SportsTeam>, val updatedAt: Long, val etag: String?, val dataAt: Long = 0L)

/**
 * The sports feed: one third-party public set of JSON files on GitHub (the only place the Sports page ever calls; BASE is the one place to
 * point it at My Lists' own server later). Each league's file is fetched only for leagues the viewer follows, asked for with its ETag so an
 * unchanged file costs almost nothing, read as a stream, and kept as a small summary in the app's cache (a few MB at most). Offline, or when the
 * feed is gone, the last good summary is shown; nothing falls back to another site.
 */
object SportsData {
    const val BASE = "https://raw.githubusercontent.com/zoga2o3-ops/nuvioone-sports-data/data/"
    const val CACHE_BUDGET = 4L * 1024 * 1024
    /** At most this many leagues are held in memory at once. */
    const val MAX_LEAGUES = 30
    /** A league with a live game is looked at again after a minute (while the page is open), any other after ten. */
    const val LIVE_REFRESH_MS = 15_000L
    const val IDLE_REFRESH_MS = 10 * 60_000L
    /** Games older than this are dropped from the summaries. */
    private const val KEEP_BACK_MS = 7 * 24 * 3600_000L

    /** How a file is fetched ("url, etag, target file" gives the status and new etag). Tests replace it. */
    @Volatile var fetcher: (String, String?, File) -> Pair<Int, String?> = Http::fetchConditional
    @Volatile var clock: () -> Long = System::currentTimeMillis
    @Volatile private var dir: File? = null
    private val memory = object : LinkedHashMap<String, SportsSnapshot>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, SportsSnapshot>) = size > MAX_LEAGUES
    }

    fun init(c: Context) = init(File(c.cacheDir, "sports"))
    fun init(d: File) { d.mkdirs(); dir = d; synchronized(memory) { memory.clear() } }

    /** A league id with every run of non-letters/digits turned into "_" ("soccer/eng.1" is "soccer_eng_1"). */
    fun fileName(id: String) = id.replace(Regex("[^A-Za-z0-9]+"), "_")
    fun espnUrl(id: String) = BASE + "espn/" + fileName(id) + ".json"

    // ---- ESPN leagues

    private fun cacheFile(id: String) = dir?.let { File(it, "espn_${fileName(id)}.json") }

    private fun read(id: String): SportsSnapshot? = synchronized(memory) { memory[id] } ?: try {
        val f = cacheFile(id)?.takeIf { it.exists() } ?: return null
        val o = JSONObject(f.readText())
        check(o.optInt("v") >= 2) { "a copy from before records were kept: read the feed again" }
        val g = o.getJSONArray("games"); val t = o.optJSONArray("teams") ?: JSONArray()
        SportsSnapshot(id, o.optString("name"), (0 until g.length()).mapNotNull { SportsGame.from(g.getJSONObject(it)) }, (0 until t.length()).map { SportsTeam.from(t.getJSONObject(it)) }, o.optLong("at"), o.optString("etag").ifEmpty { null }, o.optLong("fa"))
            .also { s -> synchronized(memory) { memory[id] = s } }
    } catch (_: Exception) { null }

    private fun write(s: SportsSnapshot) {
        synchronized(memory) { memory[s.league] = s }
        val f = cacheFile(s.league) ?: return
        try {
            f.writeText(JSONObject().put("v", 2).put("etag", s.etag ?: "").put("at", s.updatedAt).put("fa", s.dataAt).put("name", s.name)
                .put("games", JSONArray().also { a -> s.games.forEach { a.put(it.json()) } }).put("teams", JSONArray().also { a -> s.teams.forEach { a.put(it.json()) } }).toString())
            prune(f)
        } catch (_: Exception) { }
    }

    /** Keeps the folder under [CACHE_BUDGET]: the files not touched for longest go first (never [keep]). */
    fun prune(keep: File? = null) {
        val files = dir?.listFiles()?.filter { it.isFile } ?: return
        var total = files.sumOf { it.length() }
        for (f in files.filter { it != keep }.sortedBy { it.lastModified() }) { if (total <= CACHE_BUDGET) break; total -= f.length(); f.delete() }
    }

    fun cacheBytes(): Long = dir?.listFiles()?.sumOf { it.length() } ?: 0L

    /** The teams known for a league (from memory or the saved copy, read without taking a place in memory). Call off the main thread. */
    fun savedTeams(id: String): List<SportsTeam> = synchronized(memory) { memory[id] }?.teams ?: try {
        val t = JSONObject((cacheFile(id)?.takeIf { it.exists() } ?: return emptyList()).readText()).optJSONArray("teams") ?: JSONArray()
        (0 until t.length()).map { SportsTeam.from(t.getJSONObject(it)) }
    } catch (_: Exception) { emptyList() }

    /** The summary kept for [id] (from memory or the disk), or null. Quick: for opening the page before the network has answered. Call off the main thread. */
    fun cached(id: String): SportsSnapshot? = read(id)

    /** How long before [s] is looked at again. */
    fun maxAge(s: SportsSnapshot?) = if (s != null && s.games.any { it.state == GameState.LIVE }) LIVE_REFRESH_MS else IDLE_REFRESH_MS

    /**
     * Brings [id] up to date if it is older than its refresh time (or [force]) and returns it with whether it is current: false means the network
     * failed and the old copy (if any) is what you get. Blocks: call it off the main thread.
     */
    fun refresh(id: String, force: Boolean = false): Pair<SportsSnapshot?, Boolean> {
        val old = read(id); val now = clock()
        if (old != null && !force && now - old.updatedAt < maxAge(old)) return old to true
        val tmp = dir?.let { File(it, "feed_${fileName(id)}.tmp") } ?: return old to false
        return try {
            val (code, etag) = fetcher(espnUrl(id), old?.etag, tmp)
            if (code == 304 && old != null) SportsSnapshot(id, old.name, old.games, old.teams, now, etag ?: old.etag, old.dataAt).also { write(it) } to true
            else {
                val parsed = tmp.reader().use { SportsParse.espn(id, it) }
                val fresh = parsed.games.associateBy { it.id }
                // A file the feed wrote before our last look at ESPN must not undo what ESPN told us
                val oldIsNewer = old != null && old.dataAt > parsed.feedAt
                val kept = old?.games.orEmpty().filter { (oldIsNewer || it.id !in fresh) && it.start >= now - KEEP_BACK_MS }
                val keptIds = kept.mapTo(HashSet()) { it.id }
                val games = (kept + parsed.games.filter { !oldIsNewer || it.id !in keptIds }).filter { it.start >= now - KEEP_BACK_MS }.sortedBy { it.start }
                val seen = LinkedHashMap<String, SportsTeam>()
                (old?.teams.orEmpty() + games.flatMap { listOfNotNull(it.home, it.away) }.map { it.copy(score = null) }).forEach { if (it.id.isNotEmpty()) seen[it.id] = it }
                SportsSnapshot(id, parsed.leagueName ?: old?.name ?: "", games, seen.values.take(150), now, etag, maxOf(parsed.feedAt, old?.dataAt ?: 0L)).also { write(it) } to true
            }
        } catch (_: Exception) { old to false } finally { tmp.delete() }
    }

    /**
     * Puts games read straight from ESPN (more current than the feed's files) into [id]'s summary, replacing the same games; the summary's data time becomes now.
     * Returns the new summary, or null when there is none to put them in and no games to start one with.
     */
    fun merge(id: String, live: List<SportsGame>, fresh: Boolean = true): SportsSnapshot? {
        if (live.isEmpty()) return read(id)
        val old = read(id); val now = clock()
        val ids = live.mapTo(HashSet()) { it.id }
        val games = ((old?.games.orEmpty().filter { it.id !in ids }) + live).filter { it.start >= now - KEEP_BACK_MS }.sortedBy { it.start }
        val seen = LinkedHashMap<String, SportsTeam>()
        (old?.teams.orEmpty() + live.flatMap { listOfNotNull(it.home, it.away) }.map { it.copy(score = null) }).forEach { if (it.id.isNotEmpty()) seen[it.id] = it }
        return SportsSnapshot(id, old?.name ?: live.first().leagueName, games, seen.values.take(150), old?.updatedAt ?: 0L, old?.etag, if (fresh) now else (old?.dataAt ?: 0L)).also { write(it) }
    }

    // ---- The other small files (the football extras, wrestling and boxing)

    /** The saved copy of a feed file (no network), or null. Quick, but still a disk read: call it off the main thread. */
    fun cachedText(path: String): String? = try { dir?.let { File(it, "raw_${fileName(path)}").takeIf { f -> f.exists() }?.readText() } } catch (_: Exception) { null }

    /** The summary of a league only if it is already in memory (safe on the main thread). */
    fun inMemory(id: String): SportsSnapshot? = synchronized(memory) { memory[id] }

    /** Text of a feed file such as "sportsdb/118.json", kept on disk with its ETag. Same rules as [refresh]: current, or the old copy with false. Blocks. */
    fun text(path: String, maxAgeMs: Long = IDLE_REFRESH_MS): Pair<String?, Boolean> {
        val d = dir ?: return null to false
        val f = File(d, "raw_${fileName(path)}"); val tagFile = File(d, "raw_${fileName(path)}.etag"); val now = clock()
        val have = f.exists()
        if (have && now - f.lastModified() < maxAgeMs) return f.readText() to true
        return try {
            val (code, etag) = fetcher(BASE + path, if (have) tagFile.takeIf { it.exists() }?.readText() else null, f)
            if (code == 304) f.setLastModified(now) else { etag?.let { tagFile.writeText(it) }; prune(f) }
            f.readText() to true
        } catch (_: Exception) { (if (have) f.readText() else null) to false }
    }
}
