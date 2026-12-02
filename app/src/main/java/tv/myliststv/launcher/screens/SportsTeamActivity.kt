package tv.myliststv.launcher.screens

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import tv.myliststv.launcher.R
import tv.myliststv.launcher.data.*
import tv.myliststv.launcher.ui.*
import java.util.TimeZone

/**
 * A team's page: its name on its colour with the record and its place in the table, a button to follow it, its next games and last results (OK opens the game),
 * and its players (number, position, age, height) from ESPN. Extras: "league", "id", "name", "logo", "color", "record".
 */
class SportsTeamActivity : Activity() {
    private lateinit var league: String
    private lateinit var teamId: String
    private lateinit var teamName: String
    private val body by lazy { Ui.vbox(this) }
    private val cols by lazy { if (Phone.portrait(this)) 1 else 3 }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        league = intent.getStringExtra("league") ?: run { finish(); return }
        teamId = intent.getStringExtra("id") ?: run { finish(); return }
        teamName = intent.getStringExtra("name").orEmpty()
        val c = this
        val side = Ui.dp(c, Phone.edge(c, 48))
        val root = FrameLayout(c).apply { setBackgroundColor(Ui.BG) }
        root.addView(View(c).apply { background = Ui.wash() }, FrameLayout.LayoutParams(-1, -1))
        val page = Ui.vbox(c)
        val top = Ui.hbox(c, 12).apply { setPadding(side, Ui.dp(c, if (Phone.isPhone(c)) 12 else 22), side, Ui.dp(c, 8)) }
        if (Phone.isPhone(c)) top.addView(Ui.iconButton(c, R.drawable.ic_back, "Back") { finish() }, LinearLayout.LayoutParams(Ui.dp(c, 40), Ui.dp(c, 40)))
        else top.addView(Ui.button(c, "‹  Back") { finish() })
        top.addView(Ui.text(c, SportsLeagues.find(league)?.name.orEmpty(), 15f, Ui.DIM, false, 1), LinearLayout.LayoutParams(0, -2, 1f))
        page.addView(top, Ui.matchWrap())
        val scroll = ScrollView(c).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; setPadding(side, 0, side, Ui.dp(c, 40)); addView(body) }
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(page, FrameLayout.LayoutParams(-1, -1))
        if (Phone.isPhone(c)) Phone.edgeToEdge(this)
        setContentView(root)
        if (Phone.isPhone(c)) Phone.fitBars(root, listOf(top), listOf(scroll))
        header()
        Http.background {
            val sched = try { SportsEspn.teamSchedule(league, teamId) } catch (_: Exception) { null }
            val roster = try { SportsEspn.roster(league, teamId) } catch (_: Exception) { null }
            val place = if (SportsEspn.hasStandings(league)) try { SportsEspn.standings(league)?.let { SportsEspn.placeOf(it, teamId) } } catch (_: Exception) { null } else null
            Http.post { if (!isFinishing) { games(sched.orEmpty()); roster(roster); place?.let { placeLine.text = it + " · " + placeLine.text } } }
        }
    }

    private val placeLine by lazy { Ui.text(this, intent.getStringExtra("record").orEmpty(), 15f, Ui.TEXT2, false, 1) }

    private fun header() {
        val c = this
        val color = intent.getIntExtra("color", 0).let { if (it != 0) it else SportsTeamBook.colorOf(league, teamId) }
        val band = Ui.hbox(c, 14).apply { setPadding(Ui.dp(c, 18), Ui.dp(c, 16), Ui.dp(c, 18), Ui.dp(c, 16)); background = Ui.halfBand(color, true); clipToOutline = true }
        band.addView(ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER; intent.getStringExtra("logo")?.takeIf { it.isNotEmpty() }?.let { ImageLoader.load(this, it, Ui.dp(c, 72), Ui.dp(c, 72), alpha = true) } }, LinearLayout.LayoutParams(Ui.dp(c, 72), Ui.dp(c, 72)))
        val mid = Ui.vbox(c)
        mid.addView(Ui.text(c, teamName, 30f, Ui.TEXT, true, 1))
        mid.addView(placeLine, Ui.matchWrap().apply { topMargin = Ui.dp(c, 4) })
        band.addView(mid, LinearLayout.LayoutParams(0, -2, 1f))
        val follow = Ui.button(c, "") { }
        fun label() { follow.text = if (SportsFollow.isTeam(league, teamId)) "★  Following" else "☆  Follow" }
        label(); follow.setOnClickListener { val on = SportsFollow.toggleTeam(league, teamId, teamName); Pop.toast(c, if (on) "Following $teamName" else "Stopped following $teamName"); label() }
        band.addView(follow)
        body.addView(band, Ui.matchWrap())
        follow.requestFocus()
    }

    private fun open(g: SportsGame) = startActivity(Intent(this, SportsGameActivity::class.java).putExtra("game", g.json().toString()))

    private fun games(all: List<SportsGame>) {
        val c = this; val now = System.currentTimeMillis(); val tz = TimeZone.getDefault(); val hide = Prefs.hideScores
        val time = { ms: Long -> android.text.format.DateFormat.getTimeFormat(c).format(java.util.Date(ms)) }
        val next = all.filter { it.state == GameState.LIVE || it.state == GameState.UPCOMING }.sortedBy { it.start }.take(5)
        val last = all.filter { it.state == GameState.FINAL }.sortedByDescending { it.start }.take(5)
        fun row(g: SportsGame): View {
            val me = listOfNotNull(g.home, g.away).firstOrNull { it.id == teamId }; val other = listOfNotNull(g.home, g.away).firstOrNull { it !== me }
            val vs = (if (g.home?.id == teamId) "vs " else "at ") + (other?.name ?: g.title)
            val score = if (!hide && g.state != GameState.UPCOMING && me?.score != null && other?.score != null) "${me.score}–${other.score}" else null
            val v = Ui.hbox(c, 10).apply { setPadding(Ui.dp(c, 14), Ui.dp(c, 10), Ui.dp(c, 14), Ui.dp(c, 10)); Ui.rowStyle(c, this, Ui.R_CARD, Ui.CARD); isFocusable = true; isClickable = true; setOnClickListener { open(g) } }
            v.addView(ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER; if (!other?.logo.isNullOrEmpty()) ImageLoader.load(this, other!!.logo, Ui.dp(c, 28), Ui.dp(c, 28), alpha = true) }, LinearLayout.LayoutParams(Ui.dp(c, 28), Ui.dp(c, 28)))
            val mid = Ui.vbox(c)
            mid.addView(Ui.text(c, vs, 15f, Ui.TEXT, true, 1)); mid.addView(Ui.text(c, SportsFormat.stateText(g, now, tz, time), 13f, Ui.DIM, false, 1), Ui.matchWrap().apply { topMargin = Ui.dp(c, 2) })
            v.addView(mid, LinearLayout.LayoutParams(0, -2, 1f))
            if (score != null) v.addView(Ui.text(c, score, 16f, Ui.TEXT, true, 1))
            return v
        }
        if (next.isNotEmpty()) { section("NEXT GAMES"); next.forEach { body.addView(row(it), Ui.matchWrap().apply { topMargin = Ui.dp(c, 4) }) } }
        if (last.isNotEmpty()) { section("LAST RESULTS"); last.forEach { body.addView(row(it), Ui.matchWrap().apply { topMargin = Ui.dp(c, 4) }) } }
    }

    private fun section(t: String) = body.addView(Ui.text(this, t, 13f, Ui.DIM, true), Ui.matchWrap().apply { topMargin = Ui.dp(this@SportsTeamActivity, 18); leftMargin = Ui.dp(this@SportsTeamActivity, 4) })

    private fun roster(list: List<SportsEspn.Player>?) {
        val c = this
        if (list.isNullOrEmpty()) return
        list.groupBy { it.group }.forEach { (group, players) ->
            section((group.ifEmpty { "Players" }).uppercase())
            players.chunked(cols).forEach { chunk ->
                val row = Ui.hbox(c, 8)
                chunk.forEach { p -> row.addView(playerCard(p), LinearLayout.LayoutParams(0, -2, 1f)) }
                repeat(cols - chunk.size) { row.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f)) }
                body.addView(row, Ui.matchWrap().apply { topMargin = Ui.dp(c, 4) })
            }
        }
    }

    private fun playerCard(p: SportsEspn.Player): View {
        val c = this
        val v = Ui.hbox(c, 10).apply { setPadding(Ui.dp(c, 10), Ui.dp(c, 8), Ui.dp(c, 10), Ui.dp(c, 8)); Ui.rowStyle(c, this, Ui.R_CARD, Ui.CARD); isFocusable = true }
        v.addView(ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; background = Ui.oval(Ui.FILL); clipToOutline = true; outlineProvider = android.view.ViewOutlineProvider.BACKGROUND; if (!p.photo.isNullOrEmpty()) ImageLoader.load(this, p.photo, Ui.dp(c, 40), Ui.dp(c, 40), alpha = false) }, LinearLayout.LayoutParams(Ui.dp(c, 40), Ui.dp(c, 40)))
        val mid = Ui.vbox(c)
        mid.addView(Ui.text(c, p.name, 14f, Ui.TEXT, true, 1))
        mid.addView(Ui.text(c, listOfNotNull(p.number.takeIf { it.isNotEmpty() }?.let { "#$it" }, p.position.takeIf { it.isNotEmpty() }, p.age?.let { "age $it" }, p.height.takeIf { it.isNotEmpty() }).joinToString("  ·  "), 12f, Ui.DIM, false, 1), Ui.matchWrap().apply { topMargin = Ui.dp(c, 1) })
        v.addView(mid, LinearLayout.LayoutParams(0, -2, 1f))
        v.gravity = Gravity.CENTER_VERTICAL
        return v
    }
}
