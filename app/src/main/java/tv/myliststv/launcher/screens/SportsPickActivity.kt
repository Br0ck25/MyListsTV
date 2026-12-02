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
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import tv.myliststv.launcher.R
import tv.myliststv.launcher.data.*
import tv.myliststv.launcher.ui.*

/**
 * Follow teams and leagues, on a page of its own (not a pop-up): the sports across the top, the leagues of the sport under them, and the teams of the
 * league as a grid of logos (OK follows or stops following). What is followed sits in a bar at the top (OK on one stops following it). The search box
 * finds a team or a league by name in every league; any name (a player, a driver, a fighter) can be followed too. Done goes back to the Sports page.
 * Only the shared sports feed is used: it lists the teams seen in games so far (the football extras list every team), so a league's grid fills up as
 * the league is looked at.
 */
class SportsPickActivity : Activity() {
    /** A team in the grid: the league it is followed in, and what to show. */
    private class Entry(val league: String, val team: SportsTeam, val leagueName: String?)

    private val MORE = "More football"
    private val FIGHT = "Wrestling and boxing"

    private lateinit var followBar: LinearLayout
    private lateinit var sportRow: LinearLayout
    private lateinit var leagueRow: LinearLayout
    private lateinit var actions: LinearLayout
    private lateinit var note: TextView
    private lateinit var grid: RecyclerView
    private lateinit var search: EditText

    private var sport = SportsLeagues.groups.first()
    private var league: String? = null
    private var query = ""
    private var saved: Map<String, List<SportsTeam>> = emptyMap()
    private var dbIndex: List<DbLeague> = emptyList()
    private val asked = HashSet<String>()
    private var entries: List<Entry> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        val side = Ui.dp(c, Phone.edge(c, 48))
        val root = FrameLayout(c).apply { setBackgroundColor(Ui.BG) }
        root.addView(View(c).apply { background = Ui.wash() }, FrameLayout.LayoutParams(-1, -1))
        val page = Ui.vbox(c)

