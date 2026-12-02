package tv.myliststv.launcher.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** One team stat, side by side ("TOTAL YARDS 214 · 331"); the numbers are for the bars. */
class TeamStat(val label: String, val away: String, val home: String, val awayValue: Double?, val homeValue: Double?)
/** A game's leader: "PASSING · Patrick Mahomes · 22/31, 236 YDS, 1 TD". */
class Performer(val category: String, val name: String, val line: String, val teamId: String?)
/** One earlier meeting of the two teams. */
class Meeting(val dateMs: Long?, val text: String)
/** A team's starting line-up. */
class Lineup(val team: String, val formation: String?, val players: List<String>)

/** Everything beyond the score that ESPN's game summary has: statistics, leaders, earlier meetings, line-ups, weather, referee, attendance, and the chances. */
class GameExtras(
    val stats: List<TeamStat> = emptyList(), val performers: List<Performer> = emptyList(), val meetings: List<Meeting> = emptyList(), val lineups: List<Lineup> = emptyList(),
    val city: String? = null, val tempF: Int? = null, val conditions: String? = null, val referee: String? = null, val attendance: Int? = null,
    val homeWin: Double? = null, val awayWin: Double? = null, val draw: Double? = null,
) {
    val hasInfo get() = city != null || tempF != null || referee != null || attendance != null
    val isEmpty get() = stats.isEmpty() && performers.isEmpty() && meetings.isEmpty() && lineups.isEmpty() && !hasInfo && homeWin == null
}

