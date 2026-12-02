package tv.myliststv.launcher.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * What the shared sports feed does not hold, read from ESPN's public site API when it is wanted (CLAUDE.md rule 5): a league's standings for the big
 * leagues, and for one game its period scores, scoring plays and highlight clips. Nothing is fetched until a table or a game is opened; every answer is
 * read once, kept briefly in memory (never on disk) and thrown away, so it costs a few hundred KB of traffic and no storage. Call off the main thread.
 */
object SportsEspn {
    private const val STANDINGS = "https://site.api.espn.com/apis/v2/sports/"
    private const val SUMMARY = "https://site.web.api.espn.com/apis/site/v2/sports/"
    private const val STANDINGS_FRESH_MS = 30 * 60_000L
    private const val LIVE_FRESH_MS = 30_000L
    private const val DONE_FRESH_MS = 10 * 60_000L

    /** How a page is read: the address to its text. Tests replace it. */
    @Volatile var get: (String) -> String = { url -> Http.fetchBlocking(url, 10_000, 20_000, mapOf("User-Agent" to "Mozilla/5.0")) }
    @Volatile var clock: () -> Long = System::currentTimeMillis

    // ---- Standings

    class StandRow(val id: String, val name: String, val logo: String?, val cells: List<String>)
    class StandGroup(val name: String, val rows: List<StandRow>)
    class Standings(val headers: List<String>, val groups: List<StandGroup>)

    private val SPORTS = setOf("football", "basketball", "baseball", "hockey", "soccer")
    fun hasStandings(league: String) = !league.startsWith(SportsLeagues.DB) && league.substringBefore('/') in SPORTS && SportsLeagues.find(league) != null

    fun standingsUrl(league: String) = STANDINGS + league + "/standings" + (if (league == "football/nfl" || league == "baseball/mlb") "?level=3" else "")

    private class Spec(val headers: List<String>, val keys: List<String>)
    private fun spec(league: String) = when (league.substringBefore('/')) {
        "soccer" -> Spec(listOf("P", "W", "D", "L", "GD", "Pts"), listOf("gamesPlayed", "wins", "ties", "losses", "pointDifferential", "points"))
        "hockey" -> Spec(listOf("GP", "W", "L", "OTL", "Pts"), listOf("gamesPlayed", "wins", "losses", "otLosses", "points"))
        "football" -> Spec(listOf("W", "L", "T", "Pct"), listOf("wins", "losses", "ties", "winPercent"))
        else -> Spec(listOf("W", "L", "Pct", "GB"), listOf("wins", "losses", "winPercent", "gamesBehind"))
    }

    private fun logoOf(team: JSONObject): String? = team.optJSONArray("logos")?.optJSONObject(0)?.optString("href")?.takeIf { it.startsWith("http") } ?: team.optString("logo").takeIf { it.startsWith("http") }

    /** The table: every node of ESPN's tree that has entries is a group (a division, a conference, the league). Null when it has none. */
    fun parseStandings(league: String, text: String): Standings? {
        val spec = spec(league); val groups = ArrayList<StandGroup>()
        fun walk(n: JSONObject) {
            val entries = n.optJSONObject("standings")?.optJSONArray("entries")
            if (entries != null && entries.length() > 0) {
                val rows = (0 until entries.length()).mapNotNull { entries.optJSONObject(it) }.mapNotNull { e ->
                    val team = e.optJSONObject("team") ?: return@mapNotNull null
                    val stats = e.optJSONArray("stats") ?: JSONArray()
                    val by = (0 until stats.length()).mapNotNull { stats.optJSONObject(it) }.associateBy { it.optString("name") }
                    fun v(k: String) = by[k]?.optString("displayValue").orEmpty()
                    val order = by["rank"]?.optString("displayValue")?.toIntOrNull() ?: by["playoffSeed"]?.optString("displayValue")?.toIntOrNull() ?: 9999
                    order to StandRow(team.optString("id"), team.optString("shortDisplayName").ifEmpty { team.optString("displayName") }, logoOf(team), spec.keys.map { v(it) })
                }.sortedBy { it.first }.map { it.second }
                if (rows.isNotEmpty()) groups += StandGroup(n.optString("name"), rows)
            }
            n.optJSONArray("children")?.let { c -> for (i in 0 until c.length()) c.optJSONObject(i)?.let(::walk) }
        }
        return try { walk(JSONObject(text)); if (groups.isEmpty()) null else Standings(spec.headers, groups) } catch (_: Exception) { null }
    }

