package tv.myliststv.launcher.data

import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.myliststv.launcher.App

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = App::class)
class SportsWatchTest {
    private val h = 3600_000L
    private val now = 1_800_000_000_000L
    @Before @After fun clean() { ApplicationProvider.getApplicationContext<android.content.Context>(); Prefs.sportsPicks = emptyList() }

    private fun ch(key: String, name: String, n: Int) = LiveTv.Channel(key, n, name, null, "", "http://x/$key", key)
    private fun prog(title: String, from: Double, to: Double, desc: String = "") = LiveTv.Programme(now + (from * h).toLong(), now + (to * h).toLong(), title, desc, "")
    private fun game(networks: List<String> = listOf("ESPN2"), startHours: Double = 0.5, state: GameState = GameState.UPCOMING) =
        SportsGame("g1", "football/nfl", "NFL", now + (startHours * h).toLong(), true, state, SportsTeam("29", "Panthers", "CAR", null, 0, null), SportsTeam("27", "Buccaneers", "TB", null, 0, null), "t", "", networks)

    @Test fun aChannelIsAGamesNetworkOnlyByWholeNameIgnoringNoise() {
        assertTrue(SportsWatch.isNetwork("US: ESPN2 HD", "ESPN2")); assertTrue(SportsWatch.isNetwork("ABC", "ABC")); assertTrue(SportsWatch.isNetwork("NBC Sports Network", "NBC Sports"))
        assertFalse(SportsWatch.isNetwork("ESPN2", "ESPN")); assertFalse(SportsWatch.isNetwork("ABC News Live", "ABC")); assertFalse("a streaming service is not a channel", SportsWatch.isNetwork("ESPN", "ESPN+"))
    }

    @Test fun theGuideShowingBothTeamsComesBeforeTheNetwork() {
        val chans = listOf(ch("a", "US: ESPN2 HD", 30), ch("b", "Local 7", 7), ch("c", "Movies", 99))
        val guide = mapOf("b" to listOf(prog("NFL Football: Tampa Bay Buccaneers at Carolina Panthers", 0.4, 3.5)), "a" to listOf(prog("Talk", -1.0, 1.0)))
        val m = SportsWatch.find(game(), chans, { guide[it.key].orEmpty() }, emptySet(), now)
        assertEquals(listOf("b", "a"), m.map { it.channel.key }); assertEquals(SportsWatch.Why.GUIDE, m[0].why); assertEquals(SportsWatch.Why.NETWORK, m[1].why)
        assertEquals("Talk", m[1].programme?.title)
    }

    @Test fun aProgrammeOfAnotherGameOrAnotherTimeDoesNotCount() {
        val chans = listOf(ch("b", "Local 7", 7))
        val other = mapOf("b" to listOf(prog("Panthers news", 0.0, 1.0)))
        assertTrue(SportsWatch.find(game(listOf()), chans, { other[it.key].orEmpty() }, emptySet(), now).isEmpty())
        val late = mapOf("b" to listOf(prog("Buccaneers at Panthers", 9.0, 12.0)))
        assertTrue("it is on in nine hours, not for this game", SportsWatch.find(game(listOf()), chans, { late[it.key].orEmpty() }, emptySet(), now).isEmpty())
    }

    @Test fun aFinishedGameHasNoGuideMatch() {
        val g = mapOf("b" to listOf(prog("Buccaneers at Panthers", -2.0, 1.0)))
        assertTrue(SportsWatch.find(game(listOf(), -2.0, GameState.FINAL), listOf(ch("b", "L", 7)), { g[it.key].orEmpty() }, emptySet(), now).isEmpty())
    }

    @Test fun aChannelThePickedIsFirstAndIsRememberedForTheGameOrTheTeamNotTheLeague() {
        val chans = listOf(ch("a", "ESPN2", 30), ch("z", "Sports Bar", 55))
        val g = game()
        val scopes = SportsWatch.scopes(g, "NFL")
        assertEquals(listOf("Just this game", "Every Panthers game", "Every Buccaneers game"), scopes.map { it.first })
        SportsWatch.pick(g, "z", scopes[0].second)
        assertEquals(setOf("z"), SportsWatch.picksFor(g))
        val m = SportsWatch.find(g, chans, { emptyList() }, SportsWatch.picksFor(g), now)
        assertEquals(listOf("z", "a"), m.map { it.channel.key }); assertEquals(SportsWatch.Why.PICKED, m[0].why)
        assertTrue("another game does not have it", SportsWatch.picksFor(g.copy(id = "g2")).isEmpty())
        // for a team: every game of that team, and not another team's game in the same league
        SportsWatch.pick(g, "z", scopes[1].second)
        assertEquals("a later game of the Panthers", setOf("z"), SportsWatch.picksFor(g.copy(id = "g2")))
        val other = g.copy(id = "g3", home = SportsTeam("90", "Jets", "NYJ", null, 0, null), away = SportsTeam("91", "Dolphins", "MIA", null, 0, null))
        assertTrue("a game of two other teams in the same league has no pick", SportsWatch.picksFor(other).isEmpty())
        SportsWatch.unpick(g, "z"); assertTrue(SportsWatch.picksFor(g).isEmpty())
    }

    @Test fun anEventWithNoTeamsIsPickedForItsLeague() {
        val race = game().copy(home = null, away = null, league = "racing/f1")
        val scopes = SportsWatch.scopes(race, "Formula 1")
        assertEquals(listOf("Just this game", "Every Formula 1 game"), scopes.map { it.first })
        SportsWatch.pick(race, "z", scopes[1].second); assertEquals(setOf("z"), SportsWatch.picksFor(race.copy(id = "next")))
    }

    @Test fun atMostEightChannelsAreOffered() {
        val chans = (1..20).map { ch("c$it", "ESPN2", it) }
        assertEquals(SportsWatch.MAX, SportsWatch.find(game(), chans, { emptyList() }, emptySet(), now).size)
    }
}
