package tv.myliststv.launcher

import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.myliststv.launcher.data.*
import tv.myliststv.launcher.screens.SportsGameActivity

/** The game page opens for an upcoming and a finished game: teams, record, time, buttons; with scores hidden no score and no results. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = App::class)
class SportsGameActivityTest {
    private fun views(v: View, out: MutableList<View> = ArrayList()): List<View> { out += v; if (v is ViewGroup) for (i in 0 until v.childCount) views(v.getChildAt(i), out); return out }
    private fun texts(a: android.app.Activity) = views(a.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
    private fun settle() { val end = System.currentTimeMillis() + 800; while (System.currentTimeMillis() < end) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(50) } }
    private fun game(state: GameState) = SportsGame("g1", "football/nfl", "NFL", System.currentTimeMillis() + (if (state == GameState.UPCOMING) 36 * 3600_000L else -3 * 3600_000L), true, state,
        SportsTeam("27", "Buccaneers", "TB", null, 0, if (state == GameState.UPCOMING) null else "31", "", "8-2"), SportsTeam("29", "Panthers", "CAR", null, 0, if (state == GameState.UPCOMING) null else "17", "", "5-5"), "t", "Final", listOf("ESPN2"), "Big Arena")
    private fun open(g: SportsGame) = Robolectric.buildActivity(SportsGameActivity::class.java, Intent(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>(), SportsGameActivity::class.java).putExtra("game", g.json().toString())).setup().get()

    @Before fun setUp() { SportsEspn.get = { throw java.io.IOException("no network in tests") }; Prefs.hideScores = false; Prefs.sportsTeams = emptyList() }
    @After fun tearDown() { SportsEspn.get = { "" }; Prefs.hideScores = false; Prefs.sportsTeams = emptyList() }

    @Test fun anUpcomingGameShowsTeamsRecordsTimeAndButtons() {
        val a = open(game(GameState.UPCOMING)); settle()
        val t = texts(a)
        assertTrue(t.any { it == "Buccaneers" }); assertTrue(t.any { it == "Panthers" }); assertTrue(t.any { it.contains("8-2") }); assertTrue(t.any { it.contains("ESPN2") })
        assertTrue(t.any { it.contains("Remind me") }); assertTrue(t.any { it.contains("Buccaneers") && it.contains("☆") })
        assertTrue("the time is counted down", t.any { it.startsWith("in ") })
    }

    @Test fun followingATeamFromThePageFollowsIt() {
        val a = open(game(GameState.UPCOMING)); settle()
        views(a.window.decorView).filterIsInstance<TextView>().first { it.text.contains("Panthers") && it.text.contains("☆") }.performClick()
        assertTrue(SportsFollow.isTeam("football/nfl", "29"))
    }

    @Test fun aFinishedGameShowsTheScoreAndHiddenScoresShowNone() {
        var a = open(game(GameState.FINAL)); settle()
        // A score is "17 – 31", or a team's number on its own; the clock ("06:31") and dates are not scores.
        fun scoreShown(t: List<String>) = t.any { Regex("""\b17\s*–\s*31\b""").containsMatchIn(it) || it.trim() == "17" || it.trim() == "31" }
        assertTrue(scoreShown(texts(a)))
        Prefs.hideScores = true
        a = open(game(GameState.FINAL)); settle()
        assertFalse("no score with scores hidden", scoreShown(texts(a)))
    }
}
