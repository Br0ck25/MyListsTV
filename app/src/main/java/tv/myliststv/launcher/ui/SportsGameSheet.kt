package tv.myliststv.launcher.ui

import android.app.Activity
import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import tv.myliststv.launcher.data.*
import java.util.TimeZone

/**
 * A game opened: the score line, its status, where and when, the key moments and team statistics when the feed has them (football matches of the
 * last week), and the league table with the two teams marked. With scores hidden there is no score, no moment and no statistic, only the teams,
 * the time and where it is shown. Also the table rows the Tables page draws.
 */
object SportsGameSheet {
    fun titleOf(g: SportsGame): String = if (g.home != null && g.away != null) (if (g.league.startsWith(SportsLeagues.DB)) "${g.home.name} v ${g.away.name}" else "${g.away.name} at ${g.home.name}") else g.title

    fun show(act: Activity, g: SportsGame, table: List<TableRow>) {
        val now = System.currentTimeMillis(); val tz = TimeZone.getDefault(); val hide = Prefs.hideScores
        val time = { ms: Long -> android.text.format.DateFormat.getTimeFormat(act).format(java.util.Date(ms)) }
        val s = Sheet(act, titleOf(g), g.leagueName)
        val line = if (g.home != null && g.away != null && !hide && g.state != GameState.UPCOMING && g.home.score != null && g.away.score != null) "${g.away.abbr} ${g.away.score}  –  ${g.home.score} ${g.home.abbr}" else null
        if (line != null) s.text(line)
        s.text(SportsFormat.stateText(g, now, tz, time))
        if (hide && g.home != null && g.state != GameState.UPCOMING) s.text("Scores are hidden. Turn that off in Follow to see them.")
        listOfNotNull(g.venue, g.round, SportsFormat.networks(g).takeIf { it.isNotEmpty() }?.let { "On $it" }).forEach { s.text(it) }
        if (g.state == GameState.UPCOMING) s.card(if (SportsFollow.hasReminder(g.id)) "Cancel the reminder" else "Remind me", "Shows in the bell when it is about to start") {
            val on = SportsFollow.toggleReminder(g, titleOf(g)); Pop.toast(act, tv.myliststv.launcher.services.SportsReminderNotifier.message(act, on)); s.dismiss()
        }
        if (g.state != GameState.FINAL && g.home != null) s.card("Record", "Saves it from a channel that shows it") { s.dismiss(); RecordSheet.game(act, g) }
        s.show()
        SportsGameExtras.attach(act, s, g)
        // Key moments and statistics for a played match (the football extras): fetched when the sheet is open, never when scores are hidden.
        if (!hide && g.league.startsWith(SportsLeagues.DB) && g.state != GameState.UPCOMING) Http.background {
            val d = SportsData.text("sportsdb/games/${g.id}.json").first?.let { SportsParse.detail(it) }
            Http.post { if (d != null) moments(s, g, d) }
        }
        if (table.isNotEmpty()) {
            val marked = setOfNotNull(g.home?.id, g.away?.id)
            val near = table.indexOfFirst { it.id in marked }.let { i -> if (i < 0) table.take(6) else table.drop((i - 2).coerceAtLeast(0)).take(6) }
            s.label("League table")
            near.forEach { r -> s.card("${r.pos}. ${r.name}", "P ${r.p}  W ${r.w}  D ${r.d}  L ${r.l}  GD ${r.gd}" + if (r.form.isNotEmpty()) "  ·  ${r.form}" else "", "${r.pts} pts", highlighted = r.id in marked) { } }
        }
    }

    private fun moments(s: Sheet, g: SportsGame, d: GameDetail) {
        if (d.moments.isNotEmpty()) {
            s.label("Key moments")
            d.moments.forEach { m -> s.card(m.player.ifEmpty { m.kind }, listOfNotNull(m.kind.takeIf { m.player.isNotEmpty() }, m.detail.takeIf { it.isNotEmpty() }, m.assist.takeIf { it.isNotEmpty() }?.let { "assist $it" }).joinToString(" · ").ifEmpty { null }, "${m.min}' ${if (m.home) g.home?.abbr.orEmpty() else g.away?.abbr.orEmpty()}") { } }
        }
        val stats = d.stats.filter { it.home.isNotEmpty() || it.away.isNotEmpty() }
        if (stats.isNotEmpty()) {
            s.label("Team stats")
            stats.forEach { st -> s.card(st.name, null, "${st.home.ifEmpty { "–" }}  |  ${st.away.ifEmpty { "–" }}") { } }
        }
    }

    // ---- The Tables page

    private fun cell(c: Context, t: String, w: Int, bold: Boolean = false): TextView = Ui.text(c, t, 13f, if (bold) Ui.TEXT else Ui.TEXT2, bold, 1).apply { gravity = Gravity.END }.also { it.layoutParams = LinearLayout.LayoutParams(Ui.dp(c, w), -2) }

