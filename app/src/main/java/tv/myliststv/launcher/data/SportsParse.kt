package tv.myliststv.launcher.data

import android.util.JsonReader
import android.util.JsonToken
import org.json.JSONArray
import org.json.JSONObject
import java.io.Reader
import java.io.StringReader

/** Where a game is in its life. OTHER is a postponed, cancelled or suspended one. */
enum class GameState { UPCOMING, LIVE, FINAL, OTHER }

/** One side of a game. [color] is the feed's team colour as an opaque ARGB int, or 0 when it has none. [score] is null until there is one. */
data class SportsTeam(val id: String, val name: String, val abbr: String, val logo: String?, val color: Int, val score: String?, val place: String = "", val record: String = "") {
    fun json(): JSONObject = JSONObject().put("i", id).put("n", name).put("a", abbr).put("l", logo ?: "").put("c", color).put("s", score ?: "").put("r", record)

    companion object {
        fun from(o: JSONObject) = SportsTeam(o.optString("i"), o.optString("n"), o.optString("a"), o.optString("l").ifEmpty { null }, o.optInt("c"), o.optString("s").ifEmpty { null }, "", o.optString("r"))
    }
}

/**
 * One game, race, fight card or event, in the small shape the page keeps (the feed's files hold a lot more). [league] is the key it came from:
 * an ESPN id such as "football/nfl", "db:118" for the football extras, "w:wwe" for wrestling and boxing. A game with no [home] and [away]
 * (golf, racing, wrestling) is shown by its [title].
 */
data class SportsGame(
    val id: String, val league: String, val leagueName: String, val start: Long, val hasTime: Boolean, val state: GameState,
    val home: SportsTeam?, val away: SportsTeam?, val title: String, val status: String,
    val networks: List<String> = emptyList(), val venue: String? = null, val round: String? = null,
) {
    fun json(): JSONObject = JSONObject().put("id", id).put("lg", league).put("ln", leagueName).put("s", start).put("t", hasTime).put("st", state.name)
        .put("ti", title).put("tx", status).put("n", JSONArray(networks)).put("v", venue ?: "").put("r", round ?: "")
        .apply { home?.let { put("h", it.json()) }; away?.let { put("a", it.json()) } }

    companion object {
        fun from(o: JSONObject): SportsGame? = try {
            SportsGame(o.getString("id"), o.getString("lg"), o.optString("ln"), o.getLong("s"), o.optBoolean("t", true), GameState.valueOf(o.optString("st", "UPCOMING")),
                o.optJSONObject("h")?.let(SportsTeam::from), o.optJSONObject("a")?.let(SportsTeam::from), o.optString("ti"), o.optString("tx"),
                o.optJSONArray("n")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty(), o.optString("v").ifEmpty { null }, o.optString("r").ifEmpty { null })
        } catch (_: Exception) { null }
    }
}

/** What an ESPN league file gave: the league's own name (when it says one) and its games, merged over the days and sorted by start. */
class EspnResult(val leagueName: String?, val games: List<SportsGame>, val feedAt: Long = 0L)

/** A league table row of the football extras. */
data class TableRow(val id: String, val name: String, val badge: String?, val pos: Int, val p: Int, val w: Int, val d: Int, val l: Int, val gd: Int, val pts: Int, val form: String, val note: String)

class DbResult(val season: String, val games: List<SportsGame>, val table: List<TableRow>)
class DbTeam(val id: String, val name: String, val badge: String?)
class DbLeague(val id: String, val name: String, val short: String, val badge: String?, val teams: List<DbTeam>)
class Moment(val kind: String, val detail: String, val home: Boolean, val player: String, val assist: String, val min: Int)
class StatLine(val name: String, val home: String, val away: String)
class GameDetail(val moments: List<Moment>, val stats: List<StatLine>)

/**
 * Turns the sports feed's files into [SportsGame]s and the other small models. The feed is unofficial scraped data that can change shape, so every
 * reader skips what it does not know, treats a missing field as empty, and returns an empty result (never throws) for anything it cannot read.
 */
object SportsParse {
    // ---- Small tolerant readers over android.util.JsonReader

    /** A text field, empty when it is missing or null (org.json would give the word "null"). */
    private fun JSONObject.str(k: String) = if (isNull(k)) "" else optString(k)

