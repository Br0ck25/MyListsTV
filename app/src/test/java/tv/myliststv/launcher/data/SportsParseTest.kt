package tv.myliststv.launcher.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Small hand-written fixtures in the shape of the feed (ESPN scoreboard text inside a day of the outer file). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SportsParseTest {
    private fun comp(side: String, id: String, name: String, abbr: String, score: String?, logo: String? = "https://x/$abbr.png", color: String? = "bd1c36") =
        """{"homeAway":"$side","winner":false,${if (score != null) "\"score\":\"$score\"," else ""}"team":{"id":"$id","displayName":"$name FC","shortDisplayName":"$name","abbreviation":"$abbr",${if (color != null) "\"color\":\"$color\"," else ""}${if (logo != null) "\"logo\":\"$logo\"," else ""}"extra":{"deep":[1,2,{"a":null}]}}}"""

    private fun event(id: String, date: String, state: String, comps: String, detail: String = "", name: String = "A at B", broadcasts: String = "", statusName: String = "STATUS", completed: Boolean = state == "post", clock: String = "0:00") =
        """{"id":"$id","date":"$date","name":"$name","unknownField":{"x":1},"status":{"displayClock":"$clock","period":2,"type":{"name":"$statusName","state":"$state","completed":$completed,"shortDetail":"$detail","detail":"$detail long"}},
            "competitions":[{"id":"$id","venue":{"fullName":"The Arena"},"competitors":[$comps],"broadcasts":[$broadcasts]}]}"""

    private fun scoreboard(vararg events: String, league: String = "Test League") = """{"leagues":[{"name":"$league","logos":[]}],"events":[${events.joinToString(",")}],"provider":{"name":"x"}}"""

    /** The outer file: each day holds the scoreboard as a text (JSON inside JSON), as the feed does. */
    private fun feed(vararg days: Triple<String, Long, String>) = JSONObject().put("source", "ESPN").put("id", "x/y")
        .put("days", JSONObject().also { d -> days.forEach { (k, at, raw) -> d.put(k, JSONObject().put("fetchedAt", at).put("raw", raw).put("liveOrSoon", false)) } }).toString()

    @Test fun anUpcomingGameHasBothTeamsNetworksAndNoScore() {
        val raw = scoreboard(event("1", "2026-12-01T01:15Z", "pre", comp("home", "27", "Buccaneers", "TB", "0") + "," + comp("away", "29", "Panthers", "CAR", "0"), broadcasts = """{"market":"national","names":["ESPN","ABC"]}"""))
        val g = SportsParse.espn("football/nfl", feed(Triple("20261130", 1L, raw))).games.single()
        assertEquals(GameState.UPCOMING, g.state)
        assertEquals("Buccaneers", g.home!!.name); assertEquals("TB", g.home!!.abbr); assertEquals("https://x/TB.png", g.home!!.logo)
        assertNull("a game that has not started has no score", g.home!!.score)
        assertEquals(listOf("ESPN", "ABC"), g.networks); assertEquals("The Arena", g.venue)
        assertTrue(g.start > 0)
        assertEquals(SportsParse.iso("2026-12-01T01:15Z"), g.start)
        assertEquals(0xFFbd1c36.toInt(), g.home!!.color)
    }

    @Test fun aLiveGameShowsItsClockAndScore() {
        val raw = scoreboard(event("2", "2026-12-01T01:15Z", "in", comp("home", "1", "Hawks", "ATL", "55") + "," + comp("away", "2", "Bulls", "CHI", "51"), detail = "3rd - 4:12", clock = "4:12"))
        val g = SportsParse.espn("basketball/nba", feed(Triple("20261201", 1L, raw))).games.single()
        assertEquals(GameState.LIVE, g.state); assertEquals("3rd - 4:12", g.status); assertEquals("55", g.home!!.score); assertEquals("51", g.away!!.score)
    }

    @Test fun aFinalGameAndAPostponedOne() {
        val raw = scoreboard(
            event("3", "2026-11-30T20:00Z", "post", comp("home", "1", "A", "AAA", "2") + "," + comp("away", "2", "B", "BBB", "1"), detail = "FT"),
            event("4", "2026-11-30T21:00Z", "post", comp("home", "3", "C", "CCC", "0") + "," + comp("away", "4", "D", "DDD", "0"), detail = "Postponed", statusName = "STATUS_POSTPONED", completed = false),
        )
        val g = SportsParse.espn("soccer/eng.1", feed(Triple("20261130", 1L, raw))).games
        assertEquals(GameState.FINAL, g[0].state); assertEquals("FT", g[0].status)
        assertEquals(GameState.OTHER, g[1].state); assertEquals("Postponed", g[1].status)
    }

    @Test fun missingLogoColourAndBroadcastsAreFine() {
        val raw = scoreboard(event("5", "2026-12-02T01:00Z", "pre", comp("home", "1", "A", "AAA", null, logo = null, color = null) + "," + comp("away", "2", "B", "BBB", null, logo = null, color = null)))
        val g = SportsParse.espn("x/y", feed(Triple("20261201", 1L, raw))).games.single()
        assertNull(g.home!!.logo); assertEquals(0, g.home!!.color); assertTrue(g.networks.isEmpty())
    }

    @Test fun aFieldOfAthletesIsAnEventShownByItsTitle() {
        val field = (1..5).joinToString(",") { """{"order":$it,"athlete":{"displayName":"Player $it"},"score":"-$it"}""" }
        val g = SportsParse.espn("golf/pga", feed(Triple("20261201", 1L, scoreboard(event("6", "2026-12-03T12:00Z", "in", field, name = "The Open", detail = "Round 2"))))).games.single()
        assertNull(g.home); assertNull(g.away); assertEquals("The Open", g.title); assertEquals(GameState.LIVE, g.state)
    }

    @Test fun twoAthletesWithNoHomeAndAwayAreTwoSides() {
        val two = """{"order":1,"athlete":{"displayName":"Ann Lee","shortName":"A. Lee"},"score":"6"},{"order":2,"athlete":{"displayName":"Bo Kim","shortName":"B. Kim"},"score":"4"}"""
        val g = SportsParse.espn("tennis/wta", feed(Triple("20261201", 1L, scoreboard(event("7", "2026-12-03T12:00Z", "post", two, detail = "Final"))))).games.single()
        assertEquals("Ann Lee", g.home!!.name); assertEquals("Bo Kim", g.away!!.name); assertEquals("6", g.home!!.score)
    }

    @Test fun anEmptyDayAndGarbageGiveNoGamesAndNeverThrow() {
        assertTrue(SportsParse.espn("x", feed(Triple("20261201", 1L, scoreboard()))).games.isEmpty())
        for (bad in listOf("", "not json", "{", "[]", """{"days":5}""", """{"days":{"1":{"raw":"{{{"}}}""", """{"days":{"1":{"raw":7}}}""")) assertTrue(bad, SportsParse.espn("x", bad).games.isEmpty())
        assertTrue(SportsParse.index("garbage").isEmpty()); assertTrue(SportsParse.wrestling("[").isEmpty()); assertTrue(SportsParse.db("1", "x", emptyMap(), "{").games.isEmpty()); assertTrue(SportsParse.detail("nope").moments.isEmpty())
    }

    @Test fun daysAreMergedSortedAndDuplicatesKeepTheLatestFetch() {
        // The feed files games under the US Eastern day, so a late game can sit under the "wrong" day, and a game on a day boundary under two.
        val a = scoreboard(event("10", "2026-12-01T03:30Z", "in", comp("home", "1", "A", "AAA", "1") + "," + comp("away", "2", "B", "BBB", "0"), detail = "1st"))
        val b = scoreboard(event("10", "2026-12-01T03:30Z", "post", comp("home", "1", "A", "AAA", "3") + "," + comp("away", "2", "B", "BBB", "2"), detail = "Final"),
            event("11", "2026-11-30T23:00Z", "post", comp("home", "3", "C", "CCC", "1") + "," + comp("away", "4", "D", "DDD", "1"), detail = "Final"))
        val r = SportsParse.espn("x/y", feed(Triple("20261130", 100L, a), Triple("20261201", 200L, b)))
        assertEquals(listOf("11", "10"), r.games.map { it.id })
        assertEquals("the copy fetched last wins", GameState.FINAL, r.games[1].state); assertEquals("3", r.games[1].home!!.score)
        assertEquals("Test League", r.leagueName)
        // Same result whichever day the file lists first.
        assertEquals(GameState.FINAL, SportsParse.espn("x/y", feed(Triple("20261201", 200L, b), Triple("20261130", 100L, a))).games.last().state)
    }

    @Test fun isoTimesInTheFormsTheFeedUses() {
        val t = SportsParse.iso("2026-12-01T01:15:00Z")
        assertEquals(t, SportsParse.iso("2026-12-01T01:15Z")); assertEquals(t, SportsParse.iso("2026-12-01T01:15:00.000Z")); assertEquals(t, SportsParse.iso("2026-12-01T02:15:00+01:00"))
        assertEquals(0L, SportsParse.iso("soon")); assertEquals(0L, SportsParse.iso(null))
        assertEquals(0, SportsParse.color("nothex")); assertEquals(0xFF000000.toInt(), SportsParse.color("000000"))
    }

    @Test fun aGameSurvivesTheCacheRoundTrip() {
        val g = SportsParse.espn("football/nfl", feed(Triple("20261130", 1L, scoreboard(event("1", "2026-12-01T01:15Z", "post", comp("home", "27", "Bucs", "TB", "20") + "," + comp("away", "29", "Panthers", "CAR", "38"), detail = "Final", broadcasts = """{"names":["ESPN"]}""")))))
        val one = g.games.single()
        assertEquals(one, SportsGame.from(JSONObject(one.json().toString())))
    }

    @Test fun theFootballExtrasLeagueTableAndMatchDetail() {
        val json = """{"id":"118","season":"2026/2027","events":[
            {"id":"9","hasTime":true,"start":"2026-11-30T15:00:00Z","home":"Gandzasar","away":"Alashkert FC","homeId":"1","awayId":"2","state":"post","round":15,"status":"FT","hs":"0","as":"6"},
            {"id":"10","hasTime":false,"start":"2026-12-05T00:00:00Z","home":"A","away":"B","homeId":"3","awayId":"4","state":"pre","round":16,"status":"","hs":"","as":""}],
            "table":[{"id":"2","name":"Alashkert FC","pos":2,"p":15,"w":10,"d":5,"l":0,"gd":23,"pts":35,"form":"WWWDW","note":"Playoff"},{"id":"1","name":"Gandzasar","pos":1,"p":15,"w":13,"d":1,"l":1,"gd":27,"pts":40,"form":"LWWWW","note":""}]}"""
        val r = SportsParse.db("118", "Armenia Premier League", mapOf("1" to "https://b/1.png"), json)
        assertEquals("2026/2027", r.season); assertEquals(listOf("9", "10"), r.games.map { it.id })
        assertEquals("6", r.games[0].away!!.score); assertEquals("https://b/1.png", r.games[0].home!!.logo); assertEquals("Round 15", r.games[0].round)
        assertNull("no score before a match", r.games[1].home!!.score); assertFalse(r.games[1].hasTime)
        assertEquals(listOf(1, 2), r.table.map { it.pos })
        val d = SportsParse.detail("""{"moments":[{"kind":"Goal","detail":"","home":false,"player":"X Y","assist":"","min":7}],"stats":[{"name":"Possession","home":"225 (76%)","away":"None"}]}""")
        assertEquals("X Y", d.moments.single().player); assertEquals("", d.stats.single().away)
    }

    @Test fun theIndexAndTheWrestlingCards() {
        val i = SportsParse.index("""{"leagues":[{"id":"118","name":"Armenia Premier League","short":"APL","badge":"https://b/118.png","teams":[{"id":"1","name":"Noah","badge":"https://b/t1.png"}],"extra":1},{"name":"no id"}]}""")
        assertEquals(1, i.size); assertEquals("Noah", i[0].teams.single().name)
        val w = SportsParse.wrestling("""{"events":[{"id":"a","name":"Raw","league":"wwe","start":"2026-12-05T00:30:00Z","hasTime":true,"venue":"Arena","city":"Town","country":null},{"id":"b","name":"Big Fight","league":"boxing","start":"2026-12-06T00:00:00Z","hasTime":false,"venue":null,"city":null,"country":null},{"id":"c","start":"bad"}]}""")
        assertEquals(listOf("a", "b"), w.map { it.id }); assertEquals("WWE", w[0].leagueName); assertEquals("Arena, Town", w[0].venue); assertFalse(w[1].hasTime); assertNull(w[1].venue)
    }

    @Test fun aTeamsRecordIsReadFromItsOverallRecord() {
        val withRecord = """{"homeAway":"home","score":"0","team":{"id":"7","shortDisplayName":"Pacers","abbreviation":"IND"},"records":[{"name":"Home","type":"home","summary":"4-7"},{"name":"overall","type":"total","summary":"6-14"}]}"""
        val raw = scoreboard(event("9", "2026-12-01T01:15Z", "pre", withRecord + "," + comp("away", "2", "Bulls", "CHI", "0")))
        val g = SportsParse.espn("basketball/nba", feed(Triple("20261130", 1L, raw))).games.single()
        assertEquals("6-14", g.home!!.record); assertEquals("a team with no record", "", g.away!!.record)
        assertEquals("kept in the saved copy", "6-14", SportsGame.from(g.json())!!.home!!.record)
    }
}
