package tv.myliststv.launcher

import android.app.Activity
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.json.JSONObject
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
import tv.myliststv.launcher.ui.*

/** The Sports page starts, shows a game from a fake feed, and with scores hidden shows no score anywhere on a card or in the details. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = App::class)
class SportsScreenTest {
    private fun views(v: View, out: MutableList<View> = ArrayList()): List<View> { out += v; if (v is ViewGroup) for (i in 0 until v.childCount) views(v.getChildAt(i), out); return out }
    private fun texts(v: View) = views(v).filterIsInstance<TextView>().map { it.text.toString() }
    private fun settle(ms: Long = 1500) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(50) } }

    private fun team(id: String, abbr: String, name: String, score: Int) = """{"homeAway":"${if (id == "1") "home" else "away"}","score":"$score","team":{"id":"$id","abbreviation":"$abbr","displayName":"$name","shortDisplayName":"$name"}}"""
    private fun ev(id: String, date: String, state: String, a: Int, b: Int, detail: String) =
        """{"id":"$id","date":"$date","name":"x","status":{"type":{"state":"$state","completed":${state == "post"},"shortDetail":"$detail"}},"competitions":[{"venue":{"fullName":"Big Arena"},"broadcasts":[{"names":["ESPN"]}],"competitors":[${team("1", "HOM", "Homes", a)},${team("2", "AWY", "Aways", b)}]}]}"""

    private fun fixture(): String {
        val iso = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm'Z'", java.util.Locale.US).also { it.timeZone = java.util.TimeZone.getTimeZone("UTC") }
        val now = System.currentTimeMillis()
        val raw = """{"leagues":[{"name":"NFL"}],"events":[${ev("f", iso.format(now - 3_600_000), "post", 38, 20, "Final")},${ev("l", iso.format(now - 600_000), "in", 55, 51, "3rd 4:12")},${ev("u", iso.format(now + 3_600_000), "pre", 0, 0, "")}]}"""
        return JSONObject().put("days", JSONObject().put("20260101", JSONObject().put("fetchedAt", now).put("raw", raw))).toString()
    }

    @Before fun setUp() {
        tv.myliststv.launcher.data.SportsEspn.get = { throw java.io.IOException("no network in tests") }
        SportsData.fetcher = { _, _, to -> to.writeText(fixture()); 200 to "t" }
        Prefs.sportsLeagues = listOf("football/nfl"); Prefs.hideScores = false
    }
    @After fun tearDown() { tv.myliststv.launcher.data.SportsEspn.get = { "" }; SportsData.fetcher = Http::fetchConditional; Prefs.hideScores = false; Prefs.sportsLeagues = emptyList() }

    @Test fun theCardShowsScoresUnlessTheyAreHidden() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val g = SportsParse.espn("football/nfl", fixture()).games
        val live = g.first { it.state == GameState.LIVE }
        val face = GameFace(a)
        face.bind(live, hide = false); assertTrue(texts(face.root).containsAll(listOf("55", "51")))
        face.bind(live, hide = true)
        val shown = views(face.root).filterIsInstance<TextView>().filter { it.visibility == View.VISIBLE }.map { it.text.toString() }
        assertTrue("teams and the clock are still there: $shown", "Homes" in shown && shown.any { it.startsWith("LIVE") })
        assertTrue("no score when hidden: $shown", shown.none { it == "55" || it == "51" })
        val fin = g.first { it.state == GameState.FINAL }
        face.bind(fin, hide = true); assertTrue(views(face.root).filterIsInstance<TextView>().filter { it.visibility == View.VISIBLE }.none { it.text == "38" || it.text == "20" })
    }

    @Test fun theDetailsSheetHasNoScoreWhenHidden() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val fin = SportsParse.espn("football/nfl", fixture()).games.first { it.state == GameState.FINAL }
        Prefs.hideScores = true
        SportsGameSheet.show(a, fin, emptyList()); shadowOf(Looper.getMainLooper()).idle()
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        val all = texts(dialog.window!!.decorView)
        assertTrue("the sheet opened: $all", all.any { it.contains("Homes") })
        assertTrue("no score digits in $all", all.none { it.contains("38") || it.contains("20") || it.contains("–") })
        dialog.dismiss(); Prefs.hideScores = false
        SportsGameSheet.show(a, fin, emptyList()); shadowOf(Looper.getMainLooper()).idle()
        assertTrue(texts(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView).any { it.contains("38") && it.contains("20") })
    }

    @Test fun theSportsPageStartsAndShowsTheGamesFromTheFeed() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val s = SportsScreen(a); a.setContentView(s.view)
        s.start(); settle(3000)
        // Nothing followed by name yet: the page opens on All events, with the day's games under headings
        val first = views(s.view).filterIsInstance<TextView>().map { it.text.toString() }
        assertTrue("All events has sections: $first", first.any { it.startsWith("FINAL") || it.startsWith("COMING UP") || it.startsWith("LIVE NOW") })
        views(s.view).filterIsInstance<TextView>().first { it.text.toString().endsWith("My Sports") }.performClick(); settle(1500)
        val rows = views(s.view).filterIsInstance<TextView>().map { it.text.toString() }
        assertTrue("a row for the league and one for what is on: $rows", "NFL" in rows && "Live & Upcoming" in rows)
        s.pause()
    }

    @Test fun wrestlingAndBoxingShowAsDatedCardsOnHome() {
        val iso = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).also { it.timeZone = java.util.TimeZone.getTimeZone("UTC") }
        val at = System.currentTimeMillis() + 3 * 86_400_000L
        val json = """{"events":[{"id":"a","name":"Friday Night SmackDown","league":"wwe","start":"${iso.format(at)}","hasTime":true,"venue":"Arena","city":"Town","country":null},{"id":"b","name":"Big Fight","league":"boxing","start":"${iso.format(at + 86_400_000L)}","hasTime":false,"venue":null,"city":null,"country":null}]}"""
        SportsData.fetcher = { _, _, to -> to.writeText(json); 200 to "t" }
        Prefs.sportsLeagues = listOf(SportsLeagues.WRESTLING)
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val s = SportsScreen(a); a.setContentView(s.view); s.start(); settle(3000)
        views(s.view).filterIsInstance<TextView>().first { it.text.toString().endsWith("My Sports") }.performClick(); settle(1500)
        val t = views(s.view).filterIsInstance<TextView>().map { it.text.toString() }
        assertTrue("a row of wrestling and boxing: $t", "Wrestling and boxing" in t)
        assertTrue("the cards: $t", "Friday Night SmackDown" in t && "Big Fight" in t); s.pause()
    }

    @Test fun goingBackAndForthBetweenThePagesNeverCrashes() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val s = SportsScreen(a); a.setContentView(s.view); s.start(); settle(3000)
        fun press(label: String) { views(s.view).filterIsInstance<TextView>().first { it.text.toString().contains(label) }.performClick(); settle(1000) }
        // My Sports builds the big card, All events and Tables replace it, My Sports must build it again
        repeat(3) { press("My Sports"); press("All events"); press("Tables"); press("My Sports") }
        s.pause()
    }
}
