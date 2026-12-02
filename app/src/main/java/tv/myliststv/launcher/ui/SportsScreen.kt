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
 * its live or next game); All events has a tab for each day from a week back to a week ahead; Tables has a league table for the football extras;
 * Follow picks leagues and teams. The scores come from the sports feed ([SportsData]); the page looks again when it opens and while it is open
 * (every minute when a game is live, else every ten), and stops when it is left.
 */
class SportsScreen(private val act: Activity) {
    private val handler = Handler(Looper.getMainLooper())
    private val root = Ui.vbox(act)
    val view: View get() = root
    private val pills = Ui.hbox(act, 8)
    private val status = Ui.text(act, "", 12f, Ui.DIM, false, 1)
    private val content = FrameLayout(act)
    private val lite = Prefs.lite()

    private var mode = 0                 // 0 Home, 1 All events, 2 Tables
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

    /** Looks again every 30 seconds; a league that is not due costs nothing, a due one asks with its ETag. */
    private fun tick() { handler.removeCallbacks(again); handler.postDelayed(again, 30_000) }
    private val again = Runnable { if (running) { Http.background { pass(network = true) }; tick() } }

    /** Down from the tabs: onto the first row's card (Home only). */
    fun enter(): Boolean = mode == 0 && (list?.enter() == true)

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
        listOf("Home", "All events", "Tables").forEachIndexed { i, label -> pills.addView(Ui.button(act, label) { mode = i; drawPills(); render(true) }.also { it.isSelected = i == mode }) }
        pills.addView(Ui.button(act, "Follow") { followNow() })
    }

    private fun teamsOf(league: String): List<SportsTeam> =
        if (league.startsWith(SportsLeagues.DB)) dbIndex.firstOrNull { SportsLeagues.DB + it.id == league }?.teams.orEmpty().map { SportsTeam(it.id, it.name, it.name.take(3).uppercase(), it.badge, 0, null) }
        else synchronized(snaps) { snaps[league]?.teams.orEmpty() }

    /** Redraws what is on show. [force] rebuilds it even when nothing changed (a tab was pressed); otherwise only a change in the games does. */
    private fun render(force: Boolean) {
        val games = allGames(); val s = "$mode|$day|$onlyTeams|$tableLeague|$offline|${games.size}|${games.sumOf { it.id.hashCode() * 31 + it.state.ordinal + (it.home?.score?.hashCode() ?: 0) + (it.away?.score?.hashCode() ?: 0) }}|${Prefs.hideScores}|${SportsFollow.leagues().size}|${SportsFollow.teams().size}"
        status.text = listOfNotNull(SportsFormat.updated(updatedAt(), System.currentTimeMillis()).ifEmpty { null }, if (offline) "offline: showing the last copy" else null).joinToString(" · ")
        if (!force && s == sig) return
        sig = s
        when (mode) { 0 -> home(games); 1 -> events(games); else -> tables() }
    }

    private fun message(text: String, action: String? = null, run: () -> Unit = {}) {
        list = null; content.removeAllViews()
        val col = Ui.vbox(act).apply { gravity = Gravity.CENTER; setPadding(Ui.dp(act, 40), 0, Ui.dp(act, 40), 0) }
        col.addView(Ui.text(act, text, 16f, Ui.DIM).apply { gravity = Gravity.CENTER })
        if (action != null) col.addView(Ui.button(act, action, true) { run() }, Ui.wrap().apply { topMargin = Ui.dp(act, 14) })
        content.addView(col, FrameLayout.LayoutParams(-1, -1))
    }

    private fun empty(games: List<SportsGame>): Boolean {
        if (SportsFollow.leagues().isEmpty() && SportsFollow.teams().isEmpty()) { message("Nothing is followed yet. Pick leagues and teams to see their games here.", "Follow") { followNow() }; return true }
        if (games.isEmpty()) {
            if (!loaded) message("Loading scores…")
            else message(if (offline) "The sports feed cannot be reached and nothing is saved yet. Check your network." else "No games in your leagues right now.", "Try again") { offline = false; Http.background { pass(network = true) } }
            return true
        }
        return false
    }

    private fun followNow() = SportsFollowSheet.show(act, dbIndex, { k -> teamsOf(k) }, { k -> leagueName(k) }) { drawPills(); Http.background { pass(network = true) }; render(true) }

    private fun card(g: SportsGame) = CardModel(g.title, null, payload = g)

    // ---- Home: On now and next, then a row for each followed team and league

    private fun firstOpen(l: List<SportsGame>): Int = l.indexOfFirst { it.state == GameState.LIVE }.takeIf { it >= 0 } ?: l.indexOfFirst { it.state == GameState.UPCOMING }.takeIf { it >= 0 } ?: (l.size - 1).coerceAtLeast(0)

    private fun home(games: List<SportsGame>) {
        if (empty(games)) return
        val now = System.currentTimeMillis()
        val mine = SportsFollow.mine(games)
        val soon = mine.filter { SportsFormat.onNowOrNext(it, now) }.sortedWith(compareBy({ it.state != GameState.LIVE }, { it.start })).take(24)
        val out = ArrayList<RowModel>()
        if (soon.isNotEmpty()) out += RowModel("On now and next", null, CardKind.GAME, soon.map(::card))
        for (t in SportsFollow.teams()) {
            val l = games.filter { it.league == t.league && (it.home?.id == t.id || it.away?.id == t.id) }.sortedBy { it.start }
            if (l.isNotEmpty()) out += RowModel(t.name, leagueName(t.league), CardKind.GAME, l.map(::card), startAt = firstOpen(l)).also { it.lastPos = it.startAt }
        }
        for (k in SportsFollow.leagues()) {
            val l = games.filter { SportsFollow.inLeague(it, k) }.sortedBy { it.start }
            if (l.isNotEmpty()) out += RowModel(leagueName(k), null, CardKind.GAME, l.map(::card), startAt = firstOpen(l)).also { it.lastPos = it.startAt }
        }
        if (out.isEmpty()) { message("No games in your leagues right now."); return }
        val keep = list
        if (keep != null && content.childCount == 1 && content.getChildAt(0) === keep) { rows.clear(); rows += out; keep.changedAll(); return }
        rows.clear(); rows += out
        val l = RowsList(act, rows, lite, { }, { m -> (m.payload as? SportsGame)?.let(::open) }, { m -> (m.payload as? SportsGame)?.let(::menu) })
        list = l; content.removeAllViews(); content.addView(l, FrameLayout.LayoutParams(-1, -1))
    }

    // ---- All events: a tab for each day

    private fun events(games: List<SportsGame>) {
        list = null; content.removeAllViews()
        val col = Ui.vbox(act); val side = Ui.dp(act, Phone.edge(act, 48))
        val days = Ui.hbox(act, 8).apply { setPadding(side, Ui.dp(act, 8), side, Ui.dp(act, 4)) }
        val now = System.currentTimeMillis(); val tz = TimeZone.getDefault()
        for (d in -7..7) {
            val t = now + d * 86_400_000L
            val label = if (d == 0) "Today" else SimpleDateFormat("EEE d", Locale.getDefault()).also { it.timeZone = tz }.format(t)
            days.addView(Ui.button(act, label) { day = d; render(true) }.also { it.isSelected = d == day })
        }
        days.addView(Ui.button(act, if (onlyTeams) "My teams" else "My leagues") { onlyTeams = !onlyTeams; render(true) }.also { it.isSelected = onlyTeams })
        val sc = HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(days) }
        col.addView(sc, Ui.matchWrap())
        sc.post { days.getChildAt(day + 7)?.let { sc.scrollTo((it.left - side).coerceAtLeast(0), 0) } }
        val pool = if (onlyTeams) games.filter { SportsFollow.involves(it) } else SportsFollow.mine(games)
        val shown = pool.filter { SportsFormat.dayOffset(it.start, now, tz) == day }.sortedBy { it.start }
        if (shown.isEmpty()) col.addView(Ui.text(act, if (empty(games)) "" else "No games on this day.", 14f, Ui.DIM).apply { setPadding(side, Ui.dp(act, 24), side, 0) })
        else {
            val grid = RecyclerView(act); CardGrid.apply(grid, act, 230, 12, 56)
            grid.adapter = CardGrid.fit(CardAdapter(CardKind.GAME, shown.map(::card), lite, { }, { m -> (m.payload as? SportsGame)?.let(::open) }, { m -> (m.payload as? SportsGame)?.let(::menu) }), act, 230)
            col.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        content.addView(col, FrameLayout.LayoutParams(-1, -1))
    }

    // ---- Tables (the football extras have them)

    private fun tables() {
        list = null; content.removeAllViews()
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
