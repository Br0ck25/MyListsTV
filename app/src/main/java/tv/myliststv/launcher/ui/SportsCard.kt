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
        val score = Ui.text(c, "", 20f, Ui.TEXT, true, 1)
        val row = Ui.hbox(c, 8).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(c, 12), Ui.dp(c, 3), Ui.dp(c, 12), Ui.dp(c, 3)) }
        init {
            row.addView(logo, LinearLayout.LayoutParams(Ui.dp(c, 26), Ui.dp(c, 26)))
            row.addView(name, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(score)
        }
    }

    val root = Ui.vbox(c).apply { setPadding(0, Ui.dp(c, 8), 0, Ui.dp(c, 8)); gravity = Gravity.CENTER_VERTICAL }
    /** A thin edge in the home team's colour (or the theme's), drawn at the left of the card. */
    val stripe = View(c)
    private val league = Ui.text(c, "", 11f, Ui.DIM, false, 1)
    private val state = Ui.text(c, "", 12f, Ui.TEXT, true, 1)
    private val away = Side(c)
    private val home = Side(c)
    private val title = Ui.text(c, "", 15f, Ui.TEXT, true, 2)
    private val footer = Ui.text(c, "", 12f, Ui.DIM, false, 1)

    init {
        val pad = Ui.dp(c, 12)
        val top = Ui.hbox(c, 6).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(pad, 0, pad, 0) }
        top.addView(league, LinearLayout.LayoutParams(0, -2, 1f)); top.addView(state)
        root.addView(top, Ui.matchWrap())
        root.addView(away.row, Ui.matchWrap().apply { topMargin = Ui.dp(c, 6) })
        root.addView(home.row, Ui.matchWrap().apply { topMargin = Ui.dp(c, 2) })
        title.setPadding(pad, 0, pad, 0); footer.setPadding(pad, 0, pad, 0)
        root.addView(title, Ui.matchWrap().apply { topMargin = Ui.dp(c, 6) })
        root.addView(footer, Ui.matchWrap().apply { topMargin = Ui.dp(c, 6) })
    }

    private fun colorOf(g: SportsGame, t: SportsTeam) = if (t.color != 0) t.color else tv.myliststv.launcher.data.SportsTeamBook.colorOf(g.league, t.id)

    private fun side(s: Side, t: SportsTeam?, g: SportsGame, hide: Boolean, size: Int) {
        s.row.visibility = if (t == null) View.GONE else View.VISIBLE
        if (t == null) return
        s.name.text = if (SportsFollow.isTeam(g.league, t.id)) "${t.name}  ★" else t.name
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
        state.text = SportsFormat.stateText(g, now, tz, time)
        state.setTextColor(if (g.state == GameState.LIVE) Ui.BAD else Ui.TEXT)
        side(away, g.away, g, hide, size); side(home, g.home, g, hide, size)
        // A game with no two teams (golf, racing, wrestling) shows what it is called.
        title.visibility = if (g.home == null || g.away == null) View.VISIBLE else View.GONE
        title.text = g.title
        footer.text = if (g.home == null && g.away == null && g.networks.isEmpty()) g.venue.orEmpty() else SportsFormat.footer(g, now, tz)
        footer.visibility = if (footer.text.isEmpty()) View.GONE else View.VISIBLE
        val tint = SportsFormat.tint(g.home?.color ?: 0, Ui.BG)
        stripe.setBackgroundColor(if (tint != 0) tint else Ui.BRAND)
    }
}
