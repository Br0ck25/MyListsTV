package tv.myliststv.launcher.data

import org.junit.Assert.*
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

class SportsFormatTest {
    private val ny = TimeZone.getTimeZone("America/New_York")
    private val tokyo = TimeZone.getTimeZone("Asia/Tokyo")
    private val now = SportsParse.iso("2026-12-01T18:00:00Z")   // 1:00 PM in New York, 3:00 AM on the 2nd in Tokyo

    private fun team(score: String?) = SportsTeam("1", "Name", "NAM", null, 0, score)
    private fun game(state: GameState, start: String = "2026-12-01T20:00:00Z", status: String = "", hasTime: Boolean = true, hs: String? = "3", away: String? = "1") =
        SportsGame("g", "x/y", "L", SportsParse.iso(start), hasTime, state, team(hs), team(away), "t", status, listOf("ESPN", "ABC"))

    private val time = { ms: Long -> java.text.SimpleDateFormat("h:mm a", Locale.US).also { it.timeZone = ny }.format(ms) }

    @Test fun theStartTimeIsInTheViewersZoneAndNamesTheDay() {
        assertEquals("Today 3:00 PM", SportsFormat.whenText(game(GameState.UPCOMING), now, ny, time, Locale.US))
        assertEquals("Tomorrow 3:00 PM", SportsFormat.whenText(game(GameState.UPCOMING, "2026-12-02T20:00:00Z"), now, ny, time, Locale.US))
        assertEquals("Yesterday 3:00 PM", SportsFormat.whenText(game(GameState.UPCOMING, "2026-11-30T20:00:00Z"), now, ny, time, Locale.US))
        val early = SportsParse.iso("2026-12-01T10:00:00Z")   // 5:00 AM on the 1st in New York, 7:00 PM on the 1st in Tokyo, where it is already the 2nd
        assertEquals(0, SportsFormat.dayOffset(early, now, ny)); assertEquals("the same instant is another day in Tokyo", -1, SportsFormat.dayOffset(early, now, tokyo))
        assertEquals("Fri", SportsFormat.dayName(SportsParse.iso("2026-12-04T20:00:00Z"), now, ny, Locale.US))
        assertEquals("Dec 20", SportsFormat.dayName(SportsParse.iso("2026-12-20T20:00:00Z"), now, ny, Locale.US))
    }

    @Test fun aGameWithNoTimeOfDayShowsOnlyItsDate() {
        assertEquals("Sun, Dec 6", SportsFormat.whenText(game(GameState.UPCOMING, "2026-12-06T12:00:00Z", hasTime = false), now, ny, time, Locale.US))
    }

    @Test fun theStateLineHasNeverAScore() {
        assertEquals("LIVE · 3rd - 4:12", SportsFormat.stateText(game(GameState.LIVE, status = "3rd - 4:12"), now, ny, time))
        assertEquals("LIVE", SportsFormat.stateText(game(GameState.LIVE), now, ny, time))
        assertEquals("Final/OT", SportsFormat.stateText(game(GameState.FINAL, status = "Final/OT"), now, ny, time))
        assertEquals("Postponed", SportsFormat.stateText(game(GameState.OTHER, status = "Postponed"), now, ny, time))
    }

    @Test fun hiddenScoresLeaveNoScoreAndUpcomingGamesHaveNone() {
        val live = game(GameState.LIVE)
        assertEquals("3", SportsFormat.score(live.home, live, hide = false)); assertEquals("", SportsFormat.score(live.home, live, hide = true))
        assertEquals("", SportsFormat.score(game(GameState.UPCOMING, hs = "0").home, game(GameState.UPCOMING, hs = "0"), hide = false))
        assertEquals("", SportsFormat.score(null, live, false))
    }

    @Test fun theFooterNamesTheNetworkAndThePlayDayOfAFinishedGame() {
        assertEquals("ESPN, ABC", SportsFormat.footer(game(GameState.UPCOMING), now, ny))
        assertEquals("Yesterday · ESPN, ABC", SportsFormat.footer(game(GameState.FINAL, "2026-11-30T20:00:00Z"), now, ny))
        assertEquals("The Arena", SportsFormat.footer(game(GameState.UPCOMING).copy(networks = emptyList(), venue = "The Arena"), now, ny))
    }

