package tv.myliststv.launcher.screens

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import tv.myliststv.launcher.R
import tv.myliststv.launcher.data.*
import tv.myliststv.launcher.ui.*
import java.util.TimeZone

/**
 * One game on a page of its own (what opens from a game card or the big card): the two teams on bands of their colours with their record, place in the
 * table, last five results and chance of winning, the time (or the score) beside them, where to watch on the viewer's own channels, buttons to be
 * reminded or follow either team, and three panels: the form of both teams, the match details with the win chance, and the table with the teams marked.
 * Live and finished games add the score by period, the scoring plays and the highlights. A live game refreshes every 15 seconds. Extra: "game" (a game as JSON).
 * Everything beyond the game itself is read from ESPN when the page opens ([SportsEspn]) and never kept; with scores hidden nothing that shows a score is drawn.
 */
class SportsGameActivity : Activity() {
    private lateinit var game: SportsGame
    private val heroBox by lazy { Ui.vbox(this) }
    private val watchBox by lazy { Ui.vbox(this) }
    private val addonBox by lazy { Ui.vbox(this) }
    private val panelsBox by lazy { Ui.vbox(this) }
    private val extraBox by lazy { Ui.vbox(this) }
    private val chips by lazy { Ui.hbox(this, 8) }
    private val places = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val forms = java.util.concurrent.ConcurrentHashMap<String, List<Char>>()
    private var winHome: Double? = null
    private var ex: GameExtras = GameExtras()
    private var standings: SportsEspn.Standings? = null
    private var summaryShown = false
    private val handler = Handler(Looper.getMainLooper())
    private val hide get() = Prefs.hideScores
    private val upright by lazy { Phone.portrait(this) }
    private var started = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        game = try { SportsGame.from(JSONObject(intent.getStringExtra("game").orEmpty())) } catch (_: Exception) { null } ?: run { finish(); return }
        val c = this
        val side = Ui.dp(c, Phone.edge(c, 48))
        val root = FrameLayout(c).apply { setBackgroundColor(Ui.BG) }
        root.addView(View(c).apply { background = Ui.wash() }, FrameLayout.LayoutParams(-1, -1))
        val page = Ui.vbox(c).apply { setPadding(side, Ui.dp(c, if (Phone.isPhone(c)) 8 else 20), side, Ui.dp(c, 40)) }