    private val standingsMemory = object : LinkedHashMap<String, Pair<Long, Standings>>(8, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Pair<Long, Standings>>) = size > 6
    }

    /** A league's standings (kept 30 minutes in memory), or null when ESPN cannot be reached or has none. Blocks. */
    fun standings(league: String): Standings? {
        val now = clock()
        synchronized(standingsMemory) { standingsMemory[league]?.takeIf { now - it.first < STANDINGS_FRESH_MS }?.let { return it.second } }
        val s = try { parseStandings(league, get(standingsUrl(league))) } catch (_: Exception) { null } ?: return synchronized(standingsMemory) { standingsMemory[league]?.second }
        synchronized(standingsMemory) { standingsMemory[league] = now to s }
        return s
    }

    // ---- One game: period scores, scoring plays, highlight clips

    class Period(val abbr: String, val cells: List<String>, val total: String)
    class Play(val period: String, val clock: String, val text: String, val teamId: String, val away: String, val home: String)
    class Video(val title: String, val url: String, val thumb: String?, val seconds: Int)
    class Summary(val labels: List<String>, val periods: List<Period>, val plays: List<Play>, val videos: List<Video>)

    /** Column labels for [n] periods of a game in [sport]: 1 2 3 4 then OT, 2OT; hockey 1 2 3 OT SO; baseball innings; soccer halves. */
    fun periodLabels(sport: String, n: Int): List<String> {
        val regular = when (sport) { "hockey" -> 3; "soccer" -> 2; "baseball" -> n.coerceAtLeast(9); else -> 4 }
        return (1..n).map { i ->
            when {
                i <= regular -> if (sport == "soccer") (if (i == 1) "1H" else "2H") else i.toString()
                sport == "hockey" && i == 5 -> "SO"
                i - regular == 1 -> "OT"
                else -> "${i - regular}OT"
            }
        }
    }

    private fun clipUrl(v: JSONObject): String? {
        val src = v.optJSONObject("links")?.optJSONObject("source") ?: return null
        return listOf(src.optJSONObject("HD")?.optString("href"), src.optJSONObject("full")?.optString("href"), src.optString("href").takeIf { it.isNotEmpty() })
            .firstOrNull { it != null && it.startsWith("http") }
    }

    private fun play(p: JSONObject) = Play(
        p.optJSONObject("period")?.optString("displayValue")?.ifEmpty { null } ?: p.optJSONObject("period")?.optString("number").orEmpty(),
        p.optJSONObject("clock")?.optString("displayValue").orEmpty(), p.optString("text"), p.optJSONObject("team")?.optString("id").orEmpty(), p.optString("awayScore"), p.optString("homeScore"))

    fun parseSummary(league: String, text: String): Summary? = try {
        val o = JSONObject(text); val sport = league.substringBefore('/')
        val comps = o.optJSONObject("header")?.optJSONArray("competitions")?.optJSONObject(0)?.optJSONArray("competitors") ?: JSONArray()
        val cs = (0 until comps.length()).mapNotNull { comps.optJSONObject(it) }.sortedBy { if (it.optString("homeAway") == "away") 0 else 1 }
        val n = cs.maxOfOrNull { it.optJSONArray("linescores")?.length() ?: 0 } ?: 0
        val periods = if (n == 0) emptyList() else cs.map { c ->
            val ls = c.optJSONArray("linescores") ?: JSONArray()
            Period(c.optJSONObject("team")?.optString("abbreviation").orEmpty(), (0 until n).map { ls.optJSONObject(it)?.optString("displayValue").orEmpty().ifEmpty { "-" } }, c.optString("score"))
        }
        val sp = o.optJSONArray("scoringPlays")
        val raw = if (sp != null && sp.length() > 0) (0 until sp.length()).mapNotNull { sp.optJSONObject(it) }
            else o.optJSONArray("plays")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optBoolean("scoringPlay") } }.orEmpty()
        val key = o.optJSONArray("keyEvents")
        val events = if (raw.isNotEmpty()) raw else key?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optJSONObject("type")?.optString("text").orEmpty().let { t -> t.contains("Goal", true) || t.contains("Card", true) } } }.orEmpty()
        val vs = o.optJSONArray("videos")
        val videos = vs?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { v -> clipUrl(v)?.let { u -> Video(v.optString("headline"), u, v.optString("thumbnail").takeIf { it.startsWith("http") }, v.optInt("duration")) } } }.orEmpty()
        Summary(periodLabels(sport, n), periods, events.map(::play), videos)
    } catch (_: Exception) { null }

    private val summaryMemory = object : LinkedHashMap<String, Pair<Long, Summary>>(8, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Pair<Long, Summary>>) = size > 6
    }

    /** One game's extras: kept 30 seconds while it is live, 10 minutes otherwise. Null when ESPN cannot be reached or does not know the game. Blocks. */
    fun summary(league: String, id: String, live: Boolean): Summary? {
        val key = "$league|$id"; val now = clock(); val fresh = if (live) LIVE_FRESH_MS else DONE_FRESH_MS
        synchronized(summaryMemory) { summaryMemory[key]?.takeIf { now - it.first < fresh }?.let { return it.second } }
        val s = try { parseSummary(league, get(SUMMARY + league + "/summary?event=" + java.net.URLEncoder.encode(id, "UTF-8"))) } catch (_: Exception) { null } ?: return synchronized(summaryMemory) { summaryMemory[key]?.second }
        synchronized(summaryMemory) { summaryMemory[key] = now to s }
        return s
    }
}
