package tv.myliststv.launcher.data

import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SportsEspnTest {
    @After fun reset() { SportsEspn.get = { "" }; SportsEspn.clock = System::currentTimeMillis }

    private fun team(id: String, n: String) = """{"id":"$id","displayName":"City $n","shortDisplayName":"$n","logos":[{"href":"https://x/$id.png"}]}"""
    private fun stat(k: String, v: String) = """{"name":"$k","displayValue":"$v"}"""
    private fun entry(id: String, n: String, vararg s: Pair<String, String>) = """{"team":${team(id, n)},"stats":[${s.joinToString(",") { stat(it.first, it.second) }}]}"""

    @Test fun aSoccerTableHasPlayedWonDrawnLostGoalDifferenceAndPoints() {
        val json = """{"name":"Premier","children":[{"name":"2026-27 English Premier League","standings":{"entries":[
            ${entry("360", "Chelsea", "rank" to "2", "gamesPlayed" to "12", "wins" to "8", "ties" to "2", "losses" to "2", "pointDifferential" to "+9", "points" to "26")},
            ${entry("359", "Arsenal", "rank" to "1", "gamesPlayed" to "12", "wins" to "9", "ties" to "2", "losses" to "1", "pointDifferential" to "+10", "points" to "29")}]}}]}"""
        val s = SportsEspn.parseStandings("soccer/eng.1", json)!!
        assertEquals(listOf("P", "W", "D", "L", "GD", "Pts"), s.headers)
        assertEquals("sorted by rank", listOf("Arsenal", "Chelsea"), s.groups[0].rows.map { it.name })
        assertEquals(listOf("12", "9", "2", "1", "+10", "29"), s.groups[0].rows[0].cells); assertEquals("359", s.groups[0].rows[0].id); assertEquals("https://x/359.png", s.groups[0].rows[0].logo)
    }

    @Test fun anAmericanTableHasOneGroupForEachDivisionInsideItsConference() {
        val json = """{"name":"NFL","children":[{"name":"AFC","children":[
            {"name":"AFC East","standings":{"entries":[${entry("2", "Bills", "playoffSeed" to "1", "wins" to "10", "losses" to "1", "ties" to "0", "winPercent" to ".909")}]}},
            {"name":"AFC West","standings":{"entries":[${entry("12", "Chiefs", "playoffSeed" to "2", "wins" to "9", "losses" to "2", "ties" to "0", "winPercent" to ".818")}]}}]}]}"""
        val s = SportsEspn.parseStandings("football/nfl", json)!!
        assertEquals(listOf("AFC East", "AFC West"), s.groups.map { it.name }); assertEquals(listOf("W", "L", "T", "Pct", "Strk"), s.headers)
        assertEquals(listOf("10", "1", "0", ".909", ""), s.groups[0].rows[0].cells)
    }

    @Test fun aCollegeTeamKeepsItsOverallNumbersNotTheLastSplit() {
        val json = """{"name":"NCAA","children":[{"name":"America East","standings":{"entries":[{"team":${team("1", "Lowell")},"stats":[${stat("wins", "6")},${stat("losses", "3")},${stat("wins", "0")},${stat("losses", "0")}]}]}}]}"""
        val cells = SportsEspn.parseStandings("basketball/mens-college-basketball", json)!!.groups[0].rows[0].cells
        assertEquals(listOf("6", "3"), cells.take(2))
    }

    @Test fun aPageWithNoTableOrBadTextGivesNothing() { assertNull(SportsEspn.parseStandings("soccer/eng.1", """{"children":[]}""")); assertNull(SportsEspn.parseStandings("soccer/eng.1", "nope")) }

    @Test fun onlyTheBigTeamLeaguesHaveStandingsHere() {
        assertTrue(SportsEspn.hasStandings("football/nfl")); assertTrue(SportsEspn.hasStandings("soccer/eng.1")); assertTrue(SportsEspn.hasStandings("hockey/nhl"))
        assertFalse(SportsEspn.hasStandings("racing/f1")); assertFalse(SportsEspn.hasStandings("db:118")); assertFalse(SportsEspn.hasStandings("tennis/atp"))
        assertTrue(SportsEspn.standingsUrl("football/nfl").endsWith("football/nfl/standings?level=3")); assertTrue(SportsEspn.standingsUrl("basketball/nba").endsWith("basketball/nba/standings"))
    }

    private val summary = """{"header":{"competitions":[{"competitors":[
            {"homeAway":"home","score":"38","team":{"abbreviation":"CAR"},"linescores":[{"displayValue":"3"},{"displayValue":"14"},{"displayValue":"14"},{"displayValue":"7"}]},
            {"homeAway":"away","score":"20","team":{"abbreviation":"TB"},"linescores":[{"displayValue":"0"},{"displayValue":"7"},{"displayValue":"13"},{"displayValue":"0"}]}]}]},
        "scoringPlays":[{"type":{"text":"Field Goal Good"},"text":"Ryan Fitzgerald 21 Yd Field Goal","awayScore":0,"homeScore":3,"period":{"number":1},"clock":{"displayValue":"2:17"},"team":{"id":"29"}}],
        "videos":[{"headline":"Hubbard finds pay dirt","duration":37,"thumbnail":"https://t/x.jpg","links":{"mobile":{"href":"https://auth/not-this"},"source":{"href":"https://cdn/clip.mp4"}}},{"headline":"No link","links":{}}]}"""

    @Test fun aGameHasItsPeriodScoresPlaysAndClips() {
        val s = SportsEspn.parseSummary("football/nfl", summary)!!
        assertEquals(listOf("1", "2", "3", "4"), s.labels)
        assertEquals("away first", listOf("TB", "CAR"), s.periods.map { it.abbr }); assertEquals(listOf("0", "7", "13", "0"), s.periods[0].cells); assertEquals("20", s.periods[0].total)
        assertEquals(1, s.plays.size); assertEquals("1", s.plays[0].period); assertEquals("2:17", s.plays[0].clock); assertEquals("29", s.plays[0].teamId); assertEquals("0", s.plays[0].away); assertEquals("3", s.plays[0].home)
        assertEquals(listOf("Hubbard finds pay dirt"), s.videos.map { it.title }); assertEquals("https://cdn/clip.mp4", s.videos[0].url); assertEquals(37, s.videos[0].seconds)
    }

    @Test fun overtimeAndShootoutColumnsAreNamed() {
        assertEquals(listOf("1", "2", "3", "4", "OT", "2OT"), SportsEspn.periodLabels("basketball", 6)); assertEquals(listOf("1", "2", "3", "OT", "SO"), SportsEspn.periodLabels("hockey", 5))
        assertEquals(listOf("1H", "2H"), SportsEspn.periodLabels("soccer", 2)); assertEquals((1..10).map { it.toString() }, SportsEspn.periodLabels("baseball", 10))
    }

    @Test fun hockeyPlaysCanComeFromTheScoringFlagOnAllPlays() {
        val json = """{"header":{"competitions":[{"competitors":[]}]},"plays":[{"text":"shot","scoringPlay":false},{"text":"Goal by X","scoringPlay":true,"period":{"number":1,"displayValue":"1st"},"clock":{"displayValue":"6:17"},"awayScore":0,"homeScore":1,"team":{"id":"27"}}]}"""
        val s = SportsEspn.parseSummary("hockey/nhl", json)!!; assertEquals(listOf("Goal by X"), s.plays.map { it.text }); assertEquals("1st", s.plays[0].period); assertTrue(s.periods.isEmpty())
    }

    @Test fun answersAreKeptBrieflyAndAnOldCopyIsUsedWhenTheNetworkFails() {
        var calls = 0; var now = 1_000_000L; var fail = false
        SportsEspn.clock = { now }; SportsEspn.get = { calls++; if (fail) throw java.io.IOException("offline") else summary }
        assertNotNull(SportsEspn.summary("football/nfl", "1", live = true)); assertNotNull(SportsEspn.summary("football/nfl", "1", live = true)); assertEquals("kept for a moment", 1, calls)
        now += 31_000; fail = true
        assertNotNull("the old copy when offline", SportsEspn.summary("football/nfl", "1", live = true)); assertEquals(2, calls)
        assertNull("nothing known, offline", SportsEspn.summary("football/nfl", "999", live = true))
    }

    @Test fun whereATeamStandsIsNamedByItsGroup() {
        val json = """{"children":[{"name":"2026-27 English Premier League","standings":{"entries":[
            ${entry("359", "Arsenal", "rank" to "1")}, ${entry("360", "Chelsea", "rank" to "2")}, ${entry("361", "Spurs", "rank" to "3")}]}}]}"""
        val s = SportsEspn.parseStandings("soccer/eng.1", json)!!
        assertEquals("3rd in English Premier League", SportsEspn.placeOf(s, "361")); assertEquals("1st in English Premier League", SportsEspn.placeOf(s, "359")); assertNull(SportsEspn.placeOf(s, "999"))
        assertEquals(listOf("1st", "2nd", "3rd", "4th", "11th", "12th", "13th", "21st", "22nd", "101st"), listOf(1, 2, 3, 4, 11, 12, 13, 21, 22, 101).map { SportsEspn.ordinal(it) })
    }

    @Test fun anAmericanTableAlsoHasTheStreak() {
        val json = """{"children":[{"name":"East","standings":{"entries":[${entry("2", "Bills", "playoffSeed" to "1", "wins" to "10", "losses" to "1", "ties" to "0", "winPercent" to ".909", "streak" to "W7")}]}}]}"""
        val s = SportsEspn.parseStandings("football/nfl", json)!!
        assertEquals("Strk", s.headers.last()); assertEquals("W7", s.groups[0].rows[0].cells.last())
    }
}
