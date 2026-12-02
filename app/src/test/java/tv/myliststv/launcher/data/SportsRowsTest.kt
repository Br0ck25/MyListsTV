package tv.myliststv.launcher.data

import org.junit.Assert.*
import org.junit.Test
import java.util.TimeZone

class SportsRowsTest {
    private val h = 3600_000L
    private val now = SportsParse.iso("2026-12-01T18:00:00Z")
    private val ny = TimeZone.getTimeZone("America/New_York")
    private fun g(id: String, state: GameState, hours: Double, hasTime: Boolean = true, league: String = "x/y", title: String = "t") =
        SportsGame(id, league, "L", now + (hours * h).toLong(), hasTime, state, SportsTeam("1", "Home", "H", null, 0, "1"), SportsTeam("2", "Away", "A", null, 0, "2"), title, "")

    @Test fun onNowAndNextLooksAWeekAheadLiveFirst() {
        val s = SportsRows.soon(listOf(g("late", GameState.UPCOMING, 7 * 24.0), g("far", GameState.UPCOMING, 9 * 24.0), g("next", GameState.UPCOMING, 2.0), g("live", GameState.LIVE, -1.0), g("done", GameState.FINAL, -3.0)), now)
        assertEquals(listOf("live", "next", "late"), s.map { it.id })
    }

    @Test fun aTeamRowKeepsFiveResultsAndOpensOnTheNextGame() {
        val games = (1..8).map { g("r$it", GameState.FINAL, -it * 24.0) } + listOf(g("n1", GameState.UPCOMING, 20.0), g("n2", GameState.UPCOMING, 44.0))
        val t = SportsRows.timeline(games, now)
        assertEquals(5 + 2, t.games.size); assertEquals("n1", t.games[t.startAt].id)
        assertEquals("oldest kept result is 5 days back", "r5", t.games.first().id)
        assertTrue(t.games.take(5).all { it.state == GameState.FINAL })
    }

    @Test fun aTeamRowWithOnlyResultsOpensOnTheLatest() {
        val t = SportsRows.timeline(listOf(g("a", GameState.FINAL, -48.0), g("b", GameState.FINAL, -24.0)), now)
        assertEquals("b", t.games[t.startAt].id)
    }

    @Test fun aLeagueRowHasTheLastTwoDaysAndWhatIsAhead() {
        val all = listOf(g("old", GameState.FINAL, -72.0), g("res", GameState.FINAL, -20.0), g("live", GameState.LIVE, -1.0), g("next", GameState.UPCOMING, 5.0), g("stale", GameState.UPCOMING, -6.0))
        assertEquals(listOf("res", "live", "next"), SportsRows.leagueGames(all, now).map { it.id })
    }

    @Test fun theBigCardHasGamesAtASetTime() {
        val soon = listOf(g("live", GameState.LIVE, -1.0), g("weekly", GameState.LIVE, -30.0, hasTime = false), g("next", GameState.UPCOMING, 3.0))
        assertEquals(listOf("live", "next"), SportsRows.heroes(soon, now).map { it.id })
    }

    @Test fun aDayShowsLiveThenNextThenResults() {
        val o = SportsRows.dayOrder(listOf(g("f1", GameState.FINAL, -5.0), g("u2", GameState.UPCOMING, 4.0), g("w", GameState.LIVE, 0.0, hasTime = false), g("u1", GameState.UPCOMING, 1.0), g("l", GameState.LIVE, -1.0), g("f2", GameState.FINAL, -3.0)))
        assertEquals(listOf("l", "w", "u1", "u2", "f2", "f1"), o.map { it.id })
    }

    @Test fun aWeekLongEventUnderWayShowsTodayOnly() {
        val week = g("golf", GameState.LIVE, -30.0, hasTime = false)
        assertTrue(SportsRows.onDay(week, 0, now, ny)); assertFalse(SportsRows.onDay(week, -1, now, ny))
        assertTrue(SportsRows.onDay(g("x", GameState.UPCOMING, 26.0), 1, now, ny))
    }

    @Test fun sportsComeFromTheLeague() {
        assertEquals("American Football", SportsLeagues.sportOf("football/nfl")); assertEquals("Football", SportsLeagues.sportOf("db:4328")); assertEquals("Fighting", SportsLeagues.sportOf("w:wwe"))
    }

    @Test fun rowsKeepTheViewersOrderAndNewOnesGoLast() {
        assertEquals(listOf("b", "a", "c", "d"), SportsRows.order(listOf("a", "b", "c", "d"), listOf("b", "gone", "a")))
        assertEquals(listOf("a", "b"), SportsRows.order(listOf("a", "b"), emptyList()))
        assertEquals(listOf("b", "a", "c"), SportsRows.move(listOf("a", "b", "c"), 1, -1)); assertEquals(listOf("a", "c", "b"), SportsRows.move(listOf("a", "b", "c"), 1, 1))
        assertEquals("not past the ends", listOf("a", "b", "c"), SportsRows.move(listOf("a", "b", "c"), 0, -1))
    }

    @Test fun aGameThatIsOnShowsTodayEvenIfItStartedBeforeMidnight() {
        val started = g("late", GameState.LIVE, -5.0)   // 1:00 PM in New York on the 1st is "now"; this began at 8 AM... use a clear day-before start
        val lastNight = started.copy(start = now - 20 * h)
        assertTrue(SportsRows.onDay(lastNight, 0, now, ny)); assertFalse(SportsRows.onDay(lastNight, -1, now, ny))
    }
}
