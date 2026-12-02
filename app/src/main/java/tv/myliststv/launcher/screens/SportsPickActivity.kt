package tv.myliststv.launcher.screens

import android.app.Activity
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import tv.myliststv.launcher.R
import tv.myliststv.launcher.data.*
import tv.myliststv.launcher.ui.*

/**
 * Follow teams and leagues, on a page of its own: the sports down the left (across the top on an upright phone), the leagues of the sport next to them,
 * and the teams of the league as a grid of colour cards under letter headings (OK follows or stops following). What is followed sits in a bar at the top
 * (OK on one stops following it). The search box finds a team in every league at once (every college sport: Kentucky is in football, both basketballs,
 * baseball, softball, volleyball...) and any league by name; any name (a player, a driver, a fighter) can be followed too. Done goes back to Sports.
 * Teams come from the app's own team list ([SportsTeamBook]) and from the feed, so nothing is asked of the network but the logos.
 */
class SportsPickActivity : Activity() {
    /** A team in the grid: the league it is followed in, and the line under its name. */
    private class Entry(val league: String, val team: SportsTeam, val sub: String)
    private sealed class Item { class Head(val letter: String) : Item(); class Team(val e: Entry) : Item() }

    private val MORE = "More football"
    private val FIGHT = "Wrestling and boxing"

    private lateinit var followBar: LinearLayout
    private lateinit var sportBox: LinearLayout
    private lateinit var leagueRow: LinearLayout
    private lateinit var actions: LinearLayout
    private lateinit var note: TextView
    private lateinit var grid: RecyclerView
    private lateinit var search: EditText
    private var cols = 3