    private fun JsonReader.str(): String = when (peek()) {
        JsonToken.STRING, JsonToken.NUMBER -> nextString()
        JsonToken.BOOLEAN -> nextBoolean().toString()
        JsonToken.NULL -> { nextNull(); "" }
        else -> { skipValue(); "" }
    }

    private fun JsonReader.num(): Long = str().toDoubleOrNull()?.toLong() ?: 0L

    private fun JsonReader.bool(): Boolean = when (peek()) {
        JsonToken.BOOLEAN -> nextBoolean()
        else -> str().equals("true", true)
    }

    /** Calls [f] with each field name of an object (it must read or skip the value); anything that is not an object is skipped. */
    private fun JsonReader.obj(f: (String) -> Unit) {
        if (peek() != JsonToken.BEGIN_OBJECT) { skipValue(); return }
        beginObject(); while (hasNext()) f(nextName()); endObject()
    }

    private fun JsonReader.arr(f: () -> Unit) {
        if (peek() != JsonToken.BEGIN_ARRAY) { skipValue(); return }
        beginArray(); while (hasNext()) f(); endArray()
    }

    /** An ISO time such as 2026-12-01T01:15Z (seconds and fractions optional, a zone offset optional and taken as UTC when absent) in epoch ms, or 0. */
    fun iso(s: String?): Long {
        val m = ISO.matchEntire(s?.trim() ?: return 0) ?: return 0
        return try {
            val g = m.groupValues
            val cal = java.util.GregorianCalendar(java.util.TimeZone.getTimeZone("UTC")); cal.clear()
            cal.set(g[1].toInt(), g[2].toInt() - 1, g[3].toInt(), g[4].toInt(), g[5].toInt(), g[6].ifEmpty { "0" }.toInt())
            var off = 0L
            if (g[7].length >= 5 && (g[7][0] == '+' || g[7][0] == '-')) off = (g[7].substring(1, 3).toLong() * 60 + g[7].substring(g[7].length - 2).toLong()) * 60_000L * (if (g[7][0] == '-') -1 else 1)
            cal.timeInMillis - off
        } catch (_: Exception) { 0 }
    }
    private val ISO = Regex("""(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2}))?(?:\.\d+)?(Z|[+-]\d{2}:?\d{2})?""")

    /** A feed colour ("bd1c36", no #) as an opaque ARGB int, or 0. */
    fun color(hex: String?): Int = hex?.trim()?.removePrefix("#")?.takeIf { it.length == 6 }?.toIntOrNull(16)?.let { (255 shl 24) or it } ?: 0

    // ---- ESPN league files

    private class Comp { var home = false; var away = false; var id = ""; var name = ""; var abbr = ""; var logo: String? = null; var color = 0; var score: String? = null; var record = "" }
    private class Ev {
        var id = ""; var date = ""; var name = ""; var state = ""; var statusName = ""; var completed = false; var shortDetail = ""; var detail = ""; var clock = ""; var period = 0L
        var venue: String? = null; var round: String? = null; val comps = ArrayList<Comp>(); val nets = LinkedHashSet<String>()
    }

    /** One ESPN league file (the outer file with its days, each holding the scoreboard as a second JSON text). [reader] can be a file's reader: it is read as a stream. */
    fun espn(league: String, reader: Reader): EspnResult {
        val byId = LinkedHashMap<String, Pair<Long, SportsGame>>()
        var leagueName: String? = null
        var feedAt = 0L
        try {
            JsonReader(reader).use { r ->
                r.obj { top ->
                    if (top != "days") { r.skipValue(); return@obj }
                    r.obj { _ ->
                        var fetched = 0L
                        r.obj { f ->
                            when (f) {
                                "fetchedAt" -> { fetched = r.num(); if (fetched > feedAt) feedAt = fetched }
                                "raw" -> { val raw = r.str(); if (raw.isNotEmpty()) { val name = scoreboard(league, raw, fetched, byId); if (name != null && leagueName == null) leagueName = name } }
                                else -> r.skipValue()
                            }
                        }
                    }
                }
            }
        } catch (_: Exception) { }
        return EspnResult(leagueName, byId.values.map { it.second }.sortedBy { it.start }, feedAt)
    }

