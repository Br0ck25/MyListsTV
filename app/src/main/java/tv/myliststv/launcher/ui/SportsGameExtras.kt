package tv.myliststv.launcher.ui

import android.app.Activity
import android.content.Intent
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import tv.myliststv.launcher.data.*
import tv.myliststv.launcher.screens.ClipActivity
import tv.myliststv.launcher.screens.LivePlayerActivity

/**
 * What is added under a game's details once they are open: where to watch it on the viewer's own channels (and a way to pick the right channel),
 * and, for the leagues ESPN covers, the score by period, the scoring plays, the highlight clips and where the two teams stand. The channels come first
 * and cost nothing; the rest is read from ESPN when the sheet is open ([SportsEspn]) and never when scores are hidden (they would show the score).
 */
object SportsGameExtras {
    fun attach(act: Activity, s: Sheet, g: SportsGame) {
        watch(act, s, g)
        if (!SportsLeagues.isEspn(g.league)) return
        val hide = Prefs.hideScores
        Http.background {
            val sum = if (hide || g.state == GameState.UPCOMING) null else try { SportsEspn.summary(g.league, g.id, g.state == GameState.LIVE) } catch (_: Exception) { null }
            val stand = if (SportsEspn.hasStandings(g.league)) try { SportsEspn.standings(g.league) } catch (_: Exception) { null } else null
            Http.post { if (!act.isFinishing) { sum?.let { summary(act, s, g, it) }; stand?.let { standing(s, g, it) } } }
        }
    }

    // ---- Where to watch

    private fun watch(act: Activity, s: Sheet, g: SportsGame) {
        if (!LiveTv.configured) return
        fun show() {
            Http.background {
                val picks = SportsWatch.picksFor(g)
                val found = SportsWatch.find(g, LiveTv.channels, { LiveTv.programmes(it) }, picks, System.currentTimeMillis())
                Http.post { if (!act.isFinishing) draw(act, s, g, found, picks.isNotEmpty()) }
            }
        }
        if (LiveTv.channels.isEmpty()) LiveTv.load(act, false, {}) { _, _ -> Http.post { show() } } else show()
    }

