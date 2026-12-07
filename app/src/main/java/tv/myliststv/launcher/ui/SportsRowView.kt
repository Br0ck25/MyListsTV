package tv.myliststv.launcher.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import tv.myliststv.launcher.data.*
import java.util.TimeZone

/**
 * A game as one wide row (the All events list on a TV): the league's mark at the left, the two teams one above the other as bands in their own colours with logo,
 * name, record and score, and at the right the state (LIVE with the period and clock, the start time, Final) with a bar of how far the game has gone. OK opens the
 * game, holding OK plays it in the window beside the list.
 */
object SportsRowView {
    fun build(c: Context, g: SportsGame, hide: Boolean, now: Long, open: () -> Unit, hold: () -> Unit): View {
        val tz = TimeZone.getDefault()
        val time = { ms: Long -> android.text.format.DateFormat.getTimeFormat(c).format(java.util.Date(ms)) }
        val row = Ui.hbox(c).apply {
            tag = g.id; isFocusable = true; isClickable = true; isLongClickable = true; clipToOutline = true
            background = Ui.rounded(c, Ui.CARD, Ui.R_CARD); foreground = Ui.focusBg(c, Ui.R_CARD, Ui.CLEAR)
            setOnClickListener { open() }; setOnLongClickListener { hold(); true }
        }
        val mark = FrameLayout(c).apply { setBackgroundColor(Ui.FILL) }
        SportsTeamBook.leagueLogo(g.league)?.takeIf { it.isNotEmpty() }?.let { url -> mark.addView(ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER; ImageLoader.load(this, url, Ui.dp(c, 40), Ui.dp(c, 40), alpha = true) }, FrameLayout.LayoutParams(Ui.dp(c, 40), Ui.dp(c, 40), Gravity.CENTER)) }
        row.addView(mark, LinearLayout.LayoutParams(Ui.dp(c, 64), -1))
        val teams = Ui.vbox(c)
        val two = listOfNotNull(g.away, g.home)
        if (two.size == 2) two.forEach { t ->
            val color = if (t.color != 0) t.color else SportsTeamBook.colorOf(g.league, t.id)
            val line = Ui.hbox(c, 10).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(c, 14), Ui.dp(c, 8), Ui.dp(c, 14), Ui.dp(c, 8)); background = Ui.teamBand(c, color, 0) }
            line.addView(ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER; if (!t.logo.isNullOrEmpty()) ImageLoader.load(this, t.logo, Ui.dp(c, 36), Ui.dp(c, 36), alpha = true) }, LinearLayout.LayoutParams(Ui.dp(c, 36), Ui.dp(c, 36)))
            val words = Ui.vbox(c)
            words.addView(Ui.text(c, if (SportsFollow.isTeam(g.league, t.id)) "${t.name}  ★" else t.name, 16f, Ui.TEXT, true, 1))
            if (t.record.isNotEmpty()) words.addView(Ui.text(c, t.record, 12f, Ui.TEXT2, false, 1))
            line.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
            val score = SportsFormat.score(t, g, hide)
            if (score.isNotEmpty()) line.addView(Ui.text(c, score, 26f, Ui.TEXT, true, 1))
            teams.addView(line, LinearLayout.LayoutParams(-1, 0, 1f))
        } else teams.addView(Ui.text(c, g.title, 16f, Ui.TEXT, true, 2).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(c, 14), 0, Ui.dp(c, 14), 0) }, LinearLayout.LayoutParams(-1, -1))
        row.addView(teams, LinearLayout.LayoutParams(0, Ui.dp(c, 104), 1f))
        // The state at the right
        val st = Ui.vbox(c).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(c, 14), Ui.dp(c, 6), Ui.dp(c, 8), Ui.dp(c, 6)) }
        if (g.state == GameState.LIVE) st.addView(Ui.text(c, "● LIVE", 12f, Ui.TEXT, true, 1).apply { setPadding(Ui.dp(c, 8), Ui.dp(c, 2), Ui.dp(c, 8), Ui.dp(c, 2)); background = Ui.rounded(c, Ui.BAD, Ui.R_PILL) }, Ui.wrap())
        val main = if (g.state == GameState.UPCOMING) SportsFormat.whenText(g, now, tz, time) else SportsFormat.stateText(g, now, tz, time).removePrefix("LIVE").removePrefix(" · ").removePrefix(" ")
        st.addView(Ui.text(c, main, 14f, Ui.TEXT, true, 2), Ui.matchWrap().apply { topMargin = Ui.dp(c, 4) })
        g.networks.take(2).joinToString(", ").takeIf { it.isNotEmpty() }?.let { st.addView(Ui.text(c, it, 12f, Ui.DIM, false, 1), Ui.matchWrap().apply { topMargin = Ui.dp(c, 2) }) }
        SportsFormat.progress(g)?.let { p ->
            val bar = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; background = Ui.rounded(c, Ui.TRACK, Ui.R_PILL); clipToOutline = true }
            bar.addView(View(c).apply { setBackgroundColor(Ui.BAD) }, LinearLayout.LayoutParams(0, -1, p.coerceIn(0.02f, 1f)))
            bar.addView(View(c), LinearLayout.LayoutParams(0, -1, (1f - p).coerceAtLeast(0.0001f)))
            st.addView(bar, Ui.matchWrap().apply { topMargin = Ui.dp(c, 6); height = Ui.dp(c, 4) })
        }
        row.addView(st, LinearLayout.LayoutParams(Ui.dp(c, 170), -1))
        row.addView(Ui.text(c, "›", 22f, Ui.DIM, true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(Ui.dp(c, 26), -1))
        return row
    }
}