object SportsExtras {
    private fun JSONObject.s(name: String): String? = optString(name, "").takeIf { it.isNotBlank() && it != "null" }
    private fun JSONArray?.objs(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    /** "54.2%", "24:12", "4-11", "331" as a number for the bars (the first number in "4-11"). */
    fun num(v: String?): Double? {
        val t = v?.trim()?.removeSuffix("%") ?: return null
        Regex("""^(\d+):(\d{2})$""").find(t)?.let { m -> return m.groupValues[1].toDouble() * 60 + m.groupValues[2].toDouble() }
        return Regex("""^-?\d+(?:\.\d+)?""").find(t)?.value?.toDoubleOrNull()
    }

    /** The stats worth a line, per sport, in order (ESPN's own names); others fill in up to six. */
    private fun preferred(sport: String): List<String> = when (sport) {
        "football" -> listOf("totalYards", "netPassingYards", "rushingYards", "turnovers", "possessionTime", "thirdDownEff")
        "soccer" -> listOf("possessionPct", "totalShots", "shotsOnTarget", "wonCorners", "foulsCommitted", "saves")
        "basketball" -> listOf("fieldGoalPct", "threePointFieldGoalPct", "totalRebounds", "assists", "turnovers", "steals")
        "hockey" -> listOf("shotsTotal", "powerPlayGoals", "hits", "blockedShots", "takeaways", "faceoffPercent")
        "baseball" -> listOf("hits", "runs", "errors", "homeRuns", "strikeouts", "walks")
        else -> emptyList()
    }

    fun parse(root: JSONObject, sport: String): GameExtras {
        val teams = root.optJSONObject("boxscore")?.optJSONArray("teams").objs()
        fun home(t: JSONObject) = t.s("homeAway") == "home"
        val homeT = teams.firstOrNull(::home) ?: teams.getOrNull(1); val awayT = teams.firstOrNull { it !== homeT } ?: teams.getOrNull(0)
        val homeId = homeT?.optJSONObject("team")?.s("id")
        var e = GameExtras(
            stats = runCatching { stats(teams, sport) }.getOrDefault(emptyList()),
            performers = runCatching { performers(root) }.getOrDefault(emptyList()),
            meetings = runCatching { meetings(root) }.getOrDefault(emptyList()),
            lineups = runCatching { lineups(root) }.getOrDefault(emptyList()),
        )
        runCatching { e = info(root, e) }
        runCatching { e = odds(root, e) }
        @Suppress("UNUSED_VARIABLE") val unused = homeId + (awayT?.hashCode() ?: 0)
        return e
    }

    private fun stats(teams: List<JSONObject>, sport: String): List<TeamStat> {
        if (teams.size != 2) return emptyList()
        val home = teams.firstOrNull { it.s("homeAway") == "home" } ?: teams[1]; val away = teams.firstOrNull { it !== home } ?: teams[0]
        fun flat(t: JSONObject): Map<String, Pair<String, String>> {
            val out = LinkedHashMap<String, Pair<String, String>>()
            fun add(o: JSONObject) { val name = o.s("name") ?: return; val value = o.s("displayValue") ?: return; out.putIfAbsent(name, (o.s("label") ?: o.s("displayName") ?: name) to value) }
            t.optJSONArray("statistics").objs().forEach { o -> val inner = o.optJSONArray("stats"); if (inner != null) inner.objs().forEach(::add) else add(o) }
            return out
        }
        val h = flat(home); val a = flat(away)
        val keys = preferred(sport).filter { it in h && it in a }.toMutableList()
        if (keys.size < 4) h.keys.filter { it in a && it !in keys }.take(6 - keys.size).forEach { keys += it }
        return keys.take(6).map { k -> val av = a[k]!!.second; val hv = h[k]!!.second; TeamStat((h[k]?.first ?: k).uppercase(Locale.ROOT), av, hv, num(av), num(hv)) }
    }

    private fun performers(root: JSONObject): List<Performer> {
        val perTeam = root.optJSONArray("leaders").objs()
        if (perTeam.isEmpty()) return emptyList()
        val byTeam = perTeam.map { t ->
            val teamId = t.optJSONObject("team")?.s("id")
            t.optJSONArray("leaders").objs().mapNotNull { cat ->
                val top = cat.optJSONArray("leaders").objs().firstOrNull() ?: return@mapNotNull null
                val name = top.optJSONObject("athlete")?.let { it.s("displayName") ?: it.s("shortName") } ?: return@mapNotNull null
                Performer((cat.s("shortDisplayName") ?: cat.s("displayName") ?: cat.s("name") ?: "").uppercase(Locale.ROOT).replace(" YARDS", "").replace("YARDS", "").trim(), name, top.s("displayValue") ?: "", teamId)
            }
        }
        val out = ArrayList<Performer>()
        for (i in 0 until 3) for (list in byTeam) list.getOrNull(i)?.let { out += it }
        return out.distinctBy { it.name + it.category }.take(4)
    }

    private fun meetings(root: JSONObject): List<Meeting> {
        val t = root.optJSONArray("headToHeadGames").objs().firstOrNull() ?: return emptyList()
        val teamId = t.optJSONObject("team")?.s("id"); val teamName = t.optJSONObject("team")?.let { it.s("displayName") ?: it.s("shortDisplayName") } ?: ""
        return t.optJSONArray("events").objs().mapNotNull { e ->
            val opp = e.optJSONObject("opponent"); val oppName = opp?.let { it.s("displayName") ?: it.s("abbreviation") } ?: ""
            val hs = e.s("homeTeamScore"); val asc = e.s("awayTeamScore"); val homeIsTeam = e.s("homeTeamId") == teamId
            val text = if (hs != null && asc != null) (if (homeIsTeam) "$teamName $hs–$asc $oppName" else "$oppName $hs–$asc $teamName") else e.s("score")?.let { "$teamName $it $oppName" } ?: return@mapNotNull null
            Meeting(SportsParse.iso(e.s("gameDate")).takeIf { it > 0 }, text)
        }.take(3)
    }

    private fun lineups(root: JSONObject): List<Lineup> = root.optJSONArray("rosters").objs().mapNotNull { r ->
        val team = r.optJSONObject("team")
        val starters = r.optJSONArray("roster").objs().filter { it.optBoolean("starter", false) }.mapNotNull { p ->
            val n = p.optJSONObject("athlete")?.let { it.s("shortName") ?: it.s("displayName") } ?: return@mapNotNull null
            listOfNotNull(p.s("jersey"), n).joinToString(" ")
        }
        if (starters.size < 5) null else Lineup(team?.let { it.s("displayName") ?: it.s("shortDisplayName") } ?: "", r.s("formation"), starters)
    }.take(2)

    private fun info(root: JSONObject, e: GameExtras): GameExtras {
        val gi = root.optJSONObject("gameInfo") ?: return e
        val addr = gi.optJSONObject("venue")?.optJSONObject("address"); val weather = gi.optJSONObject("weather")
        val refs = gi.optJSONArray("officials").objs()
        val ref = (refs.firstOrNull { it.optJSONObject("position")?.s("name")?.equals("Referee", true) == true } ?: refs.minByOrNull { it.optInt("order", 99) })?.let { it.s("displayName") ?: it.s("fullName") }
        return GameExtras(e.stats, e.performers, e.meetings, e.lineups,
            city = listOfNotNull(addr?.s("city"), addr?.s("state") ?: addr?.s("country")).joinToString(", ").ifBlank { null },
            tempF = weather?.let { w -> if (w.has("temperature")) w.optInt("temperature") else null },
            conditions = weather?.let { it.s("displayValue") },
            referee = ref, attendance = gi.optInt("attendance", 0).takeIf { it > 0 }, homeWin = e.homeWin, awayWin = e.awayWin, draw = e.draw)
    }

    /** ESPN's prediction before the game; its win probability during it. */
    private fun odds(root: JSONObject, e: GameExtras): GameExtras {
        var home: Double? = null; var away: Double? = null; var draw: Double? = null
        root.optJSONObject("predictor")?.let { p ->
            home = p.optJSONObject("homeTeam")?.s("gameProjection")?.toDoubleOrNull(); away = p.optJSONObject("awayTeam")?.s("gameProjection")?.toDoubleOrNull()
            draw = p.s("tieProjection")?.toDoubleOrNull() ?: p.optJSONObject("homeTeam")?.s("tieProjection")?.toDoubleOrNull()
        }
        root.optJSONArray("winprobability").objs().lastOrNull()?.let { last ->
            if (last.has("homeWinPercentage")) {
                val h = last.optDouble("homeWinPercentage") * 100; val t = if (last.has("tiePercentage")) last.optDouble("tiePercentage") * 100 else 0.0
                home = h; draw = t.takeIf { it > 0.5 }; away = (100 - h - t).coerceAtLeast(0.0)
            }
        }
        val h = home; val a = away
        if (draw == null && h != null && a != null && 100 - h - a > 1.0) draw = 100 - h - a
        return GameExtras(e.stats, e.performers, e.meetings, e.lineups, e.city, e.tempF, e.conditions, e.referee, e.attendance, home, away, draw)
    }
}
