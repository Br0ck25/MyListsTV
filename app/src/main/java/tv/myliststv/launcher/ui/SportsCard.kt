package tv.myliststv.launcher.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import tv.myliststv.launcher.data.GameState
import tv.myliststv.launcher.data.ImageLoader
import tv.myliststv.launcher.data.SportsFollow
import tv.myliststv.launcher.data.SportsFormat
import tv.myliststv.launcher.data.SportsGame
import tv.myliststv.launcher.data.SportsTeam
import java.util.TimeZone

/**
 * What a game card shows (the inside of a [Card] of kind GAME): the league and the state at the top (LIVE with the clock, the start time in the
 * viewer's zone, Final), each team as a band in its own colour with its logo, short name (a star when it is followed) and score, and the network under
 * them. The score is left out when scores are hidden.
 */
class GameFace(private val c: Context) {
    private class Side(c: Context) {
        val logo = ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        val name = Ui.text(c, "", 15f, Ui.TEXT, true, 1)
        val record = Ui.text(c, "", 12f, Ui.DIM, false, 1)
        val score = Ui.text(c, "", 20f, Ui.TEXT, true, 1)
        val row = Ui.hbox(c, 8).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(c, 12), Ui.dp(c, 3), Ui.dp(c, 12), Ui.dp(c, 3)) }
        init {
            row.addView(logo, LinearLayout.LayoutParams(Ui.dp(c, 26), Ui.dp(c, 26)))
            row.addView(name, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(record)
            row.addView(score)
        }
    }

    val root = Ui.vbox(c).apply { setPadding(0, Ui.dp(c, 8), 0, Ui.dp(c, 8)); gravity = Gravity.CENTER_VERTICAL }
    /** A thin edge in the home team's colour (or the theme's), drawn at the left of the card. */
    val stripe = View(c)
    private val league = Ui.text(c, "", 11f, Ui.DIM, false, 1)
    private val leagueLogo = ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private val state = Ui.text(c, "", 12f, Ui.TEXT, true, 1)
    private val away = Side(c)
    private val home = Side(c)
    private val title = Ui.text(c, "", 15f, Ui.TEXT, true, 2)
    private val footer = Ui.text(c, "", 12f, Ui.DIM, false, 1)
    private val net = Ui.text(c, "", 11f, Ui.TEXT, true, 1).apply { setPadding(Ui.dp(c, 8), Ui.dp(c, 2), Ui.dp(c, 8), Ui.dp(c, 2)); background = Ui.rounded(c, Ui.SCRIM_SLATE, Ui.R_PILL) }
    private val foot = Ui.hbox(c, 6).apply { gravity = Gravity.CENTER_VERTICAL }
    private val done = View(c).apply { setBackgroundColor(Ui.BAD) }
    private val left = View(c).apply { setBackgroundColor(Ui.TRACK) }
    private val bar = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; visibility = View.GONE }

    init {
        val pad = Ui.dp(c, 12)
        val top = Ui.hbox(c, 6).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(pad, 0, pad, 0) }
        top.addView(leagueLogo, LinearLayout.LayoutParams(Ui.dp(c, 18), Ui.dp(c, 18)).apply { rightMargin = Ui.dp(c, 6) })
        top.addView(league, LinearLayout.LayoutParams(0, -2, 1f)); top.addView(state)
        root.addView(top, Ui.matchWrap())
        root.addView(away.row, Ui.matchWrap().apply { topMargin = Ui.dp(c, 6) })
        root.addView(home.row, Ui.matchWrap().apply { topMargin = Ui.dp(c, 2) })
        title.setPadding(pad, 0, pad, 0); foot.setPadding(pad, 0, pad, 0)
        root.addView(title, Ui.matchWrap().apply { topMargin = Ui.dp(c, 6) })
        foot.addView(footer, LinearLayout.LayoutParams(0, -2, 1f)); foot.addView(net)
        root.addView(foot, Ui.matchWrap().apply { topMargin = Ui.dp(c, 6) })
        bar.addView(done, LinearLayout.LayoutParams(0, -1, 0.5f)); bar.addView(left, LinearLayout.LayoutParams(0, -1, 0.5f))
        root.addView(bar, Ui.matchWrap().apply { setMargins(pad, Ui.dp(c, 6), pad, 0); height = Ui.dp(c, 3) })
    }

    private fun colorOf(g: SportsGame, t: SportsTeam) = if (t.color != 0) t.color else tv.myliststv.launcher.data.SportsTeamBook.colorOf(g.league, t.id)

    private fun side(s: Side, t: SportsTeam?, g: SportsGame, hide: Boolean, size: Int) {
        s.row.visibility = if (t == null) View.GONE else View.VISIBLE
        if (t == null) return
        s.name.text = if (SportsFollow.isTeam(g.league, t.id)) "${t.name}  ★" else t.name
        s.record.text = t.record; s.record.visibility = if (t.record.isEmpty()) View.GONE else View.VISIBLE
        s.row.background = Ui.teamBand(c, colorOf(g, t), 0)
        val score = SportsFormat.score(t, g, hide)
        s.score.text = score; s.score.visibility = if (score.isEmpty()) View.GONE else View.VISIBLE
        if (t.logo.isNullOrEmpty()) s.logo.setImageDrawable(null) else ImageLoader.load(s.logo, t.logo, size, size, alpha = true)
    }

    fun bind(g: SportsGame, hide: Boolean, now: Long = System.currentTimeMillis()) {
        val tz = TimeZone.getDefault()
        val time = { ms: Long -> android.text.format.DateFormat.getTimeFormat(c).format(java.util.Date(ms)) }
        val size = Ui.dp(c, 26)
        league.text = tv.myliststv.launcher.data.SportsLeagues.find(g.league)?.name ?: g.leagueName
        if (RecordSheet.activeFor(g) != null) league.text = android.text.SpannableStringBuilder(league.text).append("   \u25CF REC").also { it.setSpan(android.text.style.ForegroundColorSpan(Ui.BAD), it.length - 5, it.length, 0) }
        val logo = tv.myliststv.launcher.data.SportsTeamBook.leagueLogo(g.league)
        if (logo.isNullOrEmpty()) leagueLogo.visibility = View.GONE else { leagueLogo.visibility = View.VISIBLE; ImageLoader.load(leagueLogo, logo, Ui.dp(c, 18), Ui.dp(c, 18), alpha = true) }
        state.text = SportsFormat.stateText(g, now, tz, time)
        state.visibility = if (g.state == GameState.UPCOMING) View.GONE else View.VISIBLE   // an upcoming game shows its time at the bottom
        state.setTextColor(if (g.state == GameState.LIVE) Ui.BAD else Ui.TEXT)
        side(away, g.away, g, hide, size); side(home, g.home, g, hide, size)
        // A game with no two teams (golf, racing, wrestling) shows what it is called.
        title.visibility = if (g.home == null || g.away == null) View.VISIBLE else View.GONE
        title.text = g.title
        val parts = ArrayList<String>()
        if (g.state == GameState.UPCOMING) parts += SportsFormat.whenText(g, now, tz, time)
        else if ((g.state == GameState.FINAL || g.state == GameState.OTHER) && SportsFormat.dayOffset(g.start, now, tz) != 0) parts += SportsFormat.dayName(g.start, now, tz)
        g.venue?.takeIf { it.isNotEmpty() }?.let { parts += it }
        footer.text = parts.joinToString("  \u00B7  ")
        net.text = g.networks.take(2).joinToString(", "); net.visibility = if (net.text.isEmpty()) View.GONE else View.VISIBLE
        foot.visibility = if (footer.text.isEmpty() && net.text.isEmpty()) View.GONE else View.VISIBLE
        val p = SportsFormat.progress(g)
        bar.visibility = if (p == null) View.GONE else View.VISIBLE
        if (p != null) { (done.layoutParams as LinearLayout.LayoutParams).weight = p.coerceAtLeast(0.02f); (left.layoutParams as LinearLayout.LayoutParams).weight = (1f - p).coerceAtLeast(0.0001f); bar.requestLayout() }
        val tint = SportsFormat.tint(g.home?.color ?: 0, Ui.BG)
        stripe.setBackgroundColor(if (tint != 0) tint else Ui.BRAND)
    }
}
