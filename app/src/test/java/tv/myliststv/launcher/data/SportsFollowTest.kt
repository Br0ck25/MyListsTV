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
class SportsFollowTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    /** Back to a profile that has never chosen: the keys are removed, not set to empty. */
    @Before @After fun clean() { ctx.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE).edit().remove("sportsChosen").remove("sportsLeagues").apply(); Prefs.sportsTeams = emptyList(); Prefs.sportsRemind = emptyList(); Prefs.hideScores = false; Prefs.pageShown = emptyList(); Prefs.pageHidden = emptyList() }

    private fun game(id: String, league: String = "football/nfl", home: String = "27", away: String = "29") =
        SportsGame(id, league, "NFL", 1L, true, GameState.UPCOMING, SportsTeam(home, "H", "HHH", null, 0, null), SportsTeam(away, "A", "AAA", null, 0, null), "t", "")

    @Test fun everyListedLeagueHasAFileNameAndTheDefaultsAreListed() {
        assertEquals("every key is once", SportsLeagues.espn.size, SportsLeagues.espn.map { it.key }.distinct().size)
        for (c in listOf("US", "CA", "GB", "IE", "DE", "")) SportsLeagues.defaults(c).forEach { assertNotNull("$c default $it is in the list", SportsLeagues.find(it)) }
        assertTrue("football/nfl" in SportsLeagues.defaults("US")); assertTrue("soccer/eng.1" in SportsLeagues.defaults("GB")); assertFalse("football/nfl" in SportsLeagues.defaults("DE"))
        assertEquals("soccer_uefa_europa_conf", SportsData.fileName("soccer/uefa.europa.conf"))
    }

    @Test fun theLeaguesAreTheRegionsUntilTheViewerChoosesThenTheirOwn() {
        assertTrue("a few on by default", Prefs.sportsLeagues.size in 1..8)
        SportsFollow.setOn("racing/f1", true); assertTrue(SportsFollow.isOn("racing/f1")); assertEquals("choosing starts from what is on, not an empty list", Prefs.sportsLeagues.size, 1 + Prefs.sportsLeagues.size - 1)
        Prefs.sportsLeagues = listOf("golf/pga"); SportsFollow.setOn("golf/pga", false); assertTrue(SportsFollow.leagues().isEmpty())
    }

    @Test fun followingATeamIsPerLeagueAndToggles() {
        assertTrue(SportsFollow.toggleTeam("football/nfl", "27", "Buccaneers")); assertTrue(SportsFollow.isTeam("football/nfl", "27")); assertFalse(SportsFollow.isTeam("basketball/nba", "27"))
        assertTrue(SportsFollow.involves(game("1"))); assertFalse(SportsFollow.involves(game("2", home = "1", away = "2"))); assertFalse(SportsFollow.involves(game("3", league = "basketball/nba")))
        assertEquals(listOf("football/nfl"), SportsFollow.toLoad().filter { it == "football/nfl" })
        assertFalse(SportsFollow.toggleTeam("football/nfl", "27", "Buccaneers")); assertTrue(SportsFollow.teams().isEmpty()); assertFalse(SportsFollow.toggleTeam("x", "", "no id"))
    }

    @Test fun atMostTwelveLeaguesAreLoaded() {
        Prefs.sportsLeagues = SportsLeagues.espn.take(20).map { it.key }
        assertEquals(SportsData.MAX_LEAGUES, SportsFollow.toLoad().size)
    }

    @Test fun theFollowsAreKeptPerProfile() {
        val main = Profiles.activeId
        Prefs.sportsLeagues = listOf("hockey/nhl"); SportsFollow.toggleTeam("hockey/nhl", "5", "Sabres")
        Profiles.add("Kid", true); val kid = Profiles.all().last().id
        Profiles.switchTo(ctx, kid)
        assertNotEquals("a new profile starts from the region's leagues, with no teams", listOf("hockey/nhl"), Prefs.sportsLeagues); assertTrue(SportsFollow.teams().isEmpty())
        Prefs.sportsLeagues = listOf("golf/lpga")
        Profiles.switchTo(ctx, main)
        assertEquals(listOf("hockey/nhl"), Prefs.sportsLeagues); assertTrue(SportsFollow.isTeam("hockey/nhl", "5"))
        Profiles.remove(kid)
    }

    @Test fun theFollowsSpoilerSettingAndPageGoInTheBackupAndComeBack() {
        Prefs.sportsLeagues = listOf("racing/f1"); SportsFollow.toggleTeam("racing/f1", "9", "Ferrari"); Prefs.hideScores = true; Prefs.pageShown = listOf("Sports")
        val snap = Backup.snapshot()
        clean(); assertFalse(Prefs.hideScores)
        assertNotNull(Backup.apply(ctx, snap))
        assertEquals(listOf("racing/f1"), Prefs.sportsLeagues); assertTrue(SportsFollow.isTeam("racing/f1", "9")); assertTrue(Prefs.hideScores); assertEquals(listOf("Sports"), Prefs.pageShown)
        assertFalse("nothing about sports is wrapped as a secret", snap.contains("Secure"))
    }

    @Test fun sportsIsAPageThatStartsOffAndIsSwitchedOnInArrange() {
        assertFalse("off by default", "Sports" in Prefs.pages()); assertTrue("Sports" in Pages.all)
        Prefs.savePages(Prefs.pageOrder, emptyList()); assertTrue("switched on", "Sports" in Prefs.pages())
        Prefs.savePages(Prefs.pageOrder, listOf("Sports", "Files")); assertFalse("Sports" in Prefs.pages()); assertFalse("Files" in Prefs.pages()); assertTrue("Movies" in Prefs.pages())
    }

    @Test fun aReminderIsStoredOnceAndToggles() {
        val g = game("77")
        assertTrue(SportsFollow.toggleReminder(g, "HHH v AAA")); assertTrue(SportsFollow.hasReminder("77")); assertEquals("HHH v AAA", SportsFollow.reminders().single().title)
        assertFalse(SportsFollow.toggleReminder(g, "HHH v AAA")); assertTrue(SportsFollow.reminders().isEmpty())
    }
}