    @Test fun aTeamColourTintsOnlyWhenItShowsOnTheBackground() {
        val black = 0xFF000000.toInt()
        assertEquals("the theme colour when the team has none", 0, SportsFormat.tint(0, black))
        assertEquals("too dark to see", 0, SportsFormat.tint(0xFF0a0a0a.toInt(), black)); assertEquals("a team's black", 0, SportsFormat.tint(black, black))
        assertEquals(0xFFbd1c36.toInt(), SportsFormat.tint(0xFFbd1c36.toInt(), black))
    }

    @Test fun updatedAgoReadsPlainly() {
        assertEquals("Updated just now", SportsFormat.updated(now, now + 20_000)); assertEquals("Updated 5 min ago", SportsFormat.updated(now, now + 5 * 60_000))
        assertEquals("Updated 3 h ago", SportsFormat.updated(now, now + 3 * 3600_000)); assertEquals("Updated 2 days ago", SportsFormat.updated(now, now + 49 * 3600_000)); assertEquals("", SportsFormat.updated(0, now))
    }

    @Test fun oldGamesAreNeverOnNowAndNext() {
        val h = 3600_000L
        fun at(hoursFromNow: Double) = SportsParse.iso("2026-12-01T18:00:00Z") + (hoursFromNow * h).toLong()
        fun g(state: GameState, hoursFromNow: Double) = game(state).copy(start = at(hoursFromNow))
        // The feed still says "not started" or "live" for games that began hours ago
        assertFalse(SportsFormat.onNowOrNext(SportsFormat.fresh(g(GameState.UPCOMING, -5.0), now), now))
        assertFalse(SportsFormat.onNowOrNext(SportsFormat.fresh(g(GameState.LIVE, -9.0), now), now))
        assertEquals(GameState.FINAL, SportsFormat.fresh(g(GameState.LIVE, -9.0), now).state)
        assertEquals(GameState.FINAL, SportsFormat.fresh(g(GameState.UPCOMING, -5.0), now).state)
        // One that should have started an hour ago stays "not started" (ESPN is asked for the truth), and is not offered as on now
        assertEquals(GameState.UPCOMING, SportsFormat.fresh(g(GameState.UPCOMING, -1.0), now).state)
        assertFalse(SportsFormat.onNowOrNext(SportsFormat.fresh(g(GameState.UPCOMING, -1.0), now), now))
        assertTrue(SportsFormat.onNowOrNext(g(GameState.LIVE, -2.0), now)); assertTrue(SportsFormat.onNowOrNext(g(GameState.UPCOMING, 5.0), now))
        assertTrue(SportsFormat.onNowOrNext(g(GameState.UPCOMING, 40.0), now)); assertFalse(SportsFormat.onNowOrNext(g(GameState.UPCOMING, 9 * 24.0), now)); assertFalse(SportsFormat.onNowOrNext(g(GameState.FINAL, -1.0), now))
        // A game that is just about to start still shows
        assertTrue(SportsFormat.onNowOrNext(g(GameState.UPCOMING, -0.1), now))
    }

    private fun live(league: String, status: String) = game(GameState.LIVE, status = status).copy(league = league, status = status)

    @Test fun howFarThroughALiveGameIsReadFromItsClock() {
        assertEquals(0.0f + 0.25f * (1 - 3.7f / 12f) + 0.75f, SportsFormat.progress(live("basketball/nba", "4th - 3:42"))!!, 0.02f)
        assertEquals(0.5f, SportsFormat.progress(live("basketball/nba", "Halftime"))!!, 0.001f)
        assertEquals(1f, SportsFormat.progress(live("hockey/nhl", "OT 2:00"))!!, 0.001f)
        assertEquals("a quarter of the way", 0.25f, SportsFormat.progress(live("football/nfl", "2nd - 15:00"))!!, 0.01f)
        assertEquals("men's college basketball is two halves", 0.5f * (1 - 17.1f / 20f), SportsFormat.progress(live("basketball/mens-college-basketball", "1st Half 17:06"))!!, 0.02f)
        assertEquals(67f / 90f, SportsFormat.progress(live("soccer/eng.1", "67'"))!!, 0.01f)
        assertEquals(4f / 9f, SportsFormat.progress(live("baseball/mlb", "Top 5th"))!!, 0.01f)
        assertNull("a game that is not live", SportsFormat.progress(game(GameState.UPCOMING))); assertNull("a sport it cannot tell", SportsFormat.progress(live("golf/pga", "Round 2")))
    }
}