    private var sport = SportsLeagues.groups.first()
    private var league: String? = null
    private var query = ""
    private var saved: Map<String, List<SportsTeam>> = emptyMap()
    private var dbIndex: List<DbLeague> = emptyList()
    private val asked = HashSet<String>()
    private var items: List<Item> = emptyList()
    private val sideList by lazy { !Phone.portrait(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        val side = Ui.dp(c, Phone.edge(c, 48))
        val root = FrameLayout(c).apply { setBackgroundColor(Ui.BG) }
        root.addView(View(c).apply { background = Ui.wash() }, FrameLayout.LayoutParams(-1, -1))
        val page = Ui.vbox(c)

        search = EditText(c).apply {
            hint = "Search teams and leagues"; setHintTextColor(Ui.DIM); setTextColor(Ui.TEXT); setSingleLine(true); Ui.size(this, 16f)
            imeOptions = EditorInfo.IME_ACTION_DONE
            setPadding(Ui.dp(c, 16), Ui.dp(c, 10), Ui.dp(c, 16), Ui.dp(c, 10))
            background = Ui.rounded(c, Ui.FILL, Ui.R_PILL); foreground = Ui.focusBg(c, Ui.R_PILL, Ui.CLEAR)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun afterTextChanged(e: Editable?) { query = e?.toString().orEmpty().trim(); draw() }
            })
        }
        val head = Ui.hbox(c, 12).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(side, Ui.dp(c, if (Phone.isPhone(c)) 12 else 22), side, Ui.dp(c, 8)) }
        if (Phone.isPhone(c)) head.addView(Ui.iconButton(c, R.drawable.ic_back, "Back") { finish() }, LinearLayout.LayoutParams(Ui.dp(c, 40), Ui.dp(c, 40)))
        if (sideList) head.addView(Ui.button(c, "‹  Sports") { finish() })
        head.addView(Ui.text(c, "Follow Teams & Leagues", 24f, Ui.TEXT, true, 1), LinearLayout.LayoutParams(0, -2, 1f))
        if (sideList) head.addView(search, LinearLayout.LayoutParams(Ui.dp(c, 300), -2))
        head.addView(Ui.button(c, "↕  Arrange") { SportsArrange.show(c, { nameOf(it) }, { draw() }) })
        head.addView(Ui.button(c, "✓  Done", true) { finish() })
        page.addView(head, Ui.matchWrap())
        if (!sideList) page.addView(search, Ui.matchWrap().apply { setMargins(side, 0, side, Ui.dp(c, 6)) })

        // What is followed now: OK on one stops following it
        followBar = Ui.hbox(c, 8).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(c, 14), Ui.dp(c, 6), Ui.dp(c, 14), Ui.dp(c, 6)) }
        val panel = HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; background = Ui.rounded(c, Ui.FILL, Ui.R_PILL); clipToOutline = true; addView(followBar) }   // clipped to the rounded bar, so a long list never shows past its end
        page.addView(panel, Ui.matchWrap().apply { setMargins(side, 0, side, Ui.dp(c, 4)) })
        page.addView(Ui.text(c, "OK on one to stop following it", 12f, Ui.DIM).apply { setPadding(side + Ui.dp(c, 8), 0, side, Ui.dp(c, 8)) }, Ui.matchWrap())

        sportBox = if (sideList) Ui.vbox(c) else Ui.hbox(c, 8)
        leagueRow = Ui.hbox(c, 8)
        actions = Ui.hbox(c, 8)
        note = Ui.text(c, "", 13f, Ui.DIM)
        cols = (((c.resources.displayMetrics.widthPixels - side * 2 - (if (sideList) Ui.dp(c, 210) else 0)) / Ui.dp(c, 170))).coerceAtLeast(2)
        grid = RecyclerView(c).apply {
            layoutManager = GridLayoutManager(c, cols).apply { spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() { override fun getSpanSize(i: Int) = if (items.getOrNull(i) is Item.Head) cols else 1 } }
            clipToPadding = false; itemAnimator = null; setPadding(0, Ui.dp(c, 6), 0, Ui.dp(c, 40))
            adapter = TeamAdapter()
        }
        val right = Ui.vbox(c)
        right.addView(HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; addView(leagueRow) }, Ui.matchWrap())
        right.addView(HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; addView(actions) }, Ui.matchWrap().apply { topMargin = Ui.dp(c, 8) })
        right.addView(note, Ui.matchWrap().apply { topMargin = Ui.dp(c, 8) })
        right.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        if (sideList) {
            val body = Ui.hbox(c, 16).apply { setPadding(side, 0, side, 0) }
            body.addView(ScrollView(c).apply { isVerticalScrollBarEnabled = false; addView(sportBox) }, LinearLayout.LayoutParams(Ui.dp(c, 214), -1))
            body.addView(right, LinearLayout.LayoutParams(0, -1, 1f))
            page.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        } else {
            page.addView(HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; setPadding(side, 0, side, 0); addView(sportBox) }, Ui.matchWrap())
            right.setPadding(side, Ui.dp(c, 6), side, 0)
            page.addView(right, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        root.addView(page, FrameLayout.LayoutParams(-1, -1))
        if (Phone.isPhone(c)) Phone.edgeToEdge(this)
        setContentView(root)
        if (Phone.isPhone(c)) Phone.fitBars(root, listOf(head), listOf(grid))
        draw()
        sportBox.getChildAt(0)?.requestFocus()

        Http.background {
            val book = SportsTeamBook.load(this)
            val s = SportsLeagues.espn.associate { it.key to (book[it.key].orEmpty() + SportsData.savedTeams(it.key)).distinctBy { t -> t.id } }.filterValues { it.isNotEmpty() }
            val idx = try { SportsData.text("sportsdb/index.json", 6 * 3600_000L).first?.let { SportsParse.index(it) }.orEmpty() } catch (_: Exception) { emptyList() }
            Http.post { saved = s; dbIndex = idx; draw() }
        }
    }

    // ---- What is known

    private fun leaguesOf(sport: String): List<Pair<String, String>> = when (sport) {
        MORE -> dbIndex.sortedBy { it.name }.map { (SportsLeagues.DB + it.id) to it.name }
        FIGHT -> listOf(SportsLeagues.WRESTLING to FIGHT)
        else -> SportsLeagues.espn.filter { it.group == sport }.map { it.key to it.name }
    }

    private fun nameOf(key: String): String = SportsLeagues.find(key)?.name ?: if (key == SportsLeagues.WRESTLING) FIGHT else dbIndex.firstOrNull { SportsLeagues.DB + it.id == key }?.name ?: key
    private fun shortOf(key: String): String = if (key.startsWith(SportsLeagues.DB)) nameOf(key) else SportsLeagues.short(key)

    private fun teamsOf(key: String): List<SportsTeam> =
        if (key.startsWith(SportsLeagues.DB)) dbIndex.firstOrNull { SportsLeagues.DB + it.id == key }?.teams.orEmpty().map { SportsTeam(it.id, it.name, it.name.take(3).uppercase(), it.badge, 0, null) }
        else saved[key].orEmpty()

    /** A league's grid also fills from the feed when first looked at (its file lists the teams of its games), for a team the app's list does not know. */
    private fun want(key: String) {
        if (key.startsWith(SportsLeagues.DB) || key == SportsLeagues.WRESTLING || !asked.add(key)) return
        Http.background {
            val s = try { SportsData.refresh(key).first } catch (_: Exception) { null }
            if (s != null) Http.post { saved = saved + (key to (saved[key].orEmpty() + s.teams).distinctBy { it.id }); if (league == key) draw() }
        }
    }

    // ---- Drawing

    private fun chip(row: LinearLayout, label: String, selected: Boolean, run: () -> Unit) { row.addView(Ui.button(this, label) { run() }.also { it.isSelected = selected }) }

    private fun draw() {
        val c = this
        drawFollowOnly()
        val searching = query.length >= 2
        sportBox.removeAllViews(); leagueRow.removeAllViews(); actions.removeAllViews()
        val sports = SportsLeagues.groups + listOf(FIGHT, MORE)
        sports.forEach { s ->
            val label = (if (s == FIGHT) SportsLeagues.glyph("Fighting") else if (s == MORE) SportsLeagues.glyph("Football") else SportsLeagues.glyph(s)) + "  " + s
            val count = SportsFollow.teams().count { SportsLeagues.sportOf(it.league) == s || (s == MORE && it.league.startsWith(SportsLeagues.DB)) } + SportsFollow.leagues().count { SportsLeagues.sportOf(it) == s && !it.startsWith(SportsLeagues.DB) }
            val b = SportsFollowViews.sportRow(c, label, count, s == sport && !searching, sideList) { query = ""; search.setText(""); sport = s; league = null; draw() }
            if (sideList) sportBox.addView(b, Ui.matchWrap().apply { bottomMargin = Ui.dp(c, 6) }) else sportBox.addView(b)
        }

        var teams: List<Entry> = emptyList()
        if (searching) {
            val q = query
            val lg = (SportsLeagues.espn.map { it.key to it.name } + dbIndex.map { (SportsLeagues.DB + it.id) to it.name }).filter { it.second.contains(q, true) || SportsLeagues.short(it.first).contains(q, true) }.take(30)
            lg.forEach { (k, nm) -> leagueRow.addView(SportsChips.logoPill(c, nm, SportsTeamBook.leagueLogo(k), false) { jump(k) }) }
            teams = (SportsLeagues.espn.flatMap { l -> teamsOf(l.key).map { Entry(l.key, it, listOf(shortOf(l.key), it.place).filter { s -> s.isNotEmpty() }.joinToString(" · ")) } } +
                dbIndex.flatMap { l -> teamsOf(SportsLeagues.DB + l.id).map { Entry(SportsLeagues.DB + l.id, it, l.name) } })
                .filter { it.team.name.contains(q, true) || it.team.place.contains(q, true) || it.team.abbr.equals(q, true) }.distinctBy { it.league + it.team.id }
                .sortedWith(compareBy({ !it.team.name.startsWith(q, true) }, { it.team.name }, { it.league }))
            note.text = (if (lg.isNotEmpty()) "${lg.size} ${if (lg.size == 1) "league" else "leagues"} match. " else "") +
                (if (teams.isEmpty() && lg.isEmpty()) "Nothing in the leagues matches “$query”. You can still follow it as a name: any game with it in the title or a team name shows on My Sports." else "${teams.size} teams match “$query”. Press OK to follow or stop following.")
            chip(actions, if (SportsFollow.isWord(query)) "★  Following “$query”" else "☆  Follow “$query” as a name", SportsFollow.isWord(query)) { SportsFollow.toggleWord(query); draw() }
            items = teams.map { Item.Team(it) }
        } else {
            val lgs = leaguesOf(sport)
            if (league == null || lgs.none { it.first == league }) league = lgs.firstOrNull()?.first
            lgs.forEach { (k, nm) ->
                val followedTeams = SportsFollow.teams().count { it.league == k }
                val sub = if (followedTeams > 0) "$followedTeams followed" else if (SportsFollow.isOn(k)) "Following" else if (k == SportsLeagues.WRESTLING) "Shows and fights" else "Teams"
                leagueRow.addView(SportsFollowViews.leagueCard(c, nm, SportsTeamBook.leagueLogo(k), sub, k == league) { league = k; draw() })
            }
            val k = league
            if (k != null) {
                want(k)
                val on = SportsFollow.isOn(k)
                chip(actions, if (on) "★  Following ${nameOf(k)}" else "☆  Follow ${nameOf(k)}", on) { SportsFollow.setOn(k, !SportsFollow.isOn(k)); draw() }
                teams = teamsOf(k).sortedBy { it.name }.map { Entry(k, it, it.place) }
                note.text = when {
                    k == SportsLeagues.WRESTLING -> "Weekly shows, big events and fight cards, with dates and venues. Follow it to see them on My Sports."
                    teams.isEmpty() -> if (sport == MORE && dbIndex.isEmpty()) "Loading the football leagues…" else "Looking for the teams in ${nameOf(k)}. Follow the league to see its games."
                    else -> "${teams.size} teams. Press OK to follow or stop following a team."
                }
                // Letter headings, as in a phone book
                items = teams.groupBy { it.team.name.firstOrNull { ch -> ch.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "#" }.flatMap { (l, es) -> listOf<Item>(Item.Head(l)) + es.map { Item.Team(it) } }
            } else items = emptyList()
            chip(actions, "＋  Follow a name…", false) { Sheet.ask(c, "Follow a name", "A player, driver, fighter or team", "Follow") { v -> if (v.trim().length >= 2) { SportsFollow.toggleWord(v); draw() } } }
        }
        chip(actions, if (Prefs.hideScores) "Scores hidden" else "Hide scores", Prefs.hideScores) { Prefs.hideScores = !Prefs.hideScores; draw() }
        (grid.adapter as TeamAdapter).notifyDataSetChanged()
    }

    /** A league found by search: its sport and league are opened, with the search cleared. */
    private fun jump(key: String) {
        sport = if (key.startsWith(SportsLeagues.DB)) MORE else SportsLeagues.find(key)?.group ?: FIGHT
        league = key; query = ""; search.setText("")
        draw()
    }

    /** Just the bar of what is followed (so the grid keeps its place and focus when a team is ticked). */
    private fun drawFollowOnly() {
        val c = this
        followBar.removeAllViews()
        val n = SportsFollow.teams().size + SportsFollow.leagues().size + SportsFollow.words().size
        followBar.addView(Ui.text(c, "FOLLOWING · $n", 12f, Ui.DIM, true))
        if (n == 0) followBar.addView(Ui.text(c, "Nothing yet: pick a team below.", 14f, Ui.TEXT2))
        fun pill(label: String, logo: String?, run: () -> Unit) { followBar.addView(SportsChips.logoPill(c, "$label  ✕", logo, false) { run() }) }
        SportsFollow.teams().forEach { t -> pill(t.name + " · " + shortOf(t.league), teamsOf(t.league).firstOrNull { it.id == t.id }?.logo) { SportsFollow.toggleTeam(t.league, t.id, t.name); draw() } }
        SportsFollow.leagues().forEach { k -> pill(nameOf(k), SportsTeamBook.leagueLogo(k)) { SportsFollow.setOn(k, false); draw() } }
        SportsFollow.words().forEach { w -> pill("“$w”", null) { SportsFollow.toggleWord(w); draw() } }
    }

    // ---- The grid of teams, under letter headings

    private inner class TeamAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = items.size
        override fun getItemViewType(position: Int) = if (items[position] is Item.Head) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val c = parent.context
            if (viewType == 0) {
                val t = Ui.text(c, "", 13f, Ui.DIM, true).apply { setPadding(Ui.dp(c, 6), Ui.dp(c, 12), 0, Ui.dp(c, 2)); layoutParams = RecyclerView.LayoutParams(-1, -2) }
                return object : RecyclerView.ViewHolder(t) {}
            }
            val cell = Ui.hbox(c, 10).apply {
                gravity = Gravity.CENTER_VERTICAL; isFocusable = true; isClickable = true
                setPadding(Ui.dp(c, 12), Ui.dp(c, 8), Ui.dp(c, 10), Ui.dp(c, 8))
                layoutParams = RecyclerView.LayoutParams(-1, Ui.dp(c, 64)).apply { setMargins(Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4)) }
                foreground = Ui.focusBg(c, Ui.R_CARD, Ui.CLEAR)
            }
            cell.addView(ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER }, LinearLayout.LayoutParams(Ui.dp(c, 42), Ui.dp(c, 42)))
            val words = Ui.vbox(c)
            words.addView(Ui.text(c, "", 15f, Ui.TEXT, true, 1)); words.addView(Ui.text(c, "", 12f, Ui.TEXT2, false, 1))
            cell.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
            return object : RecyclerView.ViewHolder(cell) {}
        }

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            val it = items[position]
            if (it is Item.Head) { (h.itemView as TextView).text = it.letter; return }
            val e = (it as Item.Team).e; val cell = h.itemView as LinearLayout; val c = cell.context
            val on = SportsFollow.isTeam(e.league, e.team.id)
            cell.background = Ui.teamBand(c, e.team.color, Ui.R_CARD, if (on) Ui.BRAND else Ui.CLEAR)
            val logo = cell.getChildAt(0) as ImageView
            if (e.team.logo.isNullOrEmpty()) logo.setImageDrawable(null) else ImageLoader.load(logo, e.team.logo, Ui.dp(c, 42), Ui.dp(c, 42), alpha = true)
            val words = cell.getChildAt(1) as LinearLayout
            (words.getChildAt(0) as TextView).text = if (on) "${e.team.name}  ★" else e.team.name
            (words.getChildAt(1) as TextView).apply { text = e.sub; visibility = if (e.sub.isEmpty()) View.GONE else View.VISIBLE }
            cell.setOnClickListener {
                SportsFollow.toggleTeam(e.league, e.team.id, e.team.name)
                notifyItemChanged(position)
                drawFollowOnly()
            }
        }
    }
}