    fun espn(league: String, json: String) = espn(league, StringReader(json))

    /** The games of one scoreboard text straight from ESPN (the same shape as a day of the feed's files). */
    fun espnGames(league: String, scoreboardText: String): List<SportsGame> {
        val byId = LinkedHashMap<String, Pair<Long, SportsGame>>()
        scoreboard(league, scoreboardText, 0L, byId)
        return byId.values.map { it.second }
    }

    /** One day's scoreboard text. Games already seen under another day (a late game sits under the "wrong" one) keep the copy fetched last. Returns the league's name. */
    private fun scoreboard(league: String, raw: String, fetched: Long, into: MutableMap<String, Pair<Long, SportsGame>>): String? {
        var name: String? = null
        try {
            JsonReader(StringReader(raw)).use { r ->
                r.obj { top ->
                    when (top) {
                        "leagues" -> { var first = true; r.arr { if (first) { first = false; r.obj { f -> if (f == "name") name = r.str().ifEmpty { null } else r.skipValue() } } else r.skipValue() } }
                        "events" -> r.arr {
                            val ev = Ev(); readEvent(r, ev)
                            val g = game(league, name ?: "", ev)
                            if (g != null) { val old = into[g.id]; if (old == null || fetched >= old.first) into[g.id] = fetched to g }
                        }
                        else -> r.skipValue()
                    }
                }
            }
        } catch (_: Exception) { }
        return name
    }

    private fun readStatus(r: JsonReader, e: Ev) = r.obj { f ->
        when (f) {
            "displayClock" -> e.clock = r.str()
            "period" -> e.period = r.num()
            "type" -> r.obj { t ->
                when (t) {
                    "state" -> { val v = r.str(); if (e.state.isEmpty()) e.state = v }
                    "name" -> e.statusName = r.str()
                    "completed" -> e.completed = r.bool()
                    "shortDetail" -> e.shortDetail = r.str()
                    "detail" -> e.detail = r.str()
                    else -> r.skipValue()
                }
            }
            else -> r.skipValue()
        }
    }

    private fun readEvent(r: JsonReader, e: Ev) = r.obj { f ->
        when (f) {
            "id" -> e.id = r.str()
            "date" -> e.date = r.str()
            "name" -> e.name = r.str()
            "status" -> readStatus(r, e)
            "week" -> r.obj { w -> if (w == "number") e.round = r.str().takeIf { it.isNotEmpty() }?.let { "Week $it" } else r.skipValue() }
            "competitions" -> { var first = true; r.arr { if (first) { first = false; readCompetition(r, e) } else r.skipValue() } }
            else -> r.skipValue()
        }
    }

    private fun readCompetition(r: JsonReader, e: Ev) = r.obj { f ->
        when (f) {
            "date" -> if (e.date.isEmpty()) e.date = r.str() else r.skipValue()
            "status" -> if (e.state.isEmpty()) readStatus(r, e) else r.skipValue()
            "venue" -> r.obj { v -> if (v == "fullName") e.venue = r.str().ifEmpty { null } else r.skipValue() }
            "broadcasts" -> r.arr { r.obj { b -> when (b) { "names" -> r.arr { r.str().takeIf { it.isNotBlank() }?.let { n -> e.nets += n.trim() } }; "media" -> r.obj { m -> if (m == "shortName") r.str().takeIf { it.isNotBlank() }?.let { n -> e.nets += n.trim() } else r.skipValue() }; else -> r.skipValue() } } }
            "competitors" -> r.arr { val c = Comp(); readCompetitor(r, c); e.comps += c }
            else -> r.skipValue()
        }
    }