    private fun draw(act: Activity, s: Sheet, g: SportsGame, found: List<SportsWatch.Match>, hasPicks: Boolean) {
        s.label("WATCH ON YOUR CHANNELS")
        if (found.isEmpty()) s.text("None of your channels list this game. Know where it is on? Pick the channel and it is remembered.")
        val fmt = java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault())
        found.forEach { m ->
            val sub = when (m.why) {
                SportsWatch.Why.PICKED -> "Your pick" + (m.programme?.let { " · now: ${it.title}" } ?: "")
                SportsWatch.Why.GUIDE -> (if (m.onNow) "On now" else "At ${fmt.format(m.programme?.start ?: 0L)}") + (m.programme?.let { " · ${it.title}" } ?: "")
                SportsWatch.Why.NETWORK -> "The game's network" + (m.programme?.let { " · now: ${it.title}" } ?: "")
            }
            s.card("${m.channel.number}  ${m.channel.name}", sub, if (m.onNow && m.why != SportsWatch.Why.NETWORK) "LIVE" else null) {
                LiveTv.queue = found.map { it.channel }
                act.startActivity(Intent(act, LivePlayerActivity::class.java).putExtra("key", m.channel.key).putExtra("league", g.league).putExtra("game", g.id))
                s.dismiss()
            }
        }
        s.card("Pick a channel…", "Choose the channel this game is on") { pick(act, g) }
        if (hasPicks) s.card("Forget my picks for this game", null) { SportsWatch.picksFor(g).forEach { SportsWatch.unpick(g, it) }; Pop.toast(act, "Picks removed"); s.dismiss() }
    }

    /** Every channel, with a search box; the one chosen is remembered for this game or for every game of its league. */
    private fun pick(act: Activity, g: SportsGame) {
        val s = Sheet(act, "Pick the channel", "Type part of the channel's name.")
        var q = ""
        fun fill() {
            s.clearFrom(1)
            val all = LiveTv.channels.filter { q.isBlank() || it.name.contains(q.trim(), true) || it.number.toString() == q.trim() }.take(40)
            if (all.isEmpty()) s.text("No channel matches.")
            all.forEach { c -> s.card("${c.number}  ${c.name}", c.group.takeIf { it.isNotEmpty() }) {
                s.dismiss()
                Sheet.menu(act, c.name, "Use it for…", listOf(
                    "Just this game" to { SportsWatch.pick(g, c.key, false); Pop.toast(act, "Remembered for this game") },
                    "Every ${SportsLeagues.find(g.league)?.name ?: g.leagueName} game" to { SportsWatch.pick(g, c.key, true); Pop.toast(act, "Remembered for every ${SportsLeagues.find(g.league)?.name ?: g.leagueName} game") }))
            } }
        }
        val field = s.field("Search channels", "") { v -> q = v; fill() }
        field.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
            override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
            override fun afterTextChanged(e: android.text.Editable?) { q = e?.toString().orEmpty(); fill() }
        })
        fill(); s.show()
    }

    // ---- Period scores, scoring plays, highlights

    private fun summary(act: Activity, s: Sheet, g: SportsGame, sum: SportsEspn.Summary) {
        if (sum.periods.isNotEmpty() && sum.labels.isNotEmpty()) {
            val c = act
            val t = Ui.vbox(c).apply { setPadding(Ui.dp(c, 14), Ui.dp(c, 10), Ui.dp(c, 14), Ui.dp(c, 10)) }
            fun row(name: String, cells: List<String>, total: String, head: Boolean) {
                val r = Ui.hbox(c, 4).apply { gravity = Gravity.CENTER_VERTICAL }
                r.addView(Ui.text(c, name, 14f, if (head) Ui.DIM else Ui.TEXT, !head, 1), LinearLayout.LayoutParams(0, -2, 1f))
                (cells + total).forEachIndexed { i, x -> r.addView(Ui.text(c, x, 14f, if (head) Ui.DIM else if (i == cells.size) Ui.TEXT else Ui.TEXT2, i == cells.size && !head, 1).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(Ui.dp(c, 34), -2)) }
                t.addView(r, Ui.matchWrap().apply { topMargin = Ui.dp(c, 4) })
            }
            row("", sum.labels, "T", true)
            sum.periods.forEach { row(it.abbr, it.cells, it.total, false) }
            s.label("SCORE BY PERIOD"); s.box(t)
        }
        if (sum.plays.isNotEmpty()) {
            s.label("SCORING")
            sum.plays.take(16).forEach { p ->
                val who = listOfNotNull(g.home, g.away).firstOrNull { it.id == p.teamId }?.abbr
                val score = if (p.away.isNotEmpty() && p.home.isNotEmpty() && g.away != null && g.home != null) "${g.away.abbr} ${p.away}  ${g.home.abbr} ${p.home}" else null
                s.card(listOf(p.period, p.clock).filter { it.isNotEmpty() }.joinToString(" ") + (who?.let { "  ·  $it" } ?: ""), p.text.takeIf { it.isNotEmpty() }, score) { }
            }
        }
        if (sum.videos.isNotEmpty()) {
            s.label("HIGHLIGHTS")
            sum.videos.take(6).forEach { v ->
                s.card(v.title.ifEmpty { "Clip" }, null, if (v.seconds > 0) "${v.seconds / 60}:%02d".format(v.seconds % 60) else null) {
                    act.startActivity(Intent(act, ClipActivity::class.java).putExtra("url", v.url).putExtra("title", v.title)); s.dismiss()
                }
            }
        }
    }

    // ---- Where the teams stand

    private fun standing(s: Sheet, g: SportsGame, st: SportsEspn.Standings) {
        val ids = setOfNotNull(g.home?.id, g.away?.id)
        val grp = st.groups.firstOrNull { gr -> gr.rows.any { it.id in ids } } ?: return
        val i = grp.rows.indexOfFirst { it.id in ids }
        val near = grp.rows.drop((i - 2).coerceAtLeast(0)).take(6)
        val offset = (i - 2).coerceAtLeast(0)
        s.label(grp.name.ifEmpty { "Standings" })
        near.forEachIndexed { k, r ->
            s.card("${offset + k + 1}. ${r.name}", st.headers.zip(r.cells).filter { it.second.isNotEmpty() }.joinToString("  ") { "${it.first} ${it.second}" }, null, highlighted = r.id in ids) { }
        }
    }
}
