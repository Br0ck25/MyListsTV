package tv.myliststv.launcher.data

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SportsDataTest {
    @get:Rule val tmp = TemporaryFolder()
    private var now = 1_000_000_000_000L
    private val asked = ArrayList<Pair<String, String?>>()
    private var body = ""
    private var fail = false

    private fun game(id: String, date: String, state: String, score: Int = 0) =
        """{"id":"$id","date":"$date","name":"A at B","status":{"type":{"state":"$state","shortDetail":"x"}},"competitions":[{"competitors":[{"homeAway":"home","score":"$score","team":{"id":"1","abbreviation":"AAA","displayName":"A"}},{"homeAway":"away","score":"0","team":{"id":"2","abbreviation":"BBB","displayName":"B"}}]}]}"""

    private fun feed(vararg events: String) = JSONObject().put("days", JSONObject().put("20260101", JSONObject().put("fetchedAt", 1).put("raw", """{"leagues":[{"name":"League"}],"events":[${events.joinToString(",")}]}"""))).toString()

    @Before fun setUp() {
        SportsData.init(tmp.newFolder("sports"))
        SportsData.clock = { now }
        SportsData.fetcher = { url, etag, to ->
            asked += url to etag
            if (fail) throw java.io.IOException("offline")
            if (etag == "v1" && body.isNotEmpty() && !body.startsWith("changed")) 304 to etag else { to.writeText(body.removePrefix("changed")); 200 to "v1" }
        }
    }
    @After fun tearDown() { SportsData.fetcher = Http::fetchConditional; SportsData.clock = System::currentTimeMillis }

    private fun at(ms: String) = SportsParse.iso(ms)

    @Test fun fileNamesTurnRunsOfNonLettersIntoOneUnderscore() {
        assertEquals("football_nfl", SportsData.fileName("football/nfl")); assertEquals("soccer_eng_1", SportsData.fileName("soccer/eng.1"))
        assertEquals("football_college_football", SportsData.fileName("football/college-football"))
        assertTrue(SportsData.espnUrl("soccer/eng.1").endsWith("/espn/soccer_eng_1.json")); assertTrue(SportsData.espnUrl("x").startsWith(SportsData.BASE))
    }

    @Test fun theSecondLookAsksWithTheEtagAndAnUnchangedFileIsNotReadAgain() {
        body = feed(game("1", "2026-01-01T20:00Z", "pre"))
        now = at("2026-01-01T12:00Z")
        val (s1, ok1) = SportsData.refresh("football/nfl")
        assertTrue(ok1); assertEquals(1, s1!!.games.size); assertEquals("League", s1.name); assertNull("the first ask has no etag", asked[0].second)
        now += SportsData.IDLE_REFRESH_MS - 1
        SportsData.refresh("football/nfl"); assertEquals("not asked again inside the refresh time", 1, asked.size)
        now += 2
        val (s2, ok2) = SportsData.refresh("football/nfl")
        assertTrue(ok2); assertEquals("v1", asked[1].second); assertEquals("an unchanged file answers 304 and the same games", 1, s2!!.games.size); assertEquals(now, s2.updatedAt)
    }

    @Test fun aLeagueWithALiveGameIsLookedAtAfterAMinute() {
        body = feed(game("1", "2026-01-01T20:00Z", "in", 3)); now = at("2026-01-01T20:30Z")
        SportsData.refresh("basketball/nba"); now += SportsData.LIVE_REFRESH_MS + 1
        SportsData.refresh("basketball/nba"); assertEquals(2, asked.size)
    }

    @Test fun whenTheNetworkFailsTheLastGoodCopyIsShownAndSaysSo() {
        body = feed(game("1", "2026-01-01T20:00Z", "post", 7)); now = at("2026-01-01T22:00Z")
        SportsData.refresh("hockey/nhl")
        fail = true; now += SportsData.IDLE_REFRESH_MS + 1
        val (s, ok) = SportsData.refresh("hockey/nhl")
        assertFalse("not current", ok); assertEquals("7", s!!.games.single().home!!.score)
        // A fresh start (nothing in memory) still reads the copy from the disk.
        SportsData.init(File(tmp.root, "sports")); assertEquals(1, SportsData.cached("hockey/nhl")!!.games.size)
        val (none, ok2) = SportsData.refresh("never/seen", force = true); assertNull(none); assertFalse(ok2)
    }

    @Test fun oldGamesAreKeptForAWeekAndTheTeamsSeenAreRemembered() {
        body = feed(game("1", "2026-01-01T20:00Z", "post", 1)); now = at("2026-01-01T22:00Z"); SportsData.refresh("x/y")
        body = "changed" + feed(game("2", "2026-01-05T20:00Z", "pre")); now = at("2026-01-05T12:00Z")
        val s = SportsData.refresh("x/y").first!!
        assertEquals(listOf("1", "2"), s.games.map { it.id }); assertEquals(setOf("1", "2"), s.teams.map { it.id }.toSet())
        body = "changed" + feed(game("3", "2026-01-12T20:00Z", "pre")); now = at("2026-01-13T12:00Z")
        assertEquals("a game older than a week is dropped", listOf("3"), SportsData.refresh("x/y").first!!.games.map { it.id })
    }

    @Test fun theCacheStaysUnderItsByteBudget() {
        val dir = File(tmp.root, "sports")
        for (i in 1..6) File(dir, "espn_big$i.json").also { it.writeBytes(ByteArray(1_000_000) { 1 }); it.setLastModified(1000L * i) }
        assertTrue(SportsData.cacheBytes() > SportsData.CACHE_BUDGET)
        body = feed(game("1", "2026-01-01T20:00Z", "pre")); now = at("2026-01-01T12:00Z"); SportsData.refresh("new/one")
        assertTrue("under ${SportsData.CACHE_BUDGET}: ${SportsData.cacheBytes()}", SportsData.cacheBytes() <= SportsData.CACHE_BUDGET)
        assertTrue("the newest file is kept", File(dir, "espn_new_one.json").exists()); assertFalse("the oldest went first", File(dir, "espn_big1.json").exists())
    }

    @Test fun otherFilesKeepTheirEtagAndFallBackToTheOldCopyOffline() {
        body = """{"leagues":[]}"""; now = at("2026-01-01T12:00Z")
        val (t, ok) = SportsData.text("sportsdb/index.json"); assertTrue(ok); assertEquals(body, t)
        File(tmp.root, "sports").listFiles()!!.filter { !it.name.endsWith(".etag") }.forEach { it.setLastModified(0) }
        val (t2, ok2) = SportsData.text("sportsdb/index.json"); assertTrue(ok2); assertEquals("v1", asked.last().second); assertEquals(body, t2)
        File(tmp.root, "sports").listFiles()!!.filter { !it.name.endsWith(".etag") }.forEach { it.setLastModified(0) }
        fail = true
        val (t3, ok3) = SportsData.text("sportsdb/index.json"); assertFalse(ok3); assertEquals("the old copy", body, t3)
    }

    private fun espnGame(id: String, state: String, scoreA: Int, scoreB: Int, date: String = "2026-01-01T20:00Z") =
        SportsParse.espnGames("football/nfl", """{"leagues":[{"name":"NFL"}],"events":[{"id":"$id","date":"$date","name":"A at B","status":{"type":{"state":"$state","shortDetail":"3rd - 4:00"}},"competitions":[{"competitors":[{"homeAway":"home","score":"$scoreA","team":{"id":"1","abbreviation":"AAA","displayName":"A"}},{"homeAway":"away","score":"$scoreB","team":{"id":"2","abbreviation":"BBB","displayName":"B"}}]}]}]}""").single()

    @Test fun whatEspnSaysNowReplacesTheFeedsOlderCopyOfTheSameGame() {
        body = feed(game("1", "2026-01-01T20:00Z", "pre"))
        now = at("2026-01-01T21:00Z")
        val first = SportsData.refresh("football/nfl").first!!
        assertEquals(GameState.UPCOMING, first.games.single().state)
        val merged = SportsData.merge("football/nfl", listOf(espnGame("1", "in", 10, 7)))!!
        assertEquals(GameState.LIVE, merged.games.single().state); assertEquals("10", merged.games.single().home!!.score); assertEquals(now, merged.dataAt)
        assertEquals("the saved copy has it too", GameState.LIVE, SportsData.cached("football/nfl")!!.games.single().state)
    }

    @Test fun aFeedFileOlderThanTheLastLookAtEspnDoesNotUndoIt() {
        body = feed(game("1", "2026-01-01T20:00Z", "pre"))
        now = at("2026-01-01T21:00Z")
        SportsData.refresh("football/nfl")
        SportsData.merge("football/nfl", listOf(espnGame("1", "in", 10, 7)))
        // the feed writes a file (stamped long before) that still says "not started": it must not win
        body = "changed" + feed(game("1", "2026-01-01T20:00Z", "pre"), game("2", "2026-01-02T20:00Z", "pre"))
        now += SportsData.LIVE_REFRESH_MS + 1
        val s = SportsData.refresh("football/nfl").first!!
        assertEquals(GameState.LIVE, s.games.first { it.id == "1" }.state); assertTrue("a game ESPN did not mention still comes from the feed", s.games.any { it.id == "2" })
    }
}