    private fun readCompetitor(r: JsonReader, c: Comp) = r.obj { f ->
        when (f) {
            "homeAway" -> { val v = r.str(); c.home = v == "home"; c.away = v == "away" }
            "score" -> c.score = if (r.peek() == JsonToken.BEGIN_OBJECT) { var v = ""; r.obj { s -> if (s == "displayValue") v = r.str() else r.skipValue() }; v.ifEmpty { null } } else r.str().ifEmpty { null }
            "team" -> r.obj { t ->
                when (t) {
                    "id" -> c.id = r.str()
                    "displayName" -> if (c.name.isEmpty()) c.name = r.str() else r.skipValue()
                    "shortDisplayName" -> { val v = r.str(); if (v.isNotEmpty()) c.name = v }
                    "abbreviation" -> c.abbr = r.str()
                    "color" -> c.color = color(r.str())
                    "logo" -> c.logo = r.str().ifEmpty { null }
                    "logos" -> r.arr { var first = true; r.obj { l -> if (l == "href" && first) { first = false; if (c.logo == null) c.logo = r.str().takeIf { it.startsWith("http") } else r.skipValue() } else r.skipValue() } }
                    else -> r.skipValue()
                }
            }
            "records" -> r.arr { var name = ""; var sum = ""; var type = ""; r.obj { k -> when (k) { "name" -> name = r.str(); "type" -> type = r.str(); "summary" -> sum = r.str(); else -> r.skipValue() } }; if (c.record.isEmpty() && sum.isNotEmpty() && (name.equals("overall", true) || type == "total")) c.record = sum }
            "athlete" -> r.obj { t ->
                when (t) {
                    "displayName" -> if (c.name.isEmpty()) c.name = r.str() else r.skipValue()
                    "shortName" -> { val v = r.str(); if (c.abbr.isEmpty()) c.abbr = v }
                    else -> r.skipValue()
                }
            }
            else -> r.skipValue()
        }
    }

    private fun game(league: String, leagueName: String, e: Ev): SportsGame? {
        val start = iso(e.date)
        if (e.id.isEmpty() || start == 0L) return null
        val nameUp = e.statusName.uppercase()
        val state = when {
            "POSTPONED" in nameUp || "CANCEL" in nameUp || "SUSPENDED" in nameUp || "FORFEIT" in nameUp -> GameState.OTHER
            e.state == "in" -> GameState.LIVE
            e.state == "post" || e.completed -> GameState.FINAL
            else -> GameState.UPCOMING
        }
        val text = when (state) {
            GameState.UPCOMING -> ""
            GameState.LIVE -> e.shortDetail.ifEmpty { e.detail.ifEmpty { if (e.period > 0) "P${e.period} ${e.clock}".trim() else "LIVE" } }
            else -> e.shortDetail.ifEmpty { e.detail.ifEmpty { if (state == GameState.FINAL) "Final" else "Not played" } }
        }
        // Two sides make a game between teams; a field of many (golf, racing) is an event shown by its title.
        val sides = e.comps.takeIf { it.size == 2 }
        val home = sides?.let { s -> s.firstOrNull { it.home } ?: s[0] }
        val away = sides?.let { s -> s.firstOrNull { it.away } ?: s.first { it !== home } }
        fun team(c: Comp?) = c?.let { SportsTeam(it.id, it.name.ifEmpty { it.abbr }, it.abbr.ifEmpty { it.name.take(3).uppercase() }, it.logo, it.color, if (state == GameState.UPCOMING) null else it.score, "", it.record) }
        return SportsGame(e.id, league, leagueName, start, true, state, team(home), team(away), e.name, text, e.nets.toList(), e.venue, e.round)
    }

    // ---- The football extras (FotMob leagues)

