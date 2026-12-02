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
class SportsAlertsTest {
    private val now = 1_800_000_000_000L
    private fun g(id: String, state: GameState, a: Int?, h: Int?, start: Long = now - 600_000) =
        SportsGame(id, "football/nfl", "NFL", start, true, state, SportsTeam("1", "Homes", "HOM", null, 0, h?.toString()), SportsTeam("2", "Aways", "AWY", null, 0, a?.toString()), "t", "Q3 4:12", emptyList())

    @Before @After fun clean() {
        ApplicationProvider.getApplicationContext<android.content.Context>()
        Prefs.sportsTeams = emptyList(); Prefs.sportsRemind = emptyList(); Prefs.sportsAlerts = true; Prefs.sportsRemindTeams = false; Prefs.sportsRemindMin = 30; Prefs.hideScores = false; SportsAlerts.reset()
    }

    @Test fun aScoreThatWentUpIsAnAlertAndTheFirstLookIsNot() {
        val before = mapOf("x" to g("x", GameState.LIVE, 3, 7))
        val out = SportsAlerts.diff(before, listOf(g("x", GameState.LIVE, 3, 14)), { true })
        assertEquals(1, out.size); assertEquals("HOMES SCORES", out[0].headline)
        assertTrue("a game seen for the first time only gets remembered", SportsAlerts.diff(emptyMap(), listOf(g("x", GameState.LIVE, 3, 14)), { true }).isEmpty())
        assertTrue("an unchanged score says nothing", SportsAlerts.diff(before, listOf(g("x", GameState.LIVE, 3, 7)), { true }).isEmpty())
        assertTrue("a game of nobody followed says nothing", SportsAlerts.diff(before, listOf(g("x", GameState.LIVE, 3, 14)), { false }).isEmpty())
    }

    @Test fun aGameThatEndsIsAFinalCard() {
        val out = SportsAlerts.diff(mapOf("x" to g("x", GameState.LIVE, 3, 7)), listOf(g("x", GameState.FINAL, 3, 7)), { true })
        assertEquals("FINAL", out.single().headline)
    }

    @Test fun checkAnnouncesAFollowedGameBeforeItStartsOnce() {
        Prefs.sportsTeams = listOf("football/nfl\t1\tHomes"); Prefs.sportsRemindTeams = true
        val soon = g("s", GameState.UPCOMING, null, null, now + 10 * 60_000)
        val r1 = SportsAlerts.check(now) { listOf(soon) }
        assertEquals(1, r1.due.size)
        assertEquals("not twice", 0, SportsAlerts.check(now + 20_000) { listOf(soon) }.due.size)
        Prefs.sportsRemindTeams = false; SportsAlerts.reset()
        assertEquals("off means off", 0, SportsAlerts.check(now) { listOf(soon) }.due.size)
    }

    @Test fun hiddenScoresGiveNoScoreCard() {
        Prefs.sportsTeams = listOf("football/nfl\t1\tHomes"); Prefs.hideScores = true
        SportsAlerts.check(now) { listOf(g("x", GameState.LIVE, 3, 7)) }
        assertTrue(SportsAlerts.check(now + 20_000) { listOf(g("x", GameState.LIVE, 3, 14)) }.alerts.isEmpty())
    }

    @Test fun aReminderYouAskedForComesUpEarlierWhenTheLeadIsLonger() {
        Prefs.sportsRemind = listOf("r\t${now + 50 * 60_000}\tHomes at Aways"); Prefs.sportsRemindMin = 60
        assertEquals(1, SportsAlerts.check(now) { null }.due.size)
    }
}
