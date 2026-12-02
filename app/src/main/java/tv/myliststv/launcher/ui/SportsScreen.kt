package tv.myliststv.launcher.ui

import android.app.Activity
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
import androidx.recyclerview.widget.RecyclerView
import tv.myliststv.launcher.data.*
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * "Sports" as a page (off until switched on): Home has "On now and next", a row for each followed team and each followed league (each opens on
 * its live or next game) under a big card for the game on now; All events has a tab for each day from a week back to a week ahead and a chip for each
 * sport; Live has every game on now; Tables has a league table for the football extras; Follow picks leagues, teams and names. The scores come from the
 * sports feed ([SportsData]); the page looks again when it opens and while it is open (every 15 seconds, and a league that is not due costs nothing),
 * and stops when it is left.
 */
class SportsScreen(private val act: Activity) {
    private val handler = Handler(Looper.getMainLooper())
    private val root = Ui.vbox(act)
    val view: View get() = root
    private val pills = Ui.hbox(act, 8)
    private val status = Ui.text(act, "", 12f, Ui.DIM, false, 1)
    private val content = FrameLayout(act)
    private val lite = Prefs.lite()

    private var mode = 0                 // 0 Home, 1 All events, 2 Live, 3 Tables
    private var sport: String? = null    // All events and Live: one sport only
    private var focusTag: String? = null // the chip to give focus back to after the page is rebuilt
    private val hero = SportsHero(act, { open(it) }, { menu(it) })
    private var homeCol: LinearLayout? = null
    private var liveBtn: TextView? = null
    private var day = 0                  // All events: days from today
    private var onlyTeams = false        // All events: only the followed teams' games
    private var tableLeague = ""
    private val snaps = LinkedHashMap<String, SportsSnapshot>()
    private val db = HashMap<String, DbResult>()
    private var dbIndex: List<DbLeague> = emptyList()
    private var wrestling: List<SportsGame> = emptyList()
    private var offline = false
    private var loaded = false
    private var running = false
    private var sig = ""

    private val rows = ArrayList<RowModel>()
    private var list: RowsList? = null

    init {
        val side = Ui.dp(act, Phone.edge(act, 48))
        pills.setPadding(side, 0, side, 0)
        root.addView(HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(pills) }, Ui.matchWrap().apply { topMargin = Ui.dp(act, 10) })
        status.setPadding(side, Ui.dp(act, 4), side, 0)
        root.addView(status, Ui.matchWrap())
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    // ---- Lifecycle

    fun start() { running = true; drawPills(); Http.background { pass(network = false); Http.post { loaded = true; render(true) }; pass(network = true) }; tick() }
    fun resume() { if (!running) { running = true; Http.background { pass(network = true) }; tick() } }
    fun pause() { running = false; handler.removeCallbacksAndMessages(null) }
    fun stop() = pause()

    /** Looks again every 15 seconds; a league that is not due costs nothing, a due one asks with its ETag. */
    private fun tick() { handler.removeCallbacks(again); handler.postDelayed(again, 15_000) }
    private val again = Runnable { if (running) { Http.background { pass(network = true) }; tick() } }

    /** Down from the tabs: onto the first row's card (Home only). */
    fun enter(): Boolean = mode == 0 && (if (hero.shown) hero.focus() else list?.enter() == true)

    // ---- Loading (off the main thread)

    /** Reads the leagues the profile follows, from the saved copies ([network] false) or fresh ones. Each league that arrives redraws the page. */
    private fun pass(network: Boolean) {
        val keys = SportsFollow.toLoad()
        for (k in keys) {
            try {
                when {
                    k == SportsLeagues.WRESTLING -> text("wrestling.json", network)?.let { wrestling = SportsParse.wrestling(it) }
                    k.startsWith(SportsLeagues.DB) -> {
                        if (dbIndex.isEmpty()) text("sportsdb/index.json", network, 6 * 3600_000L)?.let { dbIndex = SportsParse.index(it) }
                        val id = k.removePrefix(SportsLeagues.DB); val lg = dbIndex.firstOrNull { it.id == id }
                        text("sportsdb/$id.json", network)?.let { db[k] = SportsParse.db(id, lg?.name ?: id, lg?.teams.orEmpty().associate { it.id to it.badge }, it) }
                    }
                    else -> {
                        val (s, ok) = if (network) SportsData.refresh(k) else SportsData.cached(k) to true
                        if (network && !ok) offline = true else if (network) offline = false
                        s?.let { synchronized(snaps) { snaps[k] = it } }
                    }
                }
            } catch (e: Exception) { android.util.Log.w("Sports", "league $k: $e") }
            if (network) Http.post { render(false) }
        }
        if (!network) Http.post { render(false) }
    }