    /** ESPN's standings for [league]: each group (a division, a conference) with its header and a row for each team; followed teams stand out. */
    fun standingRows(c: Context, st: SportsEspn.Standings, league: String): List<View> {
        val out = ArrayList<View>()
        for (grp in st.groups) {
            out += Ui.text(c, grp.name, 13f, Ui.DIM, true).apply { setPadding(Ui.dp(c, 10), Ui.dp(c, 12), Ui.dp(c, 10), Ui.dp(c, 2)) }
            out += Ui.hbox(c, 6).apply {
                setPadding(Ui.dp(c, 10), Ui.dp(c, 2), Ui.dp(c, 10), Ui.dp(c, 2)); gravity = Gravity.CENTER_VERTICAL
                addView(Ui.text(c, "#", 12f, Ui.DIM).also { it.layoutParams = LinearLayout.LayoutParams(Ui.dp(c, 24), -2) }); addView(View(c), LinearLayout.LayoutParams(Ui.dp(c, 22), 1))
                addView(Ui.text(c, "Team", 12f, Ui.DIM), LinearLayout.LayoutParams(0, -2, 1f))
                st.headers.forEach { h -> addView(cell(c, h, 40).also { it.setTextColor(Ui.DIM); Ui.size(it, 12f) }) }
            }
            grp.rows.forEachIndexed { i, r ->
                out += Ui.hbox(c, 6).apply {
                    gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(c, 10), Ui.dp(c, 6), Ui.dp(c, 10), Ui.dp(c, 6))
                    background = Ui.teamBand(c, SportsTeamBook.colorOf(league, r.id), Ui.R_PANEL, if (SportsFollow.isTeam(league, r.id)) Ui.BRAND else Ui.CLEAR); clipToOutline = true; foreground = Ui.menuRowBg(c, Ui.R_PANEL, selectedToo = false); isFocusable = true
                    addView(Ui.text(c, (i + 1).toString(), 13f, Ui.DIM, true, 1).also { it.layoutParams = LinearLayout.LayoutParams(Ui.dp(c, 24), -2) })
                    addView(ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER; if (!r.logo.isNullOrEmpty()) ImageLoader.load(this, r.logo, Ui.dp(c, 22), Ui.dp(c, 22), alpha = true) }, LinearLayout.LayoutParams(Ui.dp(c, 22), Ui.dp(c, 22)))
                    addView(Ui.text(c, if (SportsFollow.isTeam(league, r.id)) "${r.name}  \u2605" else r.name, 14f, Ui.TEXT, true, 1), LinearLayout.LayoutParams(0, -2, 1f))
                    r.cells.forEachIndexed { k, v ->
                        val x = cell(c, v, 40, k == r.cells.lastIndex && st.headers.last() == "Pts")
                        if (st.headers[k] == "Strk") x.setTextColor(if (v.startsWith("W")) Ui.GOOD else if (v.startsWith("L")) Ui.BAD else Ui.TEXT2)
                        addView(x)
                    }
                }
            }
        }
        return out
    }

    /** The header and a row for each team; the teams in [marked] stand out. Rows can take the focus, so the remote can scroll the table. */
    fun tableRows(c: Context, table: List<TableRow>, marked: Set<String>): List<View> {
        val head = Ui.hbox(c, 6).apply { setPadding(Ui.dp(c, 10), Ui.dp(c, 2), Ui.dp(c, 10), Ui.dp(c, 2)); gravity = Gravity.CENTER_VERTICAL }
        head.addView(Ui.text(c, "#", 12f, Ui.DIM).also { it.layoutParams = LinearLayout.LayoutParams(Ui.dp(c, 24), -2) }); head.addView(View(c), LinearLayout.LayoutParams(Ui.dp(c, 22), 1))
        head.addView(Ui.text(c, "Team", 12f, Ui.DIM), LinearLayout.LayoutParams(0, -2, 1f))
        for ((t, w) in listOf("P" to 26, "W" to 26, "D" to 26, "L" to 26, "GD" to 32, "Pts" to 34)) head.addView(cell(c, t, w).also { it.setTextColor(Ui.DIM); Ui.size(it, 12f) })
        return listOf<View>(head) + table.map { r ->
            Ui.hbox(c, 6).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(c, 10), Ui.dp(c, 6), Ui.dp(c, 10), Ui.dp(c, 6))
                Ui.rowStyle(c, this, fill = if (r.id in marked) Ui.BRAND_SOFT else Ui.CARD); isFocusable = true
                addView(Ui.text(c, r.pos.toString(), 13f, Ui.DIM, true, 1).also { it.layoutParams = LinearLayout.LayoutParams(Ui.dp(c, 24), -2) })
                addView(ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER; if (!r.badge.isNullOrEmpty()) ImageLoader.load(this, r.badge, Ui.dp(c, 22), Ui.dp(c, 22), alpha = true) }, LinearLayout.LayoutParams(Ui.dp(c, 22), Ui.dp(c, 22)))
                addView(Ui.text(c, r.name, 14f, Ui.TEXT, true, 1), LinearLayout.LayoutParams(0, -2, 1f))
                for ((t, w) in listOf(r.p to 26, r.w to 26, r.d to 26, r.l to 26, r.gd to 32)) addView(cell(c, t.toString(), w))
                addView(cell(c, r.pts.toString(), 34, true))
            }
        }
    }
}
