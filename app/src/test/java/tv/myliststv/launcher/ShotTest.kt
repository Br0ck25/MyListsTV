package tv.myliststv.launcher

import tv.myliststv.launcher.screens.*
import tv.myliststv.launcher.services.*

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Developer tool, not a check: draws screens to PNG files so the look can be reviewed. Runs only when SHOTS_DIR is set. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = App::class, qualifiers = "w960dp-h540dp-xhdpi")
class ShotTest {
    private val dir = System.getenv("SHOTS_DIR")

    private fun settle(ms: Long) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)); Thread.sleep(100) } }

    private fun lay(a: Activity) {
        val v = a.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1920, 1080)
    }

    private fun shot(a: Activity, name: String) {
        lay(a)
        val v = a.window.decorView
        val b = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun all(v: View, out: MutableList<View> = ArrayList()): List<View> { out += v; if (v is android.view.ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), out); return out }

    @Test fun screens() {
        Assume.assumeTrue(dir != null)
        val s = Robolectric.buildActivity(SettingsActivity::class.java).setup().get(); settle(500); shot(s, "settings")
        fun open(label: String) { var v: View? = all(s.window.decorView).filterIsInstance<android.widget.TextView>().first { it.text.toString() == label }; while (v != null && !v.isClickable) v = v.parent as? View; v!!.performClick(); settle(500) }
        open("Layout"); shot(s, "settings_layout")
        @Suppress("DEPRECATION") s.onBackPressed(); settle(300); open("Content & Discovery"); open("Addons"); shot(s, "settings_addons")
        tv.myliststv.launcher.data.Profiles.add("Jenn", false); tv.myliststv.launcher.data.Profiles.add("Kid", true)
        val pr = Robolectric.buildActivity(ProfilesActivity::class.java).setup().get(); settle(400); shot(pr, "profiles")
        val host = Robolectric.buildActivity(Activity::class.java).setup().get()
        tv.myliststv.launcher.ui.Sheet.confirm(host, "Sign out of My Lists?", "Home goes back to the default catalogs. Your other addons stay.", "Sign out", "Keep signed in") { }; settle(500)
        org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView.let { v -> v.measure(View.MeasureSpec.makeMeasureSpec(848, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.AT_MOST)); v.layout(0, 0, 848, v.measuredHeight); val b = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888); val cv = Canvas(b); cv.drawColor(0xFF555555.toInt()); cv.translate(1072f, (1080 - v.measuredHeight) / 2f); v.draw(cv); File(dir, "sheet.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val ar = Robolectric.buildActivity(ArrangeActivity::class.java, android.content.Intent().putExtra("what", "rows")).setup().get(); settle(500); shot(ar, "arrange")
        val m = Robolectric.buildActivity(MainActivity::class.java).setup().get(); settle(7000)
        // Focus the second poster so the backdrop and hero show, as they do when the viewer scrolls.
        lay(m); settle(300); lay(m)
        // Robolectric's window has no focus, so call the card's focus listener the way a D-pad move would.
        all(m.window.decorView).filterIsInstance<tv.myliststv.launcher.ui.Card>().getOrNull(1)?.let { it.onFocusChangeListener?.onFocusChange(it, true) }; settle(4500); shot(m, "home")
        tv.myliststv.launcher.data.Prefs.horizontalPosters = true
        val w = Robolectric.buildActivity(MainActivity::class.java).setup().get(); settle(7000); lay(w); settle(300); lay(w)
        all(w.window.decorView).filterIsInstance<tv.myliststv.launcher.ui.Card>().getOrNull(1)?.let { it.onFocusChangeListener?.onFocusChange(it, true) }; settle(4500); shot(w, "home_wide")
        tv.myliststv.launcher.data.Prefs.horizontalPosters = false
        val tab = all(m.window.decorView).filterIsInstance<android.widget.TextView>().first { it.text.toString() == "Apps" }; tab.performClick(); settle(1500); shot(m, "apps")
        val d = Robolectric.buildActivity(DetailsActivity::class.java, android.content.Intent().putExtra("meta", tv.myliststv.launcher.data.Json.metaToJson(tv.myliststv.launcher.data.Meta("tt1160419", "movie", "Dune", "https://image.tmdb.org/t/p/w500/v1tRXZ4JtD2Iv6fjkPvT4GiwslV.jpg", "https://image.tmdb.org/t/p/w1280/qVgZu5BTx6pu4owCvVOm4zjTfOi.jpg")))).setup().get(); settle(9000); shot(d, "details")
    }

    @Test fun sideBar() {
        Assume.assumeTrue(dir != null)
        tv.myliststv.launcher.data.Prefs.navStyle = 1
        val m = Robolectric.buildActivity(MainActivity::class.java).setup().get(); settle(7000); lay(m); settle(300); lay(m); shot(m, "side")
        tv.myliststv.launcher.data.Prefs.navStyle = 0
    }

    @Test fun library() {
        Assume.assumeTrue(dir != null)
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        a.setTheme(R.style.Theme_MyListsTV)
        listOf("tt1160419" to "Dune", "tt0133093" to "The Matrix", "tt0816692" to "Interstellar").forEach { (id, n) -> tv.myliststv.launcher.data.Library.toggle(tv.myliststv.launcher.data.Meta(id, "movie", n, "https://image.tmdb.org/t/p/w500/v1tRXZ4JtD2Iv6fjkPvT4GiwslV.jpg")) }
        val screen = tv.myliststv.launcher.ui.LibraryScreen(a, { })
        a.setContentView(android.widget.FrameLayout(a).apply { setBackgroundColor(tv.myliststv.launcher.ui.Ui.BG); addView(screen.view) })
        screen.start(); settle(3000); shot(a, "library")
        tv.myliststv.launcher.data.Library.all().forEach { tv.myliststv.launcher.data.Library.remove(it.id) }
    }

    @Test fun episodes() {
        Assume.assumeTrue(dir != null)
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        a.setTheme(R.style.Theme_MyListsTV)
        val img = "https://image.tmdb.org/t/p/w500/qVgZu5BTx6pu4owCvVOm4zjTfOi.jpg"
        val models = listOf(
            tv.myliststv.launcher.ui.CardModel("Racket Club", img, "Dwight battles Turco's rising demands while racing to protect the ranch.", 0f, null, badge = "EPISODE 6  \u00b7  Nov 12, 2026", done = true),
            tv.myliststv.launcher.ui.CardModel("Black Diamonds", img, "Dwight expands his operation while seeking stronger backing abroad.", 0.4f, null, badge = "EPISODE 7  \u00b7  AIRS Nov 26, 2026"))
        val rv = androidx.recyclerview.widget.RecyclerView(a).apply {
            layoutManager = androidx.recyclerview.widget.LinearLayoutManager(a, androidx.recyclerview.widget.LinearLayoutManager.HORIZONTAL, false)
            adapter = tv.myliststv.launcher.ui.CardAdapter(tv.myliststv.launcher.ui.CardKind.EPISODE, models, false, { }, { })
        }
        a.setContentView(android.widget.FrameLayout(a).apply { setBackgroundColor(tv.myliststv.launcher.ui.Ui.BG); addView(rv, android.widget.FrameLayout.LayoutParams(-1, 420)) })
        settle(3000); shot(a, "episodes")
    }

    @Test fun qr() {
        Assume.assumeTrue(dir != null)
        for ((i, t) in listOf("https://mylistsaddon.com/link?code=ABCD-1234", "hi", "https://mylistsaddon.com/link?code=WXYZ-9876&x=1234567890").withIndex())
            File(dir, "qr$i.png").outputStream().use { tv.myliststv.launcher.ui.Qr.bitmap(t, 400).compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The Sports page, with a few games from a fake feed (no network). */
    @Test fun sports() {
        Assume.assumeTrue(dir != null)
        val now = System.currentTimeMillis()
        val iso = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm'Z'", java.util.Locale.US).also { it.timeZone = java.util.TimeZone.getTimeZone("UTC") }
        fun side(id: String, n: String, ab: String, sc: Int) = """{"homeAway":"${if (id == "1") "home" else "away"}","score":"$sc","team":{"id":"$id","abbreviation":"$ab","displayName":"$n","shortDisplayName":"$n","color":"bd1c36"}}"""
        fun ev(id: String, at: Long, st: String, a: Int, b: Int, d: String) = """{"id":"$id","date":"${iso.format(at)}","name":"x","status":{"type":{"state":"$st","completed":${st == "post"},"shortDetail":"$d"}},"competitions":[{"venue":{"fullName":"Arena"},"broadcasts":[{"names":["ESPN"]}],"competitors":[${side("1", "Hawks", "ATL", a)},${side("2", "Bulls", "CHI", b)}]}]}"""
        val raw = """{"leagues":[{"name":"NBA"}],"events":[${ev("1", now - 7_200_000, "post", 101, 99, "Final")},${ev("2", now - 900_000, "in", 55, 51, "3rd - 4:12")},${ev("3", now + 7_200_000, "pre", 0, 0, "")}]}"""
        tv.myliststv.launcher.data.SportsData.fetcher = { _, _, to -> to.writeText(org.json.JSONObject().put("days", org.json.JSONObject().put("d", org.json.JSONObject().put("fetchedAt", now).put("raw", raw))).toString()); 200 to "t" }
        tv.myliststv.launcher.data.Prefs.sportsLeagues = listOf("basketball/nba"); tv.myliststv.launcher.data.Prefs.pageShown = listOf("Sports")
        try {
            val a = Robolectric.buildActivity(MainActivity::class.java, android.content.Intent().putExtra("go", "sports")).setup().get(); settle(2500); shot(a, "sports")
        } finally { tv.myliststv.launcher.data.SportsData.fetcher = tv.myliststv.launcher.data.Http::fetchConditional; tv.myliststv.launcher.data.Prefs.pageShown = emptyList(); tv.myliststv.launcher.data.Prefs.sportsLeagues = emptyList() }
    }

    @Test fun search() {
        Assume.assumeTrue(dir != null)
        val a = Robolectric.buildActivity(MainActivity::class.java, android.content.Intent().putExtra("go", "search")).setup().get(); settle(1500); shot(a, "search")
    }
}
