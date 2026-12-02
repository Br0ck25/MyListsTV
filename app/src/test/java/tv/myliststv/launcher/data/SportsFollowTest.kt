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
    @Before @After fun clean() { ctx.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE).edit().remove("sportsChosen").remove("sportsLeagues").apply(); Prefs.sportsTeams = emptyList(); Prefs.sportsRemind = emptyList(); Prefs.sportsShown = emptyList(); Prefs.sportsHidden = emptyList(); Prefs.hideScores = false; Prefs.pageShown = emptyList(); Prefs.pageHidden = emptyList() }

    private fun game(id: String, league: String = "football/nfl", home: String = "27", away: String = "29") =
        SportsGame(id, league, "NFL", 1L, true, GameState.UPCOMING, SportsTeam(home, "H", "HHH", null, 0, null), SportsTeam(away, "A", "AAA", null, 0, null), "t", "")

    @Test fun everyListedLeagueHasAFileNameAndTheDefaultsAreListed() {
        assertEquals("every key is once", SportsLeagues.espn.size, SportsLeagues.espn.map { it.key }.distinct().size)
        for (c in listOf("US", "CA", "GB", "IE", "DE", "")) SportsLeagues.defaults(c).forEach { assertNotNull("$c default $it is in the list", SportsLeagues.find(it)) }
        assertTrue("football/nfl" in SportsLeagues.defaults("US")); assertTrue("soccer/eng.1" in SportsLeagues.defaults("GB")); assertFalse("football/nfl" in SportsLeagues.defaults("DE"))
        assertEquals("soccer_uefa_europa_conf", SportsData.fileName("soccer/uefa.europa.conf"))
    }

    @Test fun nothingIsFollowedAtFirstButAllEventsStillLooksAtTheRegionsLeagues() {
        assertTrue("no league is followed until the viewer follows one", Prefs.sportsLeagues.isEmpty())
        val usual = SportsLeagues.defaults(java.util.Locale.getDefault().country)
        assertTrue("a few usual leagues are looked at", SportsFollow.scope().size in 1..12 && SportsFollow.scope().containsAll(usual))
        SportsFollow.setOn("racing/f1", true); assertTrue(SportsFollow.isOn("racing/f1")); assertEquals("followed things come first", "racing/f1", SportsFollow.scope().first())
        Prefs.sportsLeagues = listOf("golf/pga"); SportsFollow.setOn("golf/pga", false); assertTrue(SportsFollow.leagues().isEmpty())
        assertTrue("unfollowing never empties All events", SportsFollow.scope().containsAll(usual))
    }

    @Test fun theChooseLeaguesTicksAndTheCountAreTheSameList() {
        Prefs.sportsShown = emptyList(); Prefs.sportsHidden = emptyList()
        val usual = SportsLeagues.defaults(java.util.Locale.getDefault().country)
        assertEquals(usual.size, SportsFollow.scope().size)
        assertTrue(SportsFollow.setShown(usual.first(), false)); assertFalse(SportsFollow.shows(usual.first())); assertEquals(usual.size - 1, SportsFollow.scope().size)
        assertTrue(SportsFollow.setShown("golf/pga", true)); assertTrue(SportsFollow.shows("golf/pga")); assertEquals(usual.size, SportsFollow.scope().size)
        assertTrue(SportsFollow.setShown(usual.first(), true)); assertEquals(usual.size + 1, SportsFollow.scope().size)
        SportsFollow.toggleTeam("tennis/atp", "1", "A"); assertFalse("a followed team keeps its league on", SportsFollow.setShown("tennis/atp", false)); assertTrue(SportsFollow.shows("tennis/atp"))
        SportsFollow.toggleTeam("tennis/atp", "1", "A")
    }

    @Test fun allEventsHasEveryGameOfTheLeaguesItLooksAt() {
        val usual = SportsLeagues.defaults(java.util.Locale.getDefault().country).first()
        val inScope = game("a", league = usual); val out = game("b", league = "golf/lpga")
        assertEquals(listOf("a"), SportsFollow.everything(listOf(inScope, out)).map { it.id })
        Prefs.sportsLeagues = listOf("golf/lpga"); assertEquals(listOf("a", "b"), SportsFollow.everything(listOf(inScope, out)).map { it.id })
    }

    @Test fun followingATeamIsPerLeagueAndToggles() {
        assertTrue(SportsFollow.toggleTeam("football/nfl", "27", "Buccaneers")); assertTrue(SportsFollow.isTeam("football/nfl", "27")); assertFalse(SportsFollow.isTeam("basketball/nba", "27"))
        assertTrue(SportsFollow.involves(game("1"))); assertFalse(SportsFollow.involves(game("2", home = "1", away = "2"))); assertFalse(SportsFollow.involves(game("3", league = "basketball/nba")))
        assertEquals(listOf("football/nfl"), SportsFollow.toLoad().filter { it == "football/nfl" })
        assertFalse(SportsFollow.toggleTeam("football/nfl", "27", "Buccaneers")); assertTrue(SportsFollow.teams().isEmpty()); assertFalse(SportsFollow.toggleTeam("x", "", "no id"))
    }

    @Test fun wrestlingAndBoxingAreOneSwitchForAllTheirEvents() {
        val ev = SportsParse.wrestling("""{"events":[{"id":"a","name":"Raw","league":"wwe","start":"2026-12-05T00:30:00Z","hasTime":true},{"id":"b","name":"Fight","league":"boxing","start":"2026-12-06T00:00:00Z","hasTime":false}]}""")
        Prefs.sportsLeagues = listOf("hockey/nhl"); assertTrue(SportsFollow.mine(ev).isEmpty())
        SportsFollow.setOn(SportsLeagues.WRESTLING, true); assertEquals(listOf("a", "b"), SportsFollow.mine(ev).map { it.id })
    }

    @Test fun atMostThirtyLeaguesAreLoadedAndTeamLeaguesComeFirst() {
        Prefs.sportsLeagues = SportsLeagues.espn.take(40).map { it.key }
        SportsFollow.toggleTeam("tennis/atp", "1", "A")
        assertEquals(SportsData.MAX_LEAGUES, SportsFollow.toLoad().size); assertEquals("tennis/atp", SportsFollow.toLoad().first())
    }

    @Test fun theFollowsAreKeptPerProfile() {
        val main = Profiles.activeId
        Prefs.sportsLeagues = listOf("hockey/nhl"); SportsFollow.toggleTeam("hockey/nhl", "5", "Sabres")
        Profiles.add("Kid", true); val kid = Profiles.all().last().id
        Profiles.switchTo(ctx, kid)
        assertTrue("a new profile follows nothing", Prefs.sportsLeagues.isEmpty()); assertTrue(SportsFollow.teams().isEmpty())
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
        Prefs.savePages(Prefs.pageOrder, listOf("Sports", "Files")); assertFalse("Sports" in Prefs.pages()); assertFalse("Files" in Prefs.pages()); assertTrue("Library" in Prefs.pages())
    }

    @Test fun aReminderIsStoredOnceAndToggles() {
        val g = game("77")
        assertTrue(SportsFollow.toggleReminder(g, "HHH v AAA")); assertTrue(SportsFollow.hasReminder("77")); assertEquals("HHH v AAA", SportsFollow.reminders().single().title)
        assertFalse(SportsFollow.toggleReminder(g, "HHH v AAA")); assertTrue(SportsFollow.reminders().isEmpty())
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = App::class)
class SportsReminderTest {
    @Before @After fun clean() { Prefs.sportsRemind = emptyList(); Alerts.clear() }