    fun index(json: String): List<DbLeague> = try {
        val a = JSONObject(json).getJSONArray("leagues")
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val id = o.str("id").ifEmpty { return@mapNotNull null }
            val teams = o.optJSONArray("teams")?.let { t -> (0 until t.length()).mapNotNull { k -> t.optJSONObject(k)?.let { DbTeam(it.str("id"), it.str("name"), it.str("badge").ifEmpty { null }) } } }.orEmpty()
            DbLeague(id, o.str("name").ifEmpty { id }, o.str("short"), o.str("badge").ifEmpty { null }, teams)
        }
    } catch (_: Exception) { emptyList() }

    /** One extras league: its matches (about 2 weeks back and 6 ahead) and table. [teams] gives badge pictures by team id. */
    fun db(leagueId: String, leagueName: String, teams: Map<String, String?>, json: String): DbResult = try {
        val o = JSONObject(json)
        val key = "db:$leagueId"
        val events = o.optJSONArray("events") ?: JSONArray()
        val games = (0 until events.length()).mapNotNull { i ->
            val e = events.optJSONObject(i) ?: return@mapNotNull null
            val start = iso(e.str("start")); val id = e.str("id")
            if (start == 0L || id.isEmpty()) return@mapNotNull null
            val state = when (e.str("state")) { "in" -> GameState.LIVE; "post" -> GameState.FINAL; else -> GameState.UPCOMING }
            val st = e.str("status")
            val other = st.contains("postp", true) || st.contains("cancel", true) || st.contains("susp", true) || st.contains("aband", true)
            fun side(name: String, tid: String, score: String) = SportsTeam(tid, name, name.take(3).uppercase(), teams[tid] ?: tid.takeIf { it.isNotEmpty() }?.let { "https://images.fotmob.com/image_resources/logo/teamlogo/$it.png" }, 0, score.takeIf { state != GameState.UPCOMING && it.isNotEmpty() && it != "null" })
            val round = e.opt("round")?.toString()?.takeIf { it.isNotEmpty() && it != "null" }?.let { r -> if (r.all { it.isDigit() }) "Round $r" else r }
            SportsGame(id, key, leagueName, start, e.optBoolean("hasTime", true), if (other) GameState.OTHER else state, side(e.str("home"), e.str("homeId"), e.str("hs")), side(e.str("away"), e.str("awayId"), e.str("as")),
                "${e.str("home")} v ${e.str("away")}", if (state == GameState.UPCOMING && !other) "" else st, emptyList(), null, round)
        }.sortedBy { it.start }
        val t = o.optJSONArray("table") ?: JSONArray()
        val table = (0 until t.length()).mapNotNull { i ->
            val r = t.optJSONObject(i) ?: return@mapNotNull null
            TableRow(r.str("id"), r.str("name"), r.str("badge").ifEmpty { null }, r.optInt("pos"), r.optInt("p"), r.optInt("w"), r.optInt("d"), r.optInt("l"), r.optInt("gd"), r.optInt("pts"), r.str("form"), r.str("note"))
        }.sortedBy { it.pos }
        DbResult(o.str("season"), games, table)
    } catch (_: Exception) { DbResult("", emptyList(), emptyList()) }

    /** One played match's key moments and team statistics. */
    fun detail(json: String): GameDetail = try {
        val o = JSONObject(json)
        val m = o.optJSONArray("moments") ?: JSONArray(); val s = o.optJSONArray("stats") ?: JSONArray()
        GameDetail(
            (0 until m.length()).mapNotNull { m.optJSONObject(it) }.map { Moment(it.str("kind"), it.str("detail"), it.optBoolean("home"), it.str("player"), it.str("assist"), it.optInt("min")) },
            (0 until s.length()).mapNotNull { s.optJSONObject(it) }.map { StatLine(it.str("name"), it.str("home").let { v -> if (v == "None") "" else v }, it.str("away").let { v -> if (v == "None") "" else v }) }.filter { it.name.isNotEmpty() },
        )
    } catch (_: Exception) { GameDetail(emptyList(), emptyList()) }

    // ---- Wrestling and boxing

    /** The wrestling and boxing cards: dated events (some with no time of day), not scores. */
    fun wrestling(json: String): List<SportsGame> = try {
        val o = JSONObject(json)
        val names = mapOf("wwe" to "WWE", "aew" to "AEW", "tna" to "TNA", "boxing" to "Boxing")
        val a = o.optJSONArray("events") ?: JSONArray()
        (0 until a.length()).mapNotNull { i ->
            val e = a.optJSONObject(i) ?: return@mapNotNull null
            val start = iso(e.str("start")); val id = e.str("id")
            if (start == 0L || id.isEmpty()) return@mapNotNull null
            val lg = e.str("league").ifEmpty { "other" }
            val where = listOf(e.str("venue"), e.str("city"), e.str("country")).filter { !it.isNullOrBlank() }.joinToString(", ")
            SportsGame(id, "w:$lg", names[lg] ?: lg.uppercase(), start, e.optBoolean("hasTime", true), GameState.UPCOMING, null, null, e.str("name"), "", emptyList(), where.ifEmpty { null }, null)
        }.sortedBy { it.start }
    } catch (_: Exception) { emptyList() }
}
