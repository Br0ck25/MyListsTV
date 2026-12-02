package tv.myliststv.launcher.data

/**
 * What the Sports home rows hold. "On now and next" is what is live or starts within a week; a team's row runs in date order, a few results
 * first and then what is on or next, and opens on the game that is on or next (results are to its left); a league's row is its last two days'
 * results and what is ahead. Pure functions, so they are tested without a screen.
 */
object SportsRows {
    private const val HOUR = 3_600_000L
    private const val DAY = 24 * HOUR
    const val TEAM_RESULTS = 5
    const val LEAGUE_RESULTS = 8
    const val SOON_MAX = 24
    const val HEROES_MAX = 8

    /** A row of games and the place it opens at. */
    class Timeline(val games: List<SportsGame>, val startAt: Int, val atEnd: Boolean = false)

    /** Live games first, then the ones starting soonest. [mine] are the games already limited to what the profile follows. */
    fun soon(mine: List<SportsGame>, now: Long): List<SportsGame> =
        mine.filter { SportsFormat.onNowOrNext(it, now) }.sortedWith(compareBy({ it.state != GameState.LIVE }, { it.start })).take(SOON_MAX)

    /** The big card's games: ones at a set time, live now or starting within the hour before and after. */
    fun heroes(soon: List<SportsGame>, now: Long): List<SportsGame> =
        soon.filter { it.hasTime && (it.state == GameState.LIVE || it.start >= now - HOUR) }.take(HEROES_MAX)

    /** The last [results] results, then every game that is not over; it opens on the first of those (older results wait off to the left), or, with nothing ahead, on the newest result at the right end. */
    fun timeline(games: List<SportsGame>, now: Long, results: Int = TEAM_RESULTS): Timeline {
        val sorted = games.distinctBy { it.id }.sortedBy { it.start }
        val done = sorted.filter { it.state == GameState.FINAL || (it.state == GameState.OTHER && it.start < now) }
        val ids = done.mapTo(HashSet()) { it.id }
        val ahead = sorted.filter { it.id !in ids }
        val past = done.takeLast(results)
        return Timeline(past + ahead, if (ahead.isEmpty()) (past.size - 1).coerceAtLeast(0) else past.size, atEnd = ahead.isEmpty())
    }

    /** A league's games for its row: the last two days' results and what is on or ahead (at most 60, so a busy league stays a row you can get through). */
    fun leagueGames(all: List<SportsGame>, now: Long): List<SportsGame> {
        val recent = all.filter { it.start >= now - 2 * DAY && it.state == GameState.FINAL }
        val ahead = all.filter { it.state == GameState.LIVE || ((it.state == GameState.UPCOMING || it.state == GameState.OTHER) && it.start >= now - 3 * HOUR) }.sortedBy { it.start }.take(60)
        return (recent + ahead).distinctBy { it.id }
    }

    /** The rows in the viewer's own order ("Arrange"): the keys already placed come first, in that order; new ones follow in their natural order; gone ones are dropped. */
    fun order(natural: List<String>, saved: List<String>): List<String> = saved.filter { it in natural }.distinct() + natural.filter { it !in saved }

    /** [list] with the item at [from] moved by [by] places (up is negative), kept inside the list. */
    fun <T> move(list: List<T>, from: Int, by: Int): List<T> {
        if (from !in list.indices) return list
        val to = (from + by).coerceIn(0, list.size - 1)
        return list.toMutableList().also { it.add(to, it.removeAt(from)) }
    }

    /** All events on a day: what is live first (a golf week or race weekend with no time of day goes with them), then what is next by time, then results. */
    fun dayOrder(shown: List<SportsGame>): List<SportsGame> =
        shown.sortedWith(compareBy({ when { it.state == GameState.LIVE && it.hasTime -> 0; it.state == GameState.LIVE -> 1; it.state == GameState.FINAL -> 3; else -> 2 } }, { if (it.state == GameState.FINAL) -it.start else it.start }))

    enum class Stage { LIVE, WEEK, STARTED, UPCOMING, FINAL, STALE }

    /**
     * Where a game really is by the clock, whatever its saved state says: a feed copy can be minutes or hours behind. A game not marked live whose start has passed
     * is STARTED (under way as far as is known) for [STARTED_FOR_MS], and after that STALE (no result came; it is not shown as coming up). One with no time of day goes stale a day after its start.
     */
    fun stage(g: SportsGame, now: Long): Stage = when {
        g.state == GameState.LIVE -> if (g.hasTime) Stage.LIVE else Stage.WEEK
        g.state == GameState.FINAL -> Stage.FINAL
        !g.hasTime -> if (g.start < now - 24 * 3600_000L) Stage.STALE else Stage.UPCOMING
        g.start > now -> Stage.UPCOMING
        g.state == GameState.OTHER -> Stage.STALE   // postponed or cancelled and the time has gone
        g.start > now - STARTED_FOR_MS -> Stage.STARTED
        else -> Stage.STALE
    }

    const val STARTED_FOR_MS = 4 * 3600_000L

    /** Does the game belong on [day] (days from today)? A result shows on the day it was played only, a week-long event with no time of day that is under way shows today. */
    fun onDay(g: SportsGame, day: Int, now: Long, tz: java.util.TimeZone): Boolean =
        if (g.state == GameState.LIVE) day == 0 else SportsFormat.dayOffset(g.start, now, tz) == day
}