    private fun game(id: String, start: Long) = SportsGame(id, "x/y", "L", start, true, GameState.UPCOMING, null, null, "A v B", "")

    @Test fun aReminderShowsInTheBellOnceItsGameIsAboutToStart() {
        val now = 1_000_000_000_000L
        SportsFollow.toggleReminder(game("soon", now + 20 * 60_000), "Soon v Game"); SportsFollow.toggleReminder(game("later", now + 5 * 3600_000), "Later v Game")
        assertTrue(SportsFollow.fireReminders(now))
        assertEquals(listOf("Soon v Game"), Alerts.all().map { it.title }); assertEquals("sports", Alerts.all().single().type)
        assertEquals("the later one is kept for later", listOf("later"), SportsFollow.reminders().map { it.gameId })
        assertFalse("it shows once", SportsFollow.fireReminders(now + 1000)); assertEquals(1, Alerts.all().size)
    }

    @Test fun aReminderForAGameLongOverIsDroppedWithoutAnAlert() {
        val now = 1_000_000_000_000L
        SportsFollow.toggleReminder(game("old", now - 5 * 3600_000), "Old v Game")
        assertFalse(SportsFollow.fireReminders(now)); assertTrue(Alerts.all().isEmpty()); assertTrue(SportsFollow.reminders().isEmpty())
    }

    @Test fun aNameMatchesAGamesTitleOrTeams() {
        Prefs.sportsWords = emptyList()
        assertTrue(SportsFollow.toggleWord("  hamilton ")); assertTrue(SportsFollow.isWord("Hamilton"))
        val race = SportsGame("r", "racing/f1", "F1", 1L, true, GameState.UPCOMING, null, null, "Lewis Hamilton leads the Monaco Grand Prix", "")
        assertTrue(SportsFollow.involvesWord(race)); assertTrue(SportsFollow.mine(listOf(race, game("g", 1L))).contains(race)); assertFalse(SportsFollow.mine(listOf(game("g", 1L))).isNotEmpty())
        assertFalse("a one-letter name is refused", SportsFollow.toggleWord("a"))
        assertFalse(SportsFollow.toggleWord("HAMILTON")); assertTrue(SportsFollow.words().isEmpty())
    }
}