        val head = Ui.hbox(c, 10).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(side, Ui.dp(c, if (Phone.isPhone(c)) 12 else 24), side, Ui.dp(c, 6)) }
        if (Phone.isPhone(c)) head.addView(Ui.iconButton(c, R.drawable.ic_back, "Back") { finish() }, LinearLayout.LayoutParams(Ui.dp(c, 40), Ui.dp(c, 40)))
        head.addView(Ui.text(c, "Follow teams and leagues", 26f, Ui.TEXT, true, 1), LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(Ui.button(c, "Done", true) { finish() })
        page.addView(head, Ui.matchWrap())

        search = EditText(c).apply {
            hint = "Search a team or league"; setHintTextColor(Ui.DIM); setTextColor(Ui.TEXT); setSingleLine(true); Ui.size(this, 16f)
            imeOptions = EditorInfo.IME_ACTION_DONE
            setPadding(Ui.dp(c, 16), Ui.dp(c, 10), Ui.dp(c, 16), Ui.dp(c, 10))
            background = Ui.rounded(c, Ui.FILL, Ui.R_CARD, Ui.CLEAR); foreground = Ui.focusBg(c, Ui.R_CARD, Ui.CLEAR)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun afterTextChanged(e: Editable?) { query = e?.toString().orEmpty().trim(); draw() }
            })
        }
        page.addView(search, Ui.matchWrap().apply { setMargins(side, Ui.dp(c, 4), side, Ui.dp(c, 6)) })

        followBar = Ui.hbox(c, 8).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(side, 0, side, 0) }
        page.addView(HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; addView(followBar) }, Ui.matchWrap())
        sportRow = Ui.hbox(c, 8).apply { setPadding(side, Ui.dp(c, 6), side, 0) }
        page.addView(HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; addView(sportRow) }, Ui.matchWrap())
        leagueRow = Ui.hbox(c, 8).apply { setPadding(side, Ui.dp(c, 6), side, 0) }
        page.addView(HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; addView(leagueRow) }, Ui.matchWrap())
        actions = Ui.hbox(c, 8).apply { setPadding(side, Ui.dp(c, 8), side, 0) }
        page.addView(HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; addView(actions) }, Ui.matchWrap())
        note = Ui.text(c, "", 13f, Ui.DIM).apply { setPadding(side, Ui.dp(c, 6), side, Ui.dp(c, 2)) }
        page.addView(note, Ui.matchWrap())

        grid = RecyclerView(c).apply {
            val cols = ((c.resources.displayMetrics.widthPixels - side * 2) / Ui.dp(c, 150)).coerceAtLeast(3)
            layoutManager = GridLayoutManager(c, cols)
            clipToPadding = false; itemAnimator = null; setPadding(side - Ui.dp(c, 4), Ui.dp(c, 6), side - Ui.dp(c, 4), Ui.dp(c, 40))
            adapter = TeamAdapter()
        }
        page.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(page, FrameLayout.LayoutParams(-1, -1))
        if (Phone.isPhone(c)) Phone.edgeToEdge(this)
        setContentView(root)
        if (Phone.isPhone(c)) Phone.fitBars(root, listOf(head), listOf(grid))
        draw()
        sportRow.getChildAt(0)?.requestFocus()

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

    private fun teamsOf(key: String): List<SportsTeam> =
        if (key.startsWith(SportsLeagues.DB)) dbIndex.firstOrNull { SportsLeagues.DB + it.id == key }?.teams.orEmpty().map { SportsTeam(it.id, it.name, it.name.take(3).uppercase(), it.badge, 0, null) }
        else saved[key].orEmpty()

    /** A league's grid fills from the feed when it is first looked at (its file lists the teams of its games). */
    private fun want(key: String) {
        if (key.startsWith(SportsLeagues.DB) || key == SportsLeagues.WRESTLING || !asked.add(key)) return
        Http.background {
            val s = try { SportsData.refresh(key).first } catch (_: Exception) { null }
            if (s != null) Http.post { saved = saved + (key to (saved[key].orEmpty() + s.teams).distinctBy { it.id }); if (league == key) draw() }
        }
    }

    // ---- Drawing

    private fun chip(row: LinearLayout, label: String, selected: Boolean, run: () -> Unit) {
        row.addView(Ui.button(this, label) { run() }.also { it.isSelected = selected })
    }

    private fun draw() {
        val c = this
        // What is followed now: OK on one stops following it
        drawFollowOnly()

        val searching = query.length >= 2
        sportRow.removeAllViews(); leagueRow.removeAllViews(); actions.removeAllViews()
        val sports = SportsLeagues.groups + listOf(FIGHT, MORE)
        if (!searching) sports.forEach { s -> chip(sportRow, s, s == sport) { sport = s; league = null; draw() } }
        else sportRow.addView(Ui.text(c, "Results for “$query”", 14f, Ui.TEXT2, true))

        entries = emptyList()
        if (searching) {
            val q = query
            val lg = (SportsLeagues.espn.map { it.key to it.name } + dbIndex.map { (SportsLeagues.DB + it.id) to it.name }).filter { it.second.contains(q, true) }.take(24)
            lg.forEach { (k, nm) -> chip(leagueRow, nm, false) { jump(k) } }
            val teams = (SportsLeagues.espn.flatMap { l -> teamsOf(l.key).map { Entry(l.key, it, l.name) } } + dbIndex.flatMap { l -> teamsOf(SportsLeagues.DB + l.id).map { Entry(SportsLeagues.DB + l.id, it, l.name) } })
                .filter { it.team.name.contains(q, true) || it.team.abbr.equals(q, true) }.distinctBy { it.league + it.team.id }.take(80)
            entries = teams
            note.text = if (teams.isEmpty() && lg.isEmpty()) "Nothing in the leagues matches “$query”. You can still follow it as a name: any game with it in the title or a team name shows on My Sports." else "${teams.size} teams match. Press OK to follow or stop following."
            chip(actions, if (SportsFollow.isWord(query)) "Following “$query”" else "Follow “$query” as a name", SportsFollow.isWord(query)) { SportsFollow.toggleWord(query); draw() }
        } else {
            val lgs = leaguesOf(sport)
            if (league == null || lgs.none { it.first == league }) league = lgs.firstOrNull()?.first
            lgs.forEach { (k, nm) -> chip(leagueRow, nm, k == league) { league = k; draw() } }
            val k = league
            if (k != null) {
                want(k)
                val on = SportsFollow.isOn(k)
                chip(actions, if (on) "Following ${nameOf(k)}" else "Follow ${nameOf(k)}", on) { SportsFollow.setOn(k, !SportsFollow.isOn(k)); draw() }
                entries = teamsOf(k).sortedBy { it.name }.map { Entry(k, it, null) }
                note.text = when {
                    k == SportsLeagues.WRESTLING -> "Weekly shows, big events and fight cards, with dates and venues. Follow it to see them on My Sports."
                    entries.isEmpty() -> if (sport == MORE && dbIndex.isEmpty()) "Loading the football leagues…" else "Looking for the teams in ${nameOf(k)}. They are listed from its games, so a league with no games yet may have none. Follow the league to see its games."
                    k.startsWith(SportsLeagues.DB) -> "${entries.size} teams. Press OK to follow or stop following a team."
                    else -> "${entries.size} teams. Press OK to follow or stop following a team."
                }
            }
            chip(actions, "Follow a name…", false) { Sheet.ask(c, "Follow a name", "A player, driver, fighter or team", "Follow") { v -> if (v.trim().length >= 2) { SportsFollow.toggleWord(v); draw() } } }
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

    // ---- The grid of teams

    private inner class TeamAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = entries.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val c = parent.context
            val cell = Ui.vbox(c).apply {
                gravity = Gravity.CENTER; isFocusable = true; isClickable = true
                setPadding(Ui.dp(c, 8), Ui.dp(c, 8), Ui.dp(c, 8), Ui.dp(c, 8))
                layoutParams = RecyclerView.LayoutParams(-1, Ui.dp(c, 108)).apply { setMargins(Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4)) }
                foreground = Ui.focusBg(c, Ui.R_CARD, Ui.CLEAR)
            }
            cell.addView(ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER }, LinearLayout.LayoutParams(Ui.dp(c, 44), Ui.dp(c, 44)))
            cell.addView(Ui.text(c, "", 13f, Ui.TEXT, true, 2).apply { gravity = Gravity.CENTER }, Ui.matchWrap().apply { topMargin = Ui.dp(c, 6) })
            cell.addView(Ui.text(c, "", 11f, Ui.DIM, false, 1).apply { gravity = Gravity.CENTER }, Ui.matchWrap())
            return object : RecyclerView.ViewHolder(cell) {}
        }

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            val e = entries[position]; val cell = h.itemView as LinearLayout; val c = cell.context
            val on = SportsFollow.isTeam(e.league, e.team.id)
            cell.background = Ui.rounded(c, Ui.FILL, Ui.R_CARD, if (on) Ui.BRAND else Ui.CLEAR)
            val logo = cell.getChildAt(0) as ImageView
            if (e.team.logo.isNullOrEmpty()) logo.setImageDrawable(null) else ImageLoader.load(logo, e.team.logo, Ui.dp(c, 44), Ui.dp(c, 44), alpha = true)
            (cell.getChildAt(1) as TextView).text = if (on) "✓ ${e.team.name}" else e.team.name
            (cell.getChildAt(2) as TextView).text = e.leagueName.orEmpty()
            (cell.getChildAt(2) as TextView).visibility = if (e.leagueName == null) View.GONE else View.VISIBLE
            cell.setOnClickListener {
                SportsFollow.toggleTeam(e.league, e.team.id, e.team.name)
                notifyItemChanged(position)
                drawFollowOnly()
            }
        }
    }

    /** Just the bar of what is followed (so the grid keeps its place and focus when a team is ticked). */
    private fun drawFollowOnly() {
        val c = this
        followBar.removeAllViews()
        val n = SportsFollow.teams().size + SportsFollow.leagues().size + SportsFollow.words().size
        followBar.addView(Ui.text(c, "FOLLOWING · $n", 12f, Ui.DIM, true))
        SportsFollow.teams().forEach { t -> chip(followBar, "${t.name}  ✕", false) { SportsFollow.toggleTeam(t.league, t.id, t.name); draw() } }
        SportsFollow.leagues().forEach { k -> chip(followBar, "${nameOf(k)}  ✕", false) { SportsFollow.setOn(k, false); draw() } }
        SportsFollow.words().forEach { w -> chip(followBar, "“$w”  ✕", false) { SportsFollow.toggleWord(w); draw() } }
    }
}
