package tv.myliststv.launcher.ui

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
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

    private var mode = -1                // 0 My Sports, 1 All events, 2 Tables (-1: chosen when the page first opens)
    private var sport: String? = null    // All events: one sport only
    private var mySport: String? = null  // My Sports: one sport only
    private var focusTag: String? = null // the chip to give focus back to after the page is rebuilt
    /** A TV: the games sit beside a window that plays the one held OK on; a phone has its own player page and keeps the menu on hold. */
    private val onTv = !Phone.isPhone(act)
    private val preview by lazy { SportsPreview(act) }
    private val hero = SportsHero(act, { open(it) }, { if (onTv) preview.watch(it) else menu(it) })
    private var homeCol: LinearLayout? = null
    private var allBtn: TextView? = null
    private var day = 0                  // All events: days from today
    private var onlyTeams = false        // All events: only the followed teams' games
    private var tableLeague = ""
    private val snaps = LinkedHashMap<String, SportsSnapshot>()
    private val db = HashMap<String, DbResult>()
    private var dbIndex: List<DbLeague> = emptyList()
    private var wrestling: List<SportsGame> = emptyList()
    private val espnTables = HashMap<String, SportsEspn.Standings>()
    private val teamGames = java.util.concurrent.ConcurrentHashMap<String, List<SportsGame>>()   // "league|teamId" -> that team's season
    private var schedulesAt = 0L
    private val places = HashMap<String, String>()   // "t:league:id" to "2nd in AFC East", for the team rows' headers
    private var placesAt = 0L
    private val tableFailed = HashSet<String>()
    private var offline = false
    private var loaded = false
    private var running = false
    private var sig = ""

    private val rows = ArrayList<RowModel>()
    private var list: RowsList? = null

    init {
        val side = Ui.dp(act, Phone.edge(act, 48))
        pills.setPadding(side, 0, side, 0)
        root.addView(strip(pills), Ui.matchWrap().apply { topMargin = Ui.dp(act, 10) })
        status.setPadding(side, Ui.dp(act, 4), side, 0)
        root.addView(status, Ui.matchWrap())
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    /** A row of buttons that scrolls sideways; what scrolls past the left edge of the page's content (where the big card starts) is not drawn. */
    private fun strip(bar: LinearLayout) = object : HorizontalScrollView(act) {
        /** Coming up from the page onto the tabs lands on the tab that is open, not whichever one sits above the card you were on. */
        override fun addFocusables(views: ArrayList<View>, direction: Int, focusableMode: Int) {
            val open = if (direction == FOCUS_UP && !hasFocus()) (0 until bar.childCount).map { bar.getChildAt(it) }.firstOrNull { it.isSelected } else null
            if (open != null) open.addFocusables(views, direction, focusableMode) else super.addFocusables(views, direction, focusableMode)
        }
    }.apply {
        isHorizontalScrollBarEnabled = false; addView(bar)
        clipBounds = android.graphics.Rect(Ui.dp(act, Phone.edge(act, 48)) - Ui.dp(act, 4), -Ui.dp(act, 40), 100_000, 100_000)
    }

    // ---- Lifecycle

    fun start() { Http.background { SportsTeamBook.load(act) }; running = true; if (mode < 0) mode = if (SportsFollow.teams().isNotEmpty() || SportsFollow.words().isNotEmpty() || SportsFollow.leagues().isNotEmpty()) 0 else 1; drawPills(); loadPlaces(); loadSchedules(); Http.background { pass(network = false); Http.post { loaded = true; render(true) }; pass(network = true) }; tick() }
    fun resume() { if (!running) { running = true; placesAt = 0L; schedulesAt = 0L; drawPills(); Http.background { pass(network = true) }; tick(); render(true); loadPlaces(); loadSchedules() } }
    fun pause() { running = false; handler.removeCallbacksAndMessages(null); if (onTv) preview.release() }
    fun stop() = pause()

    /** Looks again every 15 seconds; a league that is not due costs nothing, a due one asks with its ETag. */
    private fun tick() { handler.removeCallbacks(again); handler.postDelayed(again, 15_000) }
    private val again = Runnable { if (running) { Http.background { pass(network = true) }; tick() } }

    /** Down from the tabs: onto the first row's card (Home only). */
    fun enter(): Boolean = mode == 0 && (if (hero.shown) hero.focus() else list?.enter() == true)

    // ---- Loading (off the main thread)

    /** Reads the leagues the profile follows, from the saved copies ([network] false) or fresh ones. Each league that arrives redraws the page. */
    /** Where each followed team stands ("44th in SEC"), read from ESPN's standings once in a while, off the main thread. */
    private fun loadPlaces() {
        val now = System.currentTimeMillis(); if (now - placesAt < 10 * 60_000L) return
        val teams = SportsFollow.teams().filter { SportsEspn.hasStandings(it.league) }
        val leagues = teams.map { it.league }.distinct().take(8)
        if (leagues.isEmpty()) return
        placesAt = now
        Http.background {
            val found = HashMap<String, String>()
            for (l in leagues) {
                val st = try { SportsEspn.standings(l) } catch (_: Exception) { null } ?: continue
                teams.filter { it.league == l }.forEach { t -> SportsEspn.placeOf(st, t.id)?.let { found["t:${t.league}:${t.id}"] = it } }
            }
            Http.post { if (found.isNotEmpty()) { places.putAll(found); if (running && mode == 0) render(false) } }
        }
    }

    private val passing = java.util.concurrent.atomic.AtomicBoolean(false)

    /** One pass at a time: the page looks again every 15 seconds, and a slow first pass over many leagues must not be started twice. */
    private fun pass(network: Boolean) {
        if (!network) { passOnce(false); return }
        if (!passing.compareAndSet(false, true)) return
        try { passOnce(true) } finally { passing.set(false) }
    }

    private fun passOnce(network: Boolean) {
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
                        val (s0, ok) = if (network) SportsData.refresh(k) else SportsData.cached(k) to true
                        if (network && !ok) offline = true else if (network) offline = false
                        val s = if (network && s0 != null) livePatch(k, s0) else s0
                        s?.let { synchronized(snaps) { snaps[k] = it } }
                    }
                }
            } catch (e: Exception) { Logs.d("sports: league $k: $e") }
            if (network) Http.post { render(false) }
        }
        if (!network) Http.post { render(false) }
    }

    private fun text(path: String, network: Boolean, maxAge: Long = SportsData.IDLE_REFRESH_MS): String? {
        if (!network) return SportsData.cachedText(path)
        val (t, ok) = SportsData.text(path, maxAge); if (!ok) offline = true; return t
    }

    // ---- What is known

    /** Every followed team's season (its results and the games ahead), from ESPN, every 20 minutes, a few at a time. Off the main thread. */
    private fun loadSchedules() {
        val now = System.currentTimeMillis(); if (now - schedulesAt < 20 * 60_000L) return
        val teams = SportsFollow.teams().filter { SportsLeagues.isEspn(it.league) }.take(30)
        if (teams.isEmpty()) return
        schedulesAt = now
        Http.background {
            var any = false
            for (t in teams) {
                val g = try { SportsEspn.teamSchedule(t.league, t.id) } catch (_: Exception) { null } ?: continue
                teamGames["${t.league}|${t.id}"] = g; any = true
                if (any) Http.post { if (running && mode == 0) render(false) }
            }
        }
    }

    private fun allGames(): List<SportsGame> { val now = System.currentTimeMillis(); val live = synchronized(snaps) { snaps.values.flatMap { it.games } }; val liveIds = live.mapTo(HashSet()) { it.id }
        return SportsDelay.apply((teamGames.values.flatten().filter { it.id !in liveIds }.distinctBy { it.id } + live + db.values.flatMap { it.games } + (if (SportsLeagues.WRESTLING in SportsFollow.leagues()) wrestling else emptyList())).map { SportsFormat.fresh(it, now) }, SportsDelay.delayMs(), now) }

    private fun leagueName(key: String) = SportsLeagues.find(key)?.name ?: if (key == SportsLeagues.WRESTLING) "Wrestling and boxing" else dbIndex.firstOrNull { SportsLeagues.DB + it.id == key }?.name ?: snaps[key]?.name ?: key

    private fun updatedAt(): Long = synchronized(snaps) { snaps.values.map { if (it.dataAt > 0) it.dataAt else it.updatedAt } }.filter { it > 0 }.minOrNull() ?: 0L

    private val espnAt = HashMap<String, Long>()

    /**
     * The feed's files are written by a third party now and then, so a league that could have a game on (one live, or one that starts within 45 minutes
     * or began within 6 hours) is asked of ESPN every 15 seconds for the real score and state, and a league whose feed copy is over 30 minutes old every
     * 5 minutes. About 15 KB on the wire each time. The answer is put into the league's summary ([SportsData.merge]). Off the main thread.
     */
    private fun livePatch(k: String, s: SportsSnapshot): SportsSnapshot {
        if (!SportsLeagues.isEspn(k)) return s
        val now = System.currentTimeMillis(); val hour = 3_600_000L
        val could = s.games.any { it.state == GameState.LIVE || (it.state == GameState.UPCOMING && it.start in (now - 6 * hour)..(now + 45 * 60_000L)) }
        val every = if (could) 15_000L else if (now - s.dataAt > 30 * 60_000L) 5 * 60_000L else return s
        if (now - (espnAt[k] ?: 0L) < every) return s
        espnAt[k] = now
        val live = try { SportsEspn.scoreboard(k) } catch (_: Exception) { null } ?: return s
        return SportsData.merge(k, live) ?: s
    }

    // ---- Drawing

    private fun drawPills() {
        val had = pills.findFocus()?.let { pills.indexOfChild(it) } ?: -1   // the tab just pressed is rebuilt: its replacement gets the focus, so Left and Right go on from there
        pills.removeAllViews()
        fun pill(label: String, selected: Boolean, run: () -> Unit) = Ui.button(act, label) { run() }.also { it.isSelected = selected; pills.addView(it) }
        pill("My Sports", mode == 0 && mySport == null) { mode = 0; mySport = null; drawPills(); render(true) }
        allBtn = pill("All events", mode == 1) { mode = 1; sport = null; drawPills(); render(true) }
        pill("Tables", mode == 2) { mode = 2; drawPills(); render(true) }
        // A chip for each sport that has something followed: My Sports for that sport only
        val sports = (SportsFollow.teams().map { SportsLeagues.sportOf(it.league) } + SportsFollow.leagues().map { SportsLeagues.sportOf(it) }).distinct()
            .sortedBy { SportsLeagues.groups.indexOf(it).let { i -> if (i < 0) 99 else i } }
        if (sports.size > 1) sports.forEach { s -> pill(s, mode == 0 && mySport == s) { mode = 0; mySport = s; drawPills(); render(true) } }
        pill("Multiview", false) { act.startActivity(android.content.Intent(act, tv.myliststv.launcher.screens.MultiviewActivity::class.java)) }
        pill("League Networks", mode == 3) { mode = 3; drawPills(); render(true) }
        pill("Follow", false) { followNow() }
        if (mode == 0 && SportsArrange.keys().size > 1) pill("Arrange", false) { SportsArrange.show(act, { leagueName(it) }, { drawPills(); render(true) }) }
        if (had >= 0) pills.getChildAt(had.coerceAtMost(pills.childCount - 1))?.requestFocus()
    }

    /** Redraws what is on show. [force] rebuilds it even when nothing changed (a tab was pressed); otherwise only a change in the games does. */
    private fun render(force: Boolean) {
        val games = allGames(); val s = "$mode|$day|$sport|$mySport|$onlyTeams|${Recs.all().filter { it.isRec && it.waiting || it.state == Rec.RECORDING }.joinToString(",") { it.id + it.state }}|${places.size}|$tableLeague|$offline|${games.size}|${games.sumOf { it.id.hashCode() * 31 + it.state.ordinal + (it.home?.score?.hashCode() ?: 0) + (it.away?.score?.hashCode() ?: 0) }}|${Prefs.hideScores}|${SportsFollow.leagues().size}|${SportsFollow.teams().size}|${SportsFollow.words().size}"
        status.text = if (offline) "offline: showing the last copy" else ""
        status.visibility = if (offline) View.VISIBLE else View.GONE
        if (!force && s == sig) return
        sig = s
        keepScroll = !force   // a refresh of the games redraws the page where it was; a pressed tab starts at the top
        val live = SportsFollow.everything(games).count { it.state == GameState.LIVE && it.hasTime }
        allBtn?.text = if (live > 0) "All events · $live live" else "All events"
        when (mode) { 0 -> home(games); 1 -> events(games); 3 -> networks(); else -> tables() }
    }

    /** League Networks, in place of a page of its own. */
    private fun networks() { list = null; homeCol = null; content.removeAllViews(); content.addView(SportsNetworksPanel(act).view(), FrameLayout.LayoutParams(-1, -1)) }

    private fun message(text: String, action: String? = null, run: () -> Unit = {}) {
        list = null; content.removeAllViews()
        val col = Ui.vbox(act).apply { gravity = Gravity.CENTER; setPadding(Ui.dp(act, 40), 0, Ui.dp(act, 40), 0) }
        col.addView(Ui.text(act, text, 16f, Ui.DIM).apply { gravity = Gravity.CENTER })
        if (action != null) col.addView(Ui.button(act, action, true) { run() }, Ui.wrap().apply { topMargin = Ui.dp(act, 14) })
        content.addView(col, FrameLayout.LayoutParams(-1, -1))
    }

    private fun empty(games: List<SportsGame>): Boolean {
        if (mode == 0 && !SportsFollow.any()) { message("Nothing is followed yet. Pick leagues and teams to see their games here.", "Follow") { followNow() }; return true }
        if (games.isEmpty()) {
            if (!loaded) message("Loading scores…")
            else message(if (offline) "The sports feed cannot be reached and nothing is saved yet. Check your network." else "No games in your leagues right now.", "Try again") { offline = false; Http.background { pass(network = true) } }
            return true
        }
        return false
    }

    private fun followNow() = act.startActivity(android.content.Intent(act, tv.myliststv.launcher.screens.SportsPickActivity::class.java))

    private fun card(g: SportsGame) = CardModel(g.title, null, payload = g)

    // ---- Home: a big card for the game on now, then "On now and next", then a row for each followed team, name and league

    private fun home(games: List<SportsGame>) {
        if (empty(games)) return
        val now = System.currentTimeMillis()
        val sp = mySport
        fun inSport(league: String) = sp == null || SportsLeagues.sportOf(league) == sp
        val soon = SportsRows.soon(SportsFollow.mine(games).filter { inSport(it.league) }, now)
        hero.set(SportsRows.heroes(soon, now))
        val out = ArrayList<RowModel>()
        val keyed = LinkedHashMap<String, RowModel>()
        fun add(key: String, title: String, sub0: String?, tl: SportsRows.Timeline) {
            val ahead = tl.games.count { it.state == GameState.UPCOMING || it.state == GameState.LIVE }
            val sub = listOfNotNull(places[key], sub0).joinToString(" \u00B7 ")
            val icon = if (key.startsWith("t:")) key.split(':', limit = 3).let { p -> tl.games.firstNotNullOfOrNull { g -> listOfNotNull(g.home, g.away).firstOrNull { it.id == p[2] }?.logo } }
                else if (key.startsWith("l:")) SportsTeamBook.leagueLogo(key.removePrefix("l:")) else null
            if (tl.games.isNotEmpty()) keyed[key] = RowModel(title, sub, CardKind.GAME, icon = icon, end = "$ahead ${if (ahead == 1) "game" else "games"} ahead", items = tl.games.map(::card), startAt = tl.startAt, atEnd = tl.atEnd).also { it.lastPos = tl.startAt }
        }
        if (soon.isNotEmpty()) out += RowModel("Live & Upcoming", "everything you follow, soonest first", CardKind.GAME, soon.map(::card))
        for (t in SportsFollow.teams().filter { inSport(it.league) }) add("t:${t.league}:${t.id}", t.name, leagueName(t.league), SportsRows.timeline(games.filter { it.league == t.league && (it.home?.id == t.id || it.away?.id == t.id) }, now))
        for (w in (if (sp == null) SportsFollow.words() else emptyList())) add("w:$w", "\u201C$w\u201D", "a name you follow", SportsRows.timeline(games.filter { SportsFollow.matchesWord(it, w) }, now))
        for (k in SportsFollow.leagues().filter { inSport(it) }) add("l:$k", leagueName(k), null, SportsRows.timeline(SportsRows.leagueGames(games.filter { SportsFollow.inLeague(it, k) }, now), now, SportsRows.LEAGUE_RESULTS))
        SportsArrange.ordered().forEach { k -> keyed[k]?.let { out += it } }
        if (out.isEmpty()) { homeCol = null; message("No games in your leagues right now."); return }
        val keep = list; val col = homeCol
        if (keep != null && col != null && content.childCount == 1 && content.getChildAt(0) === col) { rows.clear(); rows += out; keep.changedAll(); return }
        rows.clear(); rows += out
        val l = RowsList(act, rows, lite, { }, { m -> (m.payload as? SportsGame)?.let(::open) }, { m -> (m.payload as? SportsGame)?.let { if (onTv) preview.watch(it) else menu(it) } }, clipLeft = true)
        list = l
        val c = col ?: LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }.also { homeCol = it }
        c.removeAllViews()
        (hero.view.parent as? android.view.ViewGroup)?.removeView(hero.view)   // it may still sit in an older page
        val side = Ui.dp(act, Phone.edge(act, 48))
        if (onTv) {
            // The big card and, beside it, the window that plays a game held OK on
            (preview.view.parent as? ViewGroup)?.removeView(preview.view)
            val top = Ui.hbox(act, 14).apply { addView(hero.view, LinearLayout.LayoutParams(0, -2, 2f)); addView(preview.view, LinearLayout.LayoutParams(0, -2, 1f)) }
            c.addView(top, Ui.matchWrap().apply { setMargins(side, Ui.dp(act, 8), side, Ui.dp(act, 4)) })
        } else c.addView(hero.view, Ui.matchWrap().apply { setMargins(side, Ui.dp(act, 8), side, Ui.dp(act, 4)) })
        c.addView(l, LinearLayout.LayoutParams(-1, 0, 1f))
        if (onTv) c.addView(hint("OK: game info  ·  Hold OK: watch it in the window  ·  ◀ ▶ through a row"), Ui.matchWrap().apply { setMargins(side, 0, side, Ui.dp(act, 4)) })
        content.removeAllViews(); content.addView(c, FrameLayout.LayoutParams(-1, -1))
    }

    // ---- All events (a tab for each day) and Live (everything on now), each with a chip for every sport that has games

    /** A heading and the games under it as a grid that sits in the page's scroll (no scrolling of its own). */
    private fun section(body: LinearLayout, title: String, games: List<SportsGame>, last: Boolean) {
        if (games.isEmpty()) return
        val side = Ui.dp(act, Phone.edge(act, 48))
        body.addView(Ui.text(act, "$title \u00B7 ${games.size}", 13f, Ui.DIM, true).apply { setPadding(side, Ui.dp(act, 14), side, Ui.dp(act, 2)) }, Ui.matchWrap())
        if (onTv) {
            val now = System.currentTimeMillis(); val hide = Prefs.hideScores
            val list = Ui.vbox(act).apply { setPadding(side, Ui.dp(act, 2), side, Ui.dp(act, if (last) 56 else 4)) }
            games.take(80).forEach { g -> list.addView(SportsRowView.build(act, g, hide, now, { open(g) }, { preview.watch(g) }), Ui.matchWrap().apply { topMargin = Ui.dp(act, 6) }) }
            body.addView(list, Ui.matchWrap())
            return
        }
        val grid = CardGrid.Flat(act); CardGrid.apply(grid, act, 230, 6, if (last) 56 else 4)
        CardGrid.flat(grid)
        CardGrid.stretch(grid, CardAdapter(CardKind.GAME, games.take(80).map(::card), lite, { }, { m -> (m.payload as? SportsGame)?.let(::open) }, { m -> (m.payload as? SportsGame)?.let(::menu) }), act, 230)
        body.addView(grid, Ui.matchWrap())
    }

    private fun hint(t: String) = Ui.text(act, t, 12f, Ui.DIM, false, 1).apply { setPadding(Ui.dp(act, 4), Ui.dp(act, 2), 0, 0) }

    private fun chip(row: LinearLayout, tag: String, label: String, selected: Boolean, run: () -> Unit) {
        row.addView(Ui.button(act, label) { focusTag = tag; run() }.also { it.isSelected = selected; it.tag = tag })
    }

    /** All events: a tab for each day, a chip for each sport, then LIVE NOW, THIS WEEK, COMING UP and FINAL one under another. */
    /** True while the page is redrawn for new scores, not for a tab: the list keeps its place. */
    private var keepScroll = false
    private fun scrollOf(v: View?): ScrollView? = (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { i -> g.getChildAt(i).let { c -> c as? ScrollView ?: scrollOf(c) } } }

    /** The game whose card has the remote's focus, so a redraw for new scores can put the focus back on it. */
    private fun focusedGameId(): String? {
        var v: View? = act.currentFocus ?: return null
        (v as? View)?.let { f -> var t: View? = f; while (t != null) { (t.tag as? String)?.takeIf { it.isNotEmpty() && t is LinearLayout && t.isLongClickable }?.let { return it }; t = t.parent as? View } }
        while (v != null && v.parent !is RecyclerView) v = v.parent as? View
        val rv = v?.parent as? RecyclerView ?: return null
        return ((rv.adapter as? CardAdapter)?.modelAt(rv.getChildAdapterPosition(v!!))?.payload as? SportsGame)?.id
    }

    private fun refocusGame(root: View, id: String) {
        fun find(v: View): View? { if (v.tag == id && v.isFocusable) return v; if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i))?.let { return it }; return null }
        find(root)?.let { it.requestFocus(); return }
        val grids = ArrayList<RecyclerView>()
        fun walk(v: View) { if (v is RecyclerView) grids += v else if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i)) }
        walk(root)
        for (g in grids) {
            val at = (g.adapter as? CardAdapter)?.indexOf { (it.payload as? SportsGame)?.id == id } ?: -1
            if (at >= 0) { g.findViewHolderForAdapterPosition(at)?.itemView?.requestFocus(); return }
        }
        grids.firstOrNull()?.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()   // the game has gone from the list: the first card
    }

    private fun events(games: List<SportsGame>) {
        val keepY = if (keepScroll) scrollOf(content)?.scrollY ?: 0 else 0
        val keepGame = if (keepScroll) focusedGameId() else null
        list = null; homeCol = null; content.removeAllViews()
        val col = Ui.vbox(act); val side = Ui.dp(act, Phone.edge(act, 48))
        val now = System.currentTimeMillis(); val tz = TimeZone.getDefault()
        val mineGames = if (onlyTeams) games.filter { SportsFollow.involves(it) || SportsFollow.involvesWord(it) } else SportsFollow.everything(games)
        val pool = mineGames.filter { SportsRows.onDay(it, day, now, tz) }
        val sports = pool.map { SportsLeagues.sportOf(it.league) }.distinct().sorted()
        if (sport != null && sport !in sports) sport = null
        val bars = ArrayList<LinearLayout>()
        val days = Ui.hbox(act, 8).apply { setPadding(side, Ui.dp(act, 8), side, Ui.dp(act, 4)) }
        for (d in -7..7) {
            val label = when (d) { -1 -> "Yesterday"; 0 -> "Today"; 1 -> "Tomorrow"; else -> SimpleDateFormat("EEE d", Locale.getDefault()).also { it.timeZone = tz }.format(now + d * 86_400_000L) }
            days.addView(SportsChips.dayTab(act, label, d == day) { focusTag = "d$d"; day = d; render(true) }.also { it.tag = "d$d" })
        }
        bars += days
        val sp = Ui.hbox(act, 8).apply { setPadding(side, Ui.dp(act, 2), side, Ui.dp(act, 4)) }
        if (sports.size > 1) { chip(sp, "s*", "\u25A6  All", sport == null) { sport = null; render(true) }; sports.forEach { s -> chip(sp, "s$s", SportsLeagues.glyph(s) + "  " + s, sport == s) { sport = s; render(true) } } }
        chip(sp, "mine", if (onlyTeams) "Only my teams" else "My leagues", onlyTeams) { onlyTeams = !onlyTeams; render(true) }
        chip(sp, "leagues", "Showing ${SportsFollow.scope().size} leagues  \u00B7  Choose leagues  \u203A", false) { SportsFollowSheet.chooseLeagues(act) { Http.background { pass(network = true) }; render(true) } }
        bars += sp
        var dayScroll: HorizontalScrollView? = null
        for (bar in bars) { val sc = strip(bar); col.addView(sc, Ui.matchWrap()); if (bar === days) dayScroll = sc }
        val shown = pool.filter { (sport == null || SportsLeagues.sportOf(it.league) == sport) && SportsRows.stage(it, now) != SportsRows.Stage.STALE }
        if (shown.isEmpty()) col.addView(Ui.text(act, if (empty(games)) "" else "No games on this day.", 14f, Ui.DIM).apply { setPadding(side, Ui.dp(act, 24), side, 0) })
        else {
            val body = Ui.vbox(act)
            fun at(st: SportsRows.Stage) = shown.filter { SportsRows.stage(it, now) == st }
            val live = at(SportsRows.Stage.LIVE).sortedBy { it.start }
            val week = at(SportsRows.Stage.WEEK)
            val began = at(SportsRows.Stage.STARTED).sortedBy { it.start }
            val up = at(SportsRows.Stage.UPCOMING).sortedBy { it.start }
            val fin = at(SportsRows.Stage.FINAL).sortedByDescending { it.start }
            val parts = listOf("LIVE NOW" to live, "THIS WEEK" to week, "STARTED" to began, "COMING UP" to up, "FINAL" to fin).filter { it.second.isNotEmpty() }
            parts.forEachIndexed { i, (title, l) -> section(body, title, l, i == parts.lastIndex) }
            col.addView(ScrollView(act).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; addView(body); if (keepY > 0) post { scrollTo(0, keepY) } }, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        if (onTv) {
            (preview.view.parent as? ViewGroup)?.removeView(preview.view)
            col.addView(hint("OK: game info  ·  Hold OK: watch it in the window"), Ui.matchWrap().apply { setMargins(side, 0, side, Ui.dp(act, 4)) })
            val both = Ui.hbox(act, 14).apply { setPadding(0, 0, side, 0) }
            both.addView(col, LinearLayout.LayoutParams(0, -1, 2f)); both.addView(preview.view, LinearLayout.LayoutParams(0, -2, 1f).apply { topMargin = Ui.dp(act, 8) })
            content.addView(both, FrameLayout.LayoutParams(-1, -1))
        } else content.addView(col, FrameLayout.LayoutParams(-1, -1))
        if (keepGame != null) col.post { refocusGame(col, keepGame) }
        dayScroll?.post { days.getChildAt(day + 7)?.let { dayScroll.scrollTo((it.left - side).coerceAtLeast(0), 0) } }
        focusTag?.let { tag -> focusTag = null; col.post { bars.firstNotNullOfOrNull { b -> (0 until b.childCount).map { b.getChildAt(it) }.firstOrNull { it.tag == tag } }?.requestFocus() } }
    }

    // ---- Tables (the football extras have them)

    private fun tables() {
        list = null; homeCol = null; content.removeAllViews()
        val leagues = SportsFollow.scope().filter { (it.startsWith(SportsLeagues.DB) && db[it]?.table?.isNotEmpty() == true) || SportsEspn.hasStandings(it) }
        if (leagues.isEmpty()) { message("Tables come with the leagues that have standings (the big team leagues and the football extras). Follow some in Follow.", "Follow") { followNow() }; return }
        if (tableLeague !in leagues) tableLeague = leagues.first()
        val col = Ui.vbox(act); val side = Ui.dp(act, Phone.edge(act, 48))
        val sw = Ui.hbox(act, 8).apply { setPadding(side, Ui.dp(act, 8), side, Ui.dp(act, 4)) }
        leagues.forEach { k -> sw.addView(SportsChips.logoPill(act, leagueName(k), SportsTeamBook.leagueLogo(k), k == tableLeague) { tableLeague = k; render(true) }) }
        col.addView(strip(sw), Ui.matchWrap())
        val scroll = ScrollView(act).apply { isVerticalScrollBarEnabled = false; clipToPadding = false }
        val body = Ui.vbox(act).apply { setPadding(side, Ui.dp(act, 4), side, Ui.dp(act, 56)) }
        val k = tableLeague
        if (k.startsWith(SportsLeagues.DB)) SportsGameSheet.tableRows(act, db[k]?.table.orEmpty(), emptySet()).forEach { body.addView(it, Ui.matchWrap().apply { topMargin = Ui.dp(act, 3) }) }
        else {
            val st = espnTables[k]
            if (st != null) SportsGameSheet.standingRows(act, st, k).forEach { body.addView(it, Ui.matchWrap().apply { topMargin = Ui.dp(act, 3) }) }
            else if (k in tableFailed) body.addView(Ui.text(act, "The table could not be loaded. Check your network.", 15f, Ui.DIM).apply { setPadding(0, Ui.dp(act, 16), 0, 0) })
            else {
                body.addView(Ui.text(act, "Loading the table…", 15f, Ui.DIM).apply { setPadding(0, Ui.dp(act, 16), 0, 0) })
                Http.background { val s = try { SportsEspn.standings(k) } catch (_: Exception) { null }; Http.post { if (s != null) espnTables[k] = s else tableFailed += k; if (running && mode == 2) render(true) } }
            }
        }
        scroll.addView(body); col.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        content.addView(col, FrameLayout.LayoutParams(-1, -1))
    }

    // ---- A game: its details, and the menu on hold

    private fun open(g: SportsGame) {
        // A game of two teams has a page of its own; the football extras (key moments, the table from the feed) and games of one name stay in the pop-up.
        if (g.home != null && g.away != null && !g.league.startsWith(SportsLeagues.DB)) act.startActivity(android.content.Intent(act, tv.myliststv.launcher.screens.SportsGameActivity::class.java).putExtra("game", g.json().toString()))
        else SportsGameSheet.show(act, g, db[g.league]?.table.orEmpty())
    }

    private fun menu(g: SportsGame) {
        val items = ArrayList<Pair<String, () -> Unit>>()
        items += "Details" to { open(g) }
        for (t in listOfNotNull(g.home, g.away)) if (t.id.isNotEmpty()) items += (if (SportsFollow.isTeam(g.league, t.id)) "Stop following ${t.name}" else "Follow ${t.name}") to {
            val on = SportsFollow.toggleTeam(g.league, t.id, t.name); Pop.toast(act, if (on) "Following ${t.name}" else "Stopped following ${t.name}"); render(true)
        }
        if (g.state == GameState.UPCOMING) items += (if (SportsFollow.hasReminder(g.id)) "Cancel the reminder" else "Remind me") to {
            val on = SportsFollow.toggleReminder(g, SportsGameSheet.titleOf(g)); Pop.toast(act, tv.myliststv.launcher.services.SportsReminderNotifier.message(act, on))
        }
        if (g.state != GameState.FINAL && g.home != null) {
            val rec = RecordSheet.activeFor(g)
            items += (if (rec == null) "Record" else if (rec.state == Rec.RECORDING) "\u25CF Stop recording" else "\u25CF Cancel the recording") to { if (rec == null) RecordSheet.game(act, g) else { RecordSheet.cancel(act, rec); render(true) } }
        }
        Sheet.menu(act, SportsGameSheet.titleOf(g), g.leagueName, items)
    }
}
