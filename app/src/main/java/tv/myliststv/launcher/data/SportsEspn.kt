package tv.myliststv.launcher.data

import org.json.JSONArray
import android.util.JsonReader
import android.util.JsonToken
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

    // ---- The scoreboard of a league now (live scores, more current than the feed's files)

    private val scoreboardMemory = object : LinkedHashMap<String, Pair<Long, List<SportsGame>>>(8, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Pair<Long, List<SportsGame>>>) = size > 6
    }
    private const val SCOREBOARD_FRESH_MS = 10_000L

    /** A league's games as ESPN has them now (about 15 to 20 KB on the wire), kept 10 seconds. Null when ESPN cannot be reached. Blocks. */
    /**
     * ESPN's plain college scoreboard lists only the featured games (the top teams), so a game such as App State against Kentucky, or Monmouth against Lehigh, was
     * never seen live and kept the score from the feed's last file. Asking for every Division I game (basketball group 50, football FBS 80) and a long list brings them in.
     */
    internal fun scoreboardQuery(league: String): String = "?limit=400" + when {
        league.endsWith("mens-college-basketball") || league.endsWith("womens-college-basketball") -> "&groups=50"
        league.endsWith("college-football") -> "&groups=80"
        else -> ""
    }

    fun scoreboard(league: String): List<SportsGame>? {
        val now = clock()
        synchronized(scoreboardMemory) { scoreboardMemory[league]?.takeIf { now - it.first < SCOREBOARD_FRESH_MS }?.let { return it.second } }
        val g = try { SportsParse.espnGames(league, get(STANDINGS.replace("apis/v2", "apis/site/v2") + league + "/scoreboard" + scoreboardQuery(league))) } catch (_: Exception) { null } ?: return null
        synchronized(scoreboardMemory) { scoreboardMemory[league] = now to g }
        return g
    }

    private val scheduleMemory = object : LinkedHashMap<String, Pair<Long, List<SportsGame>>>(8, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Pair<Long, List<SportsGame>>>) = size > 40
    }
    private const val SCHEDULE_FRESH_MS = 20 * 60_000L

    /** One team's season as ESPN lists it (results and what is ahead), about 35 KB on the wire, kept 20 minutes. Null when ESPN cannot be reached. Blocks. */
    fun teamSchedule(league: String, teamId: String): List<SportsGame>? {
        val key = "$league|$teamId"; val now = clock()
        synchronized(scheduleMemory) { scheduleMemory[key]?.takeIf { now - it.first < SCHEDULE_FRESH_MS }?.let { return it.second } }
        val g = try { SportsParse.espnGames(league, get(STANDINGS.replace("apis/v2", "apis/site/v2") + league + "/teams/" + java.net.URLEncoder.encode(teamId, "UTF-8") + "/schedule")) } catch (_: Exception) { null }
            ?: return synchronized(scheduleMemory) { scheduleMemory[key]?.second }
        synchronized(scheduleMemory) { scheduleMemory[key] = now to g }
        return g
    }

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
        "hockey" -> Spec(listOf("GP", "W", "L", "OTL", "Pts", "Strk"), listOf("gamesPlayed", "wins", "losses", "otLosses", "points", "streak"))
        "football" -> Spec(listOf("W", "L", "T", "Pct", "Strk"), listOf("wins", "losses", "ties", "winPercent", "streak"))
        else -> Spec(listOf("W", "L", "Pct", "GB", "Strk"), listOf("wins", "losses", "winPercent", "gamesBehind", "streak"))
    }

    private fun JsonReader.text(): String = when (peek()) {
        JsonToken.STRING, JsonToken.NUMBER -> nextString()
        JsonToken.NULL -> { nextNull(); "" }
        else -> { skipValue(); "" }
    }

    /** One standings entry: the team and the few numbers the table shows, read as a stream (the college files are 6 MB). Null for an entry with no team. */
    private fun entry(r: JsonReader, spec: Spec): Pair<Int, StandRow>? {
        var id = ""; var name = ""; var long = ""; var logo: String? = null
        val by = HashMap<String, String>()
        r.beginObject()
        while (r.hasNext()) when (r.nextName()) {
            "team" -> { r.beginObject(); while (r.hasNext()) when (r.nextName()) {
                "id" -> id = r.text(); "shortDisplayName" -> name = r.text(); "displayName" -> long = r.text()
                "logos" -> { if (r.peek() == JsonToken.BEGIN_ARRAY) { r.beginArray(); var first = true; while (r.hasNext()) { if (first && r.peek() == JsonToken.BEGIN_OBJECT) { first = false; r.beginObject(); while (r.hasNext()) if (r.nextName() == "href") logo = r.text().takeIf { it.startsWith("http") } else r.skipValue(); r.endObject() } else r.skipValue() }; r.endArray() } else r.skipValue() }
                "logo" -> { val v = r.text(); if (logo == null && v.startsWith("http")) logo = v }
                else -> r.skipValue() }
                r.endObject() }
            "stats" -> { r.beginArray(); while (r.hasNext()) { var k = ""; var v = ""; r.beginObject(); while (r.hasNext()) when (r.nextName()) { "name" -> k = r.text(); "displayValue" -> v = r.text(); else -> r.skipValue() }; r.endObject(); if ((k in spec.keys || k == "rank" || k == "playoffSeed") && k !in by) by[k] = v }; r.endArray() }
            else -> r.skipValue()
        }
        r.endObject()
        if (id.isEmpty()) return null
        val order = by["rank"]?.toIntOrNull() ?: by["playoffSeed"]?.toIntOrNull() ?: 9999
        return order to StandRow(id, name.ifEmpty { long }, logo, spec.keys.map { by[it].orEmpty() })
    }

    private fun node(r: JsonReader, spec: Spec, out: MutableList<StandGroup>) {
        var name = ""; var rows: List<StandRow>? = null
        r.beginObject()
        while (r.hasNext()) when (r.nextName()) {
            "name" -> name = r.text()
            "standings" -> { r.beginObject(); while (r.hasNext()) if (r.nextName() == "entries" && r.peek() == JsonToken.BEGIN_ARRAY) { val l = ArrayList<Pair<Int, StandRow>>(); r.beginArray(); while (r.hasNext()) entry(r, spec)?.let { l += it }; r.endArray(); rows = l.sortedBy { it.first }.map { it.second } } else r.skipValue(); r.endObject() }
            "children" -> if (r.peek() == JsonToken.BEGIN_ARRAY) { r.beginArray(); while (r.hasNext()) node(r, spec, out); r.endArray() } else r.skipValue()
            else -> r.skipValue()
        }
        r.endObject()
        rows?.takeIf { it.isNotEmpty() }?.let { out += StandGroup(name, it) }
    }

    /** The table: every node of ESPN's tree that has entries is a group (a division, a conference, the league). Read as a stream. Null when it has none. */
    fun parseStandings(league: String, text: String): Standings? {
        val spec = spec(league); val groups = ArrayList<StandGroup>()
        return try { JsonReader(java.io.StringReader(text)).use { node(it, spec, groups) }; if (groups.isEmpty()) null else Standings(spec.headers, groups) } catch (_: Exception) { null }
    }

    /** "1st", "2nd", "3rd", "11th", "21st". */
    fun ordinal(n: Int): String = n.toString() + (if (n % 100 in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" })

    /** "2nd in AFC East": where a team stands in the group of the table that has it (a season prefix such as "2026-27" is left off), or null. */
    fun placeOf(st: Standings, teamId: String): String? {
        val g = st.groups.firstOrNull { gr -> gr.rows.any { it.id == teamId } } ?: return null
        return ordinal(g.rows.indexOfFirst { it.id == teamId } + 1) + " in " + g.name.replace(Regex("^\\d{4}(?:-\\d{2,4})?\\s+"), "").ifEmpty { "the league" }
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
    class Summary(val labels: List<String>, val periods: List<Period>, val plays: List<Play>, val videos: List<Video>, val homeWin: Double? = null, val extras: GameExtras = GameExtras())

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
        val win = o.optJSONObject("predictor")?.optJSONObject("homeTeam")?.optString("gameProjection")?.toDoubleOrNull()
            ?: o.optJSONArray("winprobability")?.let { a -> a.optJSONObject(a.length() - 1)?.optDouble("homeWinPercentage")?.takeIf { !it.isNaN() }?.times(100) }
        Summary(periodLabels(sport, n), periods, events.map(::play), videos, win, SportsExtras.parse(o, sport))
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

    // ---- A team's players

    class Player(val name: String, val number: String, val position: String, val age: Int?, val height: String, val photo: String?, val group: String)

    fun parseRoster(text: String): List<Player> = try {
        val o = JSONObject(text); val a = o.optJSONArray("athletes") ?: JSONArray()
        fun one(p: JSONObject, group: String) = Player(p.optString("displayName").ifEmpty { p.optString("fullName") }, p.optString("jersey"), p.optJSONObject("position")?.optString("abbreviation").orEmpty(),
            p.optInt("age", 0).takeIf { it > 0 }, p.optString("displayHeight"), p.optJSONObject("headshot")?.optString("href")?.takeIf { it.startsWith("http") }, group)
        val out = ArrayList<Player>()
        for (k in 0 until a.length()) {
            val item = a.optJSONObject(k) ?: continue
            val items = item.optJSONArray("items")
            if (items != null) { val g = item.optString("position").replaceFirstChar { it.uppercase() }; for (m in 0 until items.length()) items.optJSONObject(m)?.let { out += one(it, g) } }
            else out += one(item, item.optJSONObject("position")?.optString("displayName").orEmpty())
        }
        out.filter { it.name.isNotEmpty() }
    } catch (_: Exception) { emptyList() }

    private val rosterMemory = object : LinkedHashMap<String, Pair<Long, List<Player>>>(8, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Pair<Long, List<Player>>>) = size > 10
    }

    /** One team's players, kept six hours. Null when ESPN cannot be reached. Blocks. */
    fun roster(league: String, teamId: String): List<Player>? {
        val key = "$league|$teamId"; val now = clock()
        synchronized(rosterMemory) { rosterMemory[key]?.takeIf { now - it.first < 6 * 3600_000L }?.let { return it.second } }
        val r = try { parseRoster(get(STANDINGS.replace("apis/v2", "apis/site/v2") + league + "/teams/" + java.net.URLEncoder.encode(teamId, "UTF-8") + "/roster")) } catch (_: Exception) { null } ?: return synchronized(rosterMemory) { rosterMemory[key]?.second }
        synchronized(rosterMemory) { rosterMemory[key] = now to r }
        return r
    }
}