    private fun text(path: String, network: Boolean, maxAge: Long = SportsData.IDLE_REFRESH_MS): String? {
        if (!network) return SportsData.cachedText(path)
        val (t, ok) = SportsData.text(path, maxAge); if (!ok) offline = true; return t
    }

    // ---- What is known

    private fun allGames(): List<SportsGame> { val now = System.currentTimeMillis(); return (synchronized(snaps) { snaps.values.flatMap { it.games } } + db.values.flatMap { it.games } + (if (SportsLeagues.WRESTLING in SportsFollow.leagues()) wrestling else emptyList())).map { SportsFormat.fresh(it, now) } }

    private fun leagueName(key: String) = SportsLeagues.find(key)?.name ?: if (key == SportsLeagues.WRESTLING) "Wrestling and boxing" else dbIndex.firstOrNull { SportsLeagues.DB + it.id == key }?.name ?: snaps[key]?.name ?: key

    private fun updatedAt(): Long = synchronized(snaps) { snaps.values.map { it.updatedAt } }.filter { it > 0 }.minOrNull() ?: 0L

    // ---- Drawing

    private fun drawPills() {
        pills.removeAllViews()
        listOf("Home", "All events", "Live", "Tables").forEachIndexed { i, label ->
            val b = Ui.button(act, label) { mode = i; sport = null; drawPills(); render(true) }.also { it.isSelected = i == mode }
            if (i == 2) liveBtn = b
            pills.addView(b)
        }
        pills.addView(Ui.button(act, "Follow") { followNow() })
    }

    private fun teamsOf(league: String): List<SportsTeam> =
        if (league.startsWith(SportsLeagues.DB)) dbIndex.firstOrNull { SportsLeagues.DB + it.id == league }?.teams.orEmpty().map { SportsTeam(it.id, it.name, it.name.take(3).uppercase(), it.badge, 0, null) }
        else synchronized(snaps) { snaps[league]?.teams.orEmpty() }

    /** Redraws what is on show. [force] rebuilds it even when nothing changed (a tab was pressed); otherwise only a change in the games does. */
    private fun render(force: Boolean) {
        val games = allGames(); val s = "$mode|$day|$sport|$onlyTeams|$tableLeague|$offline|${games.size}|${games.sumOf { it.id.hashCode() * 31 + it.state.ordinal + (it.home?.score?.hashCode() ?: 0) + (it.away?.score?.hashCode() ?: 0) }}|${Prefs.hideScores}|${SportsFollow.leagues().size}|${SportsFollow.teams().size}|${SportsFollow.words().size}"
        status.text = listOfNotNull(SportsFormat.updated(updatedAt(), System.currentTimeMillis()).ifEmpty { null }, if (offline) "offline: showing the last copy" else null).joinToString(" · ")
        if (!force && s == sig) return
        sig = s
        val live = SportsFollow.mine(games).count { it.state == GameState.LIVE }
        liveBtn?.text = if (live > 0) "Live · $live" else "Live"
        when (mode) { 0 -> home(games); 1 -> events(games, false); 2 -> events(games, true); else -> tables() }
    }

    private fun message(text: String, action: String? = null, run: () -> Unit = {}) {
        list = null; content.removeAllViews()
        val col = Ui.vbox(act).apply { gravity = Gravity.CENTER; setPadding(Ui.dp(act, 40), 0, Ui.dp(act, 40), 0) }
        col.addView(Ui.text(act, text, 16f, Ui.DIM).apply { gravity = Gravity.CENTER })
        if (action != null) col.addView(Ui.button(act, action, true) { run() }, Ui.wrap().apply { topMargin = Ui.dp(act, 14) })
        content.addView(col, FrameLayout.LayoutParams(-1, -1))
    }

    private fun empty(games: List<SportsGame>): Boolean {
        if (!SportsFollow.any()) { message("Nothing is followed yet. Pick leagues and teams to see their games here.", "Follow") { followNow() }; return true }
        if (games.isEmpty()) {
            if (!loaded) message("Loading scores…")
            else message(if (offline) "The sports feed cannot be reached and nothing is saved yet. Check your network." else "No games in your leagues right now.", "Try again") { offline = false; Http.background { pass(network = true) } }
            return true
        }
        return false
    }