        val top = Ui.hbox(c, 12).apply { gravity = Gravity.CENTER_VERTICAL }
        if (Phone.isPhone(c)) top.addView(Ui.iconButton(c, R.drawable.ic_back, "Back") { finish() }, LinearLayout.LayoutParams(Ui.dp(c, 40), Ui.dp(c, 40)))
        else top.addView(Ui.button(c, "‹  Sports") { finish() })
        top.addView(Ui.text(c, listOfNotNull(game.leagueName.ifEmpty { null }, game.round, game.venue).joinToString("  ·  "), 15f, Ui.DIM, false, if (upright) 2 else 1), LinearLayout.LayoutParams(0, -2, 1f))
        page.addView(top, Ui.matchWrap())
        page.addView(heroBox, Ui.matchWrap().apply { topMargin = Ui.dp(c, 12) })
        page.addView(Ui.text(c, "WATCH ON YOUR CHANNELS", 13f, Ui.DIM, true), Ui.matchWrap().apply { topMargin = Ui.dp(c, 18); leftMargin = Ui.dp(c, 4) })
        page.addView(watchBox, Ui.matchWrap().apply { topMargin = Ui.dp(c, 4) })
        page.addView(addonBox, Ui.matchWrap())
        page.addView(HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; clipToPadding = false; setPadding(Ui.dp(c, 2), Ui.dp(c, 4), Ui.dp(c, 2), Ui.dp(c, 4)); addView(chips) }, Ui.matchWrap().apply { topMargin = Ui.dp(c, 8) })
        page.addView(panelsBox, Ui.matchWrap().apply { topMargin = Ui.dp(c, 14) })
        page.addView(extraBox, Ui.matchWrap().apply { topMargin = Ui.dp(c, 6) })
        root.addView(ScrollView(c).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; isFillViewport = true; addView(page) }, FrameLayout.LayoutParams(-1, -1))
        if (Phone.isPhone(c)) Phone.edgeToEdge(this)
        setContentView(root)
        if (Phone.isPhone(c)) Phone.fitBars(root, listOf(top), listOf(page))

        buildChips(); render(); reloadWatch(); SportsGameExtras.addons(this, PageOut(addonBox), game)
        chips.getChildAt(0)?.requestFocus(); keepFocus()
        load()
    }

    override fun onResume() { super.onResume(); if (started) { reloadWatch(); keepFocus() }; started = true; scheduleLive() }

    /** When what was under the focus is redrawn the focus is lost, and Down then jumps far down the page: put it back on the first button. */
    private fun keepFocus() { handler.postDelayed({ if (!isFinishing && currentFocus == null) chips.getChildAt(0)?.requestFocus() }, 400) }
    override fun onPause() { super.onPause(); handler.removeCallbacksAndMessages(null) }

    // ---- The data

    private fun teams() = listOfNotNull(game.away, game.home)

    private fun load() {
        val g = game
        Http.background {
            teams().forEach { t -> forms[t.id] = form(g, t.id) ; Http.post { if (!isFinishing) render() } }
            val st = if (SportsEspn.hasStandings(g.league)) try { SportsEspn.standings(g.league) } catch (_: Exception) { null } else null
            if (st != null) teams().forEach { t -> SportsEspn.placeOf(st, t.id)?.let { places[t.id] = it } }
            val sum = if (hide && g.state != GameState.UPCOMING || !SportsLeagues.isEspn(g.league)) null else try { SportsEspn.summary(g.league, g.id, g.state == GameState.LIVE) } catch (_: Exception) { null }
            Http.post {
                if (isFinishing) return@post
                standings = st; winHome = sum?.homeWin; ex = sum?.extras ?: GameExtras(); render()
                if (sum != null && !summaryShown) { summaryShown = true; extraBox.removeAllViews(); val out = PageOut(extraBox); SportsGameExtras.summary(this, out, g, sum); SportsGameExtras.extras(this, out, g, sum.extras) }
            }
        }
    }

    /** The last five results of a team (oldest first): W, L or D, from its season in ESPN's schedule. Empty when scores are hidden or it cannot be read. */
    private fun form(g: SportsGame, teamId: String): List<Char> {
        if (hide || !SportsLeagues.isEspn(g.league)) return emptyList()
        val all = try { SportsEspn.teamSchedule(g.league, teamId) } catch (_: Exception) { null } ?: return emptyList()
        return all.filter { it.state == GameState.FINAL && it.id != g.id }.sortedByDescending { it.start }.take(5).mapNotNull { x ->
            val me = listOfNotNull(x.home, x.away).firstOrNull { it.id == teamId } ?: return@mapNotNull null
            val other = listOfNotNull(x.home, x.away).firstOrNull { it !== me } ?: return@mapNotNull null
            val a = me.score?.toDoubleOrNull() ?: return@mapNotNull null; val b = other.score?.toDoubleOrNull() ?: return@mapNotNull null
            if (a > b) 'W' else if (a < b) 'L' else 'D'
        }.reversed()
    }

    private fun scheduleLive() {
        handler.removeCallbacksAndMessages(null)
        if (game.state != GameState.LIVE) return
        handler.postDelayed({
            val id = game.id; val lg = game.league
            Http.background {
                val fresh = try { SportsEspn.scoreboard(lg)?.firstOrNull { it.id == id } } catch (_: Exception) { null }
                Http.post { if (!isFinishing) { if (fresh != null) game = SportsDelay.apply(listOf(fresh), SportsDelay.delayMs()).first(); render(); scheduleLive() } }
            }
        }, SportsData.LIVE_REFRESH_MS)
    }

    // ---- Where to watch

    private fun reloadWatch() {
        watchBox.removeAllViews()
        if (!LiveTv.configured) { watchBox.addView(Ui.text(this, "Add a playlist in Live TV settings to watch from here.", 14f, Ui.DIM), Ui.matchWrap()); return }
        val out = PageOut(watchBox, skipFirstLabel = true)
        SportsGameExtras.watch(this, out, game)
    }

    /** The extras' rows on the page: a heading, a paragraph and cards that take the focus. */
    private inner class PageOut(val box: LinearLayout, val skipFirstLabel: Boolean = false) : SportsGameExtras.Out {
        private var skip = skipFirstLabel
        override fun label(t: String) {
            if (skip) { skip = false; return }
            box.addView(Ui.text(this@SportsGameActivity, t, 13f, Ui.DIM, true), Ui.matchWrap().apply { topMargin = Ui.dp(this@SportsGameActivity, 14); leftMargin = Ui.dp(this@SportsGameActivity, 4) })
        }
        override fun text(msg: CharSequence) { box.addView(Ui.text(this@SportsGameActivity, msg, 14f, Ui.TEXT2).apply { setLineSpacing(0f, 1.15f) }, Ui.matchWrap().apply { topMargin = Ui.dp(this@SportsGameActivity, 4) }) }
        override fun card(title: String, sub: String?, trailing: String?, highlighted: Boolean, onClick: () -> Unit) {
            val c = this@SportsGameActivity
            val v = Ui.hbox(c).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(c, 14), Ui.dp(c, 10), Ui.dp(c, 14), Ui.dp(c, 10))
                Ui.rowStyle(c, this, Ui.R_CARD, if (highlighted) Ui.BRAND_SOFT else Ui.CARD); isFocusable = true; isClickable = true; setOnClickListener { onClick() }
            }
            val mid = Ui.vbox(c)
            mid.addView(Ui.text(c, title, 15f, Ui.TEXT, true, 1))
            if (!sub.isNullOrBlank()) mid.addView(Ui.text(c, sub, 13f, Ui.DIM, false, 2), Ui.matchWrap().apply { topMargin = Ui.dp(c, 2) })
            v.addView(mid, LinearLayout.LayoutParams(0, -2, 1f))
            if (!trailing.isNullOrBlank()) v.addView(Ui.text(c, trailing, 13f, Ui.DIM, true), LinearLayout.LayoutParams(-2, -2).apply { leftMargin = Ui.dp(c, 12) })
            box.addView(v, Ui.matchWrap().apply { topMargin = Ui.dp(c, 4) })
            keepFocus()
        }
        override fun box(v: View) { v.background = Ui.rounded(this@SportsGameActivity, Ui.CARD, Ui.R_CARD); box.addView(v, Ui.matchWrap().apply { topMargin = Ui.dp(this@SportsGameActivity, 6) }) }
        override fun dismiss() { reloadWatch() }
        override val canReset get() = box === watchBox
        override fun reset() { box.removeAllViews(); skip = skipFirstLabel }
    }

    // ---- The buttons

    private fun buildChips() {
        val c = this
        chips.removeAllViews()
        val g = game
        if (g.state == GameState.UPCOMING) {
            val b = Ui.button(c, "") { }
            fun label() { b.text = if (SportsFollow.hasReminder(g.id)) "🔔  Cancel the reminder" else "🔔  Remind me" }
            label(); b.setOnClickListener { val on = SportsFollow.toggleReminder(g, SportsGameSheet.titleOf(g)); Pop.toast(c, tv.myliststv.launcher.services.SportsReminderNotifier.message(c as android.app.Activity, on)); label() }
            chips.addView(b)
        }
        if (g.state != GameState.FINAL && g.home != null) {
            // Red while this game is recording or scheduled; a tap then stops it (or takes it off the schedule).
            val b = Ui.button(c, "") { }
            fun label() {
                val r = RecordSheet.activeFor(g)
                b.text = if (r == null) "\u25CF  Record" else if (r.state == Rec.RECORDING) "\u25CF  Recording \u00B7 tap to stop" else "\u25CF  Scheduled \u00B7 tap to cancel"
                b.setTextColor(if (r == null) Ui.TEXT else Ui.BAD)
            }
            val follow: () -> Unit = { b.post { label() } }
            label()
            b.setOnClickListener { val r = RecordSheet.activeFor(g); if (r == null) RecordSheet.game(c, g) else RecordSheet.cancel(c, r) }
            b.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) { Recs.listen(follow) }
                override fun onViewDetachedFromWindow(v: View) { Recs.unlisten(follow) }
            })
            chips.addView(b)
        }
        teams().forEach { t ->
            val b = Ui.button(c, "") { }
            fun label() { b.text = (if (SportsFollow.isTeam(g.league, t.id)) "★  " else "☆  ") + t.name }
            label(); b.setOnClickListener { val on = SportsFollow.toggleTeam(g.league, t.id, t.name); Pop.toast(c, if (on) "Following ${t.name}" else "Stopped following ${t.name}"); label(); render() }
            chips.addView(b)
        }
    }

    // ---- The page

    private fun colorOf(t: SportsTeam) = if (t.color != 0) t.color else SportsTeamBook.colorOf(game.league, t.id)

    private fun render() {
        val c = this; val g = game
        heroBox.removeAllViews(); panelsBox.removeAllViews()
        val hero = if (upright) Ui.vbox(c) else Ui.hbox(c, 0)
        val rows = Ui.vbox(c)
        val away = g.away; val home = g.home
        if (away != null) rows.addView(teamRow(away, "Away", g))
        if (home != null) rows.addView(teamRow(home, "Home", g), Ui.matchWrap().apply { topMargin = Ui.dp(c, 2) })
        hero.addView(rows, if (upright) Ui.matchWrap() else LinearLayout.LayoutParams(0, -2, 2f))
        hero.addView(timePanel(g), if (upright) Ui.matchWrap().apply { topMargin = Ui.dp(c, 2) } else LinearLayout.LayoutParams(0, -1, 1f))
        val frame = FrameLayout(c).apply { clipToOutline = true; background = Ui.rounded(c, Ui.CARD, Ui.R_PANEL); addView(hero, FrameLayout.LayoutParams(-1, -2)) }
        heroBox.addView(frame, Ui.matchWrap())

        val panels = if (upright) Ui.vbox(c) else Ui.hbox(c, 12)
        fun add(p: View) = panels.addView(p, if (upright) Ui.matchWrap().apply { topMargin = Ui.dp(c, 10) } else LinearLayout.LayoutParams(0, -1, 1f))
        add(formPanel(g)); add(infoPanel(g)); standingsPanel(g)?.let { add(it) }
        panelsBox.addView(panels, if (upright) Ui.matchWrap() else LinearLayout.LayoutParams(-1, Ui.dp(c, 250)))
    }

    private fun teamRow(t: SportsTeam, side: String, g: SportsGame): View {
        val c = this
        val row = Ui.hbox(c, 12).apply {
            setPadding(Ui.dp(c, 16), Ui.dp(c, 12), Ui.dp(c, 16), Ui.dp(c, 12)); background = Ui.halfBand(colorOf(t), true)
            if (t.id.isNotEmpty() && SportsLeagues.isEspn(g.league)) {
                isFocusable = true; isClickable = true; foreground = Ui.menuRowBg(c, Ui.R_CARD, selectedToo = false)
                setOnClickListener { startActivity(android.content.Intent(c, SportsTeamActivity::class.java).putExtra("league", g.league).putExtra("id", t.id).putExtra("name", t.name).putExtra("logo", t.logo.orEmpty()).putExtra("color", colorOf(t)).putExtra("record", t.record)) }
            }
        }
        row.addView(ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER; if (!t.logo.isNullOrEmpty()) ImageLoader.load(this, t.logo, Ui.dp(c, 52), Ui.dp(c, 52), alpha = true) }, LinearLayout.LayoutParams(Ui.dp(c, 52), Ui.dp(c, 52)))
        val mid = Ui.vbox(c).apply { minimumWidth = Ui.dp(c, if (upright) 0 else 200) }   // the name keeps its room: the table, form and win figures beside it wrap instead of squeezing it to "M…"
        mid.addView(Ui.text(c, t.name + if (SportsFollow.isTeam(g.league, t.id)) "  ★" else "", if (upright) 20f else 26f, Ui.TEXT, true, 2))
        val place = places[t.id]
        mid.addView(Ui.text(c, listOfNotNull(t.record.takeIf { it.isNotEmpty() }, side, place.takeIf { upright }).joinToString("  ·  "), 14f, Ui.TEXT2, false, 2), Ui.matchWrap().apply { topMargin = Ui.dp(c, 2) })
        row.addView(mid, LinearLayout.LayoutParams(0, -2, 1f))
        if (!upright) {
            stat(row, "TABLE", Ui.text(c, place ?: "–", 15f, Ui.TEXT, true, 2).apply { maxWidth = Ui.dp(c, 150); gravity = Gravity.CENTER })   // a long place ("16th in Southeastern Conference") wraps instead of pushing FORM off the card
            val f = forms[t.id].orEmpty()
            if (f.isNotEmpty()) stat(row, "FORM", squares(f, 18))
            val w = winOf(t, g)
            if (w != null) stat(row, "WIN", Ui.text(c, "${Math.round(w)}%", 24f, Ui.TEXT, true, 1))
        }
        return row
    }

    private fun stat(row: LinearLayout, title: String, v: View) {
        val c = this
        val box = Ui.vbox(c).apply { gravity = Gravity.CENTER_HORIZONTAL }
        box.addView(Ui.text(c, title, 11f, Ui.TEXT2, true, 1).apply { gravity = Gravity.CENTER })
        box.addView(v, LinearLayout.LayoutParams(-2, -2).apply { topMargin = Ui.dp(c, 3); gravity = Gravity.CENTER_HORIZONTAL })
        row.addView(box, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = Ui.dp(c, 14) })
    }

    /** The chance (0 to 100) that [t] wins, while the game is still to be played. */
    private fun winOf(t: SportsTeam, g: SportsGame): Double? {
        val h = winHome ?: return null
        if (g.state == GameState.FINAL || g.state == GameState.OTHER) return null
        return if (t.id == g.home?.id) h else 100 - h
    }

    private fun squares(f: List<Char>, size: Int): View {
        val c = this
        val r = Ui.hbox(c, 4)
        f.forEach { ch ->
            r.addView(Ui.text(c, ch.toString(), 11f, Ui.TEXT, true, 1).apply {
                gravity = Gravity.CENTER; background = Ui.rounded(c, when (ch) { 'W' -> Ui.GOOD; 'L' -> Ui.BAD; else -> Ui.TOGGLE_OFF }, Ui.R_TILE)
            }, LinearLayout.LayoutParams(Ui.dp(c, size), Ui.dp(c, size)))
        }
        return r
    }

    private fun timePanel(g: SportsGame): View {
        val c = this
        val now = System.currentTimeMillis(); val tz = TimeZone.getDefault()
        val time = { ms: Long -> android.text.format.DateFormat.getTimeFormat(c).format(java.util.Date(ms)) }
        val box = Ui.vbox(c).apply { gravity = Gravity.CENTER; setPadding(Ui.dp(c, 16), Ui.dp(c, 14), Ui.dp(c, 16), Ui.dp(c, 14)); background = Ui.rounded(c, Ui.FILL, Ui.R_CARD) }
        val showScore = !hide && g.state != GameState.UPCOMING && g.home?.score != null && g.away?.score != null
        val date = java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.getDefault()).format(java.util.Date(g.start)).uppercase()
        if (!showScore) box.addView(Ui.text(c, date, 12f, Ui.DIM, true, 1).apply { gravity = Gravity.CENTER })
        val big = when {
            showScore -> "${g.away?.score}  –  ${g.home?.score}"
            g.hasTime -> time(g.start)
            else -> "TBD"
        }
        box.addView(Ui.text(c, big, if (upright) 30f else 34f, Ui.TEXT, true, 1).apply { gravity = Gravity.CENTER }, Ui.matchWrap().apply { topMargin = Ui.dp(c, 2) })
        val line = when (g.state) {
            GameState.UPCOMING -> until(g.start - now)
            else -> SportsFormat.stateText(g, now, tz, time)
        }
        box.addView(Ui.text(c, line, 14f, if (g.state == GameState.LIVE) Ui.GOOD else Ui.TEXT2, g.state == GameState.LIVE, 1).apply { gravity = Gravity.CENTER }, Ui.matchWrap().apply { topMargin = Ui.dp(c, 4) })
        SportsFormat.networks(g).takeIf { it.isNotEmpty() }?.let { n ->
            box.addView(Ui.text(c, n, 13f, Ui.TEXT, true, 1).apply { setPadding(Ui.dp(c, 12), Ui.dp(c, 4), Ui.dp(c, 12), Ui.dp(c, 4)); background = Ui.rounded(c, Ui.FILL_STRONG, Ui.R_PILL) }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = Ui.dp(c, 8) })
        }
        return box
    }

    /** "in 1 day 11 h", "in 3 h 20 min", "in 12 min", "starting now". */
    private fun until(ms: Long): String {
        if (ms <= 60_000L) return "starting now"
        val m = ms / 60_000L; val d = m / 1440; val h = (m % 1440) / 60; val mi = m % 60
        return "in " + when { d > 0 -> "$d day${if (d > 1) "s" else ""}" + (if (h > 0) " $h h" else ""); h > 0 -> "$h h" + (if (mi > 0) " $mi min" else ""); else -> "$mi min" }
    }

    private fun panel(title: String): LinearLayout {
        val c = this
        return Ui.vbox(c).apply { setPadding(Ui.dp(c, 16), Ui.dp(c, 14), Ui.dp(c, 16), Ui.dp(c, 14)); background = Ui.rounded(c, Ui.CARD, Ui.R_PANEL); addView(Ui.text(c, title, 12f, Ui.DIM, true, 1)) }
    }

    private fun formPanel(g: SportsGame): View {
        val c = this
        val p = panel("FORM · LAST FIVE")
        val rows = teams().filter { forms[it.id].orEmpty().isNotEmpty() }
        if (hide) p.addView(Ui.text(c, "Results are hidden. Turn that off in Follow to see them.", 14f, Ui.TEXT2).apply { setLineSpacing(0f, 1.15f) }, Ui.matchWrap().apply { topMargin = Ui.dp(c, 10) })
        else if (rows.isEmpty()) p.addView(Ui.text(c, "No results to show yet.", 14f, Ui.DIM), Ui.matchWrap().apply { topMargin = Ui.dp(c, 10) })
        rows.forEach { t ->
            val r = Ui.hbox(c, 12)
            r.addView(Ui.text(c, t.name, 16f, Ui.TEXT, true, 1), LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(squares(forms[t.id].orEmpty(), 26))
            p.addView(r, Ui.matchWrap().apply { topMargin = Ui.dp(c, 12) })
        }
        return p
    }

    private fun infoPanel(g: SportsGame): View {
        val c = this
        val p = panel("MATCH INFO")
        g.venue?.let { p.addView(Ui.text(c, it, 16f, Ui.TEXT, true), Ui.matchWrap().apply { topMargin = Ui.dp(c, 10) }) }
        g.round?.let { p.addView(Ui.text(c, it, 14f, Ui.TEXT2), Ui.matchWrap().apply { topMargin = Ui.dp(c, 4) }) }
        val more = listOfNotNull(ex.city, listOfNotNull(ex.tempF?.let { "$it\u00B0F" }, ex.conditions).joinToString(" \u00B7 ").ifEmpty { null }, ex.referee?.let { "Referee: $it" }, ex.attendance?.let { "Attendance: %,d".format(it) })
        more.forEach { p.addView(Ui.text(c, it, 14f, Ui.TEXT2), Ui.matchWrap().apply { topMargin = Ui.dp(c, 4) }) }
        val h = winHome; val home = g.home; val away = g.away
        if (h != null && home != null && away != null && g.state != GameState.FINAL && g.state != GameState.OTHER) {
            p.addView(Ui.text(c, "WIN PROBABILITY", 12f, Ui.DIM, true, 1), Ui.matchWrap().apply { topMargin = Ui.dp(c, 16) })
            val a = (100 - h).coerceIn(0.0, 100.0)
            val bar = Ui.hbox(c, 0).apply { clipToOutline = true; background = Ui.rounded(c, Ui.FILL, Ui.R_TILE) }
            fun seg(t: SportsTeam, pct: Double) = Ui.text(c, if (pct >= 14) "${Math.round(pct)}%" else "", 12f, Ui.TEXT, true, 1).apply { gravity = Gravity.CENTER; setBackgroundColor(colorOf(t).let { if (it == 0) Ui.BRAND_FILL else it or Ui.BG }) }
            bar.addView(seg(away, a), LinearLayout.LayoutParams(0, Ui.dp(c, 26), a.toFloat().coerceAtLeast(0.01f)))
            bar.addView(seg(home, h), LinearLayout.LayoutParams(0, Ui.dp(c, 26), h.coerceIn(0.0, 100.0).toFloat().coerceAtLeast(0.01f)))
            p.addView(bar, Ui.matchWrap().apply { topMargin = Ui.dp(c, 6) })
            val names = Ui.hbox(c)
            names.addView(Ui.text(c, away.abbr, 11f, Ui.DIM, true, 1), LinearLayout.LayoutParams(0, -2, 1f)); names.addView(Ui.text(c, home.abbr, 11f, Ui.DIM, true, 1).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 1f))
            p.addView(names, Ui.matchWrap().apply { topMargin = Ui.dp(c, 4) })
        }
        if (g.venue == null && g.round == null && winHome == null) p.addView(Ui.text(c, listOfNotNull(g.leagueName.ifEmpty { null }, SportsFormat.networks(g).takeIf { it.isNotEmpty() }?.let { "On $it" }).joinToString("\n").ifEmpty { "No more details yet." }, 14f, Ui.TEXT2), Ui.matchWrap().apply { topMargin = Ui.dp(c, 10) })
        return p
    }

    private fun standingsPanel(g: SportsGame): View? {
        val c = this
        val st = standings ?: return null
        val ids = setOfNotNull(g.home?.id, g.away?.id)
        val grp = st.groups.firstOrNull { gr -> gr.rows.any { it.id in ids } } ?: return null
        val i = grp.rows.indexOfFirst { it.id in ids }
        val from = (i - 2).coerceAtLeast(0)
        val p = panel(grp.name.ifEmpty { "TABLE" }.uppercase())
        val cols = st.headers.take(3)
        val head = Ui.hbox(c, 4).apply { setPadding(Ui.dp(c, 8), 0, Ui.dp(c, 8), 0) }
        head.addView(View(c), LinearLayout.LayoutParams(Ui.dp(c, 24), 1)); head.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
        cols.forEach { h -> head.addView(Ui.text(c, h, 11f, Ui.DIM, true, 1).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(Ui.dp(c, 36), -2)) }
        p.addView(head, Ui.matchWrap().apply { topMargin = Ui.dp(c, 8) })
        grp.rows.drop(from).take(6).forEachIndexed { k, r ->
            val row = Ui.hbox(c, 4).apply {
                setPadding(Ui.dp(c, 8), Ui.dp(c, 5), Ui.dp(c, 8), Ui.dp(c, 5))
                if (r.id in ids) background = Ui.rounded(c, Ui.FILL_STRONG, Ui.R_TILE)
            }
            row.addView(Ui.text(c, (from + k + 1).toString(), 13f, Ui.DIM, false, 1), LinearLayout.LayoutParams(Ui.dp(c, 24), -2))
            row.addView(Ui.text(c, r.name, 14f, if (r.id in ids) Ui.TEXT else Ui.TEXT2, r.id in ids, 1), LinearLayout.LayoutParams(0, -2, 1f))
            cols.indices.forEach { j -> row.addView(Ui.text(c, r.cells.getOrNull(j).orEmpty(), 13f, Ui.TEXT2, false, 1).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(Ui.dp(c, 36), -2)) }
            p.addView(row, Ui.matchWrap().apply { topMargin = Ui.dp(c, 2) })
        }
        return p
    }
}