    private fun followNow() = SportsFollowSheet.fromPage(act, dbIndex, { k -> teamsOf(k) }, { k -> leagueName(k) }) { drawPills(); Http.background { pass(network = true) }; render(true) }

    private fun card(g: SportsGame) = CardModel(g.title, null, payload = g)

    // ---- Home: a big card for the game on now, then "On now and next", then a row for each followed team, name and league

    private fun home(games: List<SportsGame>) {
        if (empty(games)) return
        val now = System.currentTimeMillis()
        val soon = SportsRows.soon(SportsFollow.mine(games), now)
        hero.set(SportsRows.heroes(soon, now))
        val out = ArrayList<RowModel>()
        fun add(title: String, sub: String?, tl: SportsRows.Timeline) { if (tl.games.isNotEmpty()) out += RowModel(title, sub, CardKind.GAME, tl.games.map(::card), startAt = tl.startAt).also { it.lastPos = tl.startAt } }
        if (soon.isNotEmpty()) out += RowModel("On now and next", "the next 7 days", CardKind.GAME, soon.map(::card))
        for (t in SportsFollow.teams()) add(t.name, leagueName(t.league), SportsRows.timeline(games.filter { it.league == t.league && (it.home?.id == t.id || it.away?.id == t.id) }, now))
        for (w in SportsFollow.words()) add("\u201C$w\u201D", "a name you follow", SportsRows.timeline(games.filter { SportsFollow.matchesWord(it, w) }, now))
        for (k in SportsFollow.leagues()) add(leagueName(k), null, SportsRows.timeline(SportsRows.leagueGames(games.filter { SportsFollow.inLeague(it, k) }, now), now, SportsRows.LEAGUE_RESULTS))
        if (out.isEmpty()) { homeCol = null; message("No games in your leagues right now."); return }
        val keep = list; val col = homeCol
        if (keep != null && col != null && content.childCount == 1 && content.getChildAt(0) === col) { rows.clear(); rows += out; keep.changedAll(); return }
        rows.clear(); rows += out
        val l = RowsList(act, rows, lite, { }, { m -> (m.payload as? SportsGame)?.let(::open) }, { m -> (m.payload as? SportsGame)?.let(::menu) })
        list = l
        val c = col ?: LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }.also { homeCol = it }
        c.removeAllViews()
        val side = Ui.dp(act, Phone.edge(act, 48))
        c.addView(hero.view, Ui.matchWrap().apply { setMargins(side, Ui.dp(act, 8), side, Ui.dp(act, 4)) })
        c.addView(l, LinearLayout.LayoutParams(-1, 0, 1f))
        content.removeAllViews(); content.addView(c, FrameLayout.LayoutParams(-1, -1))
    }

    // ---- All events (a tab for each day) and Live (everything on now), each with a chip for every sport that has games

    private fun chip(row: LinearLayout, tag: String, label: String, selected: Boolean, run: () -> Unit) {
        row.addView(Ui.button(act, label) { focusTag = tag; run() }.also { it.isSelected = selected; it.tag = tag })
    }

    private fun events(games: List<SportsGame>, liveOnly: Boolean) {
        list = null; homeCol = null; content.removeAllViews()
        val col = Ui.vbox(act); val side = Ui.dp(act, Phone.edge(act, 48))
        val now = System.currentTimeMillis(); val tz = TimeZone.getDefault()
        val mineGames = if (onlyTeams) games.filter { SportsFollow.involves(it) || SportsFollow.involvesWord(it) } else SportsFollow.mine(games)
        val pool = if (liveOnly) mineGames.filter { it.state == GameState.LIVE } else mineGames.filter { SportsRows.onDay(it, day, now, tz) }
        val sports = pool.map { SportsLeagues.sportOf(it.league) }.distinct().sorted()
        if (sport != null && sport !in sports) sport = null
        val bars = ArrayList<LinearLayout>()
        val days = Ui.hbox(act, 8).apply { setPadding(side, Ui.dp(act, 8), side, Ui.dp(act, 4)) }
        if (!liveOnly) {
            for (d in -7..7) {
                val label = if (d == 0) "Today" else SimpleDateFormat("EEE d", Locale.getDefault()).also { it.timeZone = tz }.format(now + d * 86_400_000L)
                chip(days, "d$d", label, d == day) { day = d; render(true) }
            }
        }
        chip(days, "mine", if (onlyTeams) "My teams" else "My leagues", onlyTeams) { onlyTeams = !onlyTeams; render(true) }
        bars += days
        if (sports.size > 1) {
            val sp = Ui.hbox(act, 8).apply { setPadding(side, Ui.dp(act, 2), side, Ui.dp(act, 4)) }
            chip(sp, "s*", "All sports", sport == null) { sport = null; render(true) }
            sports.forEach { s -> chip(sp, "s$s", s, sport == s) { sport = s; render(true) } }
            bars += sp
        }
        var dayScroll: HorizontalScrollView? = null
        for (bar in bars) { val sc = HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(bar) }; col.addView(sc, Ui.matchWrap()); if (bar === days) dayScroll = sc }
        val shown = SportsRows.dayOrder(pool.filter { sport == null || SportsLeagues.sportOf(it.league) == sport })
        if (shown.isEmpty()) col.addView(Ui.text(act, if (empty(games)) "" else if (liveOnly) "Nothing is on right now." else "No games on this day.", 14f, Ui.DIM).apply { setPadding(side, Ui.dp(act, 24), side, 0) })
        else {
            val grid = RecyclerView(act); CardGrid.apply(grid, act, 230, 12, 56)
            grid.adapter = CardGrid.fit(CardAdapter(CardKind.GAME, shown.map(::card), lite, { }, { m -> (m.payload as? SportsGame)?.let(::open) }, { m -> (m.payload as? SportsGame)?.let(::menu) }), act, 230)
            col.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        content.addView(col, FrameLayout.LayoutParams(-1, -1))
        dayScroll?.post { if (!liveOnly) days.getChildAt(day + 7)?.let { dayScroll.scrollTo((it.left - side).coerceAtLeast(0), 0) } }
        focusTag?.let { tag -> focusTag = null; col.post { bars.firstNotNullOfOrNull { b -> (0 until b.childCount).map { b.getChildAt(it) }.firstOrNull { it.tag == tag } }?.requestFocus() } }
    }

    // ---- Tables (the football extras have them)

    private fun tables() {
        list = null; homeCol = null; content.removeAllViews()
        val leagues = SportsFollow.leagues().filter { it.startsWith(SportsLeagues.DB) && db[it]?.table?.isNotEmpty() == true }
        if (leagues.isEmpty()) { message("Tables come with the more football leagues. Add some in Follow, under More football leagues.", "Follow") { followNow() }; return }
        if (tableLeague !in leagues) tableLeague = leagues.first()
        val col = Ui.vbox(act); val side = Ui.dp(act, Phone.edge(act, 48))
        val sw = Ui.hbox(act, 8).apply { setPadding(side, Ui.dp(act, 8), side, Ui.dp(act, 4)) }
        leagues.forEach { k -> sw.addView(Ui.button(act, leagueName(k)) { tableLeague = k; render(true) }.also { it.isSelected = k == tableLeague }) }
        col.addView(HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(sw) }, Ui.matchWrap())
        val scroll = ScrollView(act).apply { isVerticalScrollBarEnabled = false; clipToPadding = false }
        val body = Ui.vbox(act).apply { setPadding(side, Ui.dp(act, 4), side, Ui.dp(act, 56)) }
        SportsGameSheet.tableRows(act, db[tableLeague]?.table.orEmpty(), emptySet()).forEach { body.addView(it, Ui.matchWrap().apply { topMargin = Ui.dp(act, 3) }) }
        scroll.addView(body); col.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        content.addView(col, FrameLayout.LayoutParams(-1, -1))
    }

    // ---- A game: its details, and the menu on hold

    private fun open(g: SportsGame) = SportsGameSheet.show(act, g, db[g.league]?.table.orEmpty())

    private fun menu(g: SportsGame) {
        val items = ArrayList<Pair<String, () -> Unit>>()
        items += "Details" to { open(g) }
        for (t in listOfNotNull(g.home, g.away)) if (t.id.isNotEmpty()) items += (if (SportsFollow.isTeam(g.league, t.id)) "Stop following ${t.name}" else "Follow ${t.name}") to {
            val on = SportsFollow.toggleTeam(g.league, t.id, t.name); Pop.toast(act, if (on) "Following ${t.name}" else "Stopped following ${t.name}"); render(true)
        }
        if (g.state == GameState.UPCOMING) items += (if (SportsFollow.hasReminder(g.id)) "Cancel the reminder" else "Remind me") to {
            val on = SportsFollow.toggleReminder(g, SportsGameSheet.titleOf(g)); Pop.toast(act, if (on) "You will see this in the bell when it is about to start" else "Reminder cancelled")
        }
        Sheet.menu(act, SportsGameSheet.titleOf(g), g.leagueName, items)
    }
}
