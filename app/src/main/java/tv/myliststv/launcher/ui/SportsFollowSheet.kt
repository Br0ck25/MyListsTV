package tv.myliststv.launcher.ui

import android.app.Activity
import tv.myliststv.launcher.data.*

/**
 * Picking what the Sports page follows, on one screen: a search box (a team, a league, or any name such as a player or driver), what is followed now
 * (OK stops following it), and the lists to browse: every league by sport, every team, more football leagues, wrestling and boxing, Hide scores.
 * Every list is a checklist: OK ticks or unticks, the list stays open, and the page refreshes when it is closed.
 */
object SportsFollowSheet {
    private var dirty = false

    /** The saved team lists of every league (read off the main thread), for finding a team by name. */
    private fun savedTeams(): Map<String, List<SportsTeam>> = SportsLeagues.espn.associate { it.key to SportsData.savedTeams(it.key) }.filterValues { it.isNotEmpty() }

    /** [teamsOf] gives the teams known for a league (the ones seen in its games, or the extras' full list); [changed] runs when the Follow screen closes after a change. */
    fun show(act: Activity, dbIndex: List<DbLeague>, teamsOf: (String) -> List<SportsTeam>, nameOf: (String) -> String, changed: () -> Unit) {
        val mark = { dirty = true }
        val done = { if (dirty) { dirty = false; changed() } }
        val s = Sheet(act, "Follow", "Search for a team, league, player or driver, or pick from the lists below.")
        s.onDismiss { done() }
        var q = ""
        fun allTeams(): List<Pair<String, SportsTeam>> =
            SportsLeagues.espn.flatMap { l -> teamsOf(l.key).filter { it.id.isNotEmpty() }.map { l.key to it } } +
                SportsFollow.leagues().filter { it.startsWith(SportsLeagues.DB) }.flatMap { k -> teamsOf(k).map { k to it } }

        fun fill() {
            s.clearFrom(1)
            val at = s.focusIndex()
            if (q.isBlank()) {
                val n = SportsFollow.leagues().size + SportsFollow.teams().size + SportsFollow.words().size
                if (n > 0) s.label("FOLLOWING · $n  (OK stops following)")
                SportsFollow.leagues().forEach { k -> s.card(nameOf(k), "League", selected = true) { SportsFollow.setOn(k, false); mark(); fill() } }
                SportsFollow.teams().forEach { f -> s.card(f.name, nameOf(f.league), selected = true) { SportsFollow.toggleTeam(f.league, f.id, f.name); mark(); fill() } }
                SportsFollow.words().forEach { w -> s.card(w, "A name you follow", selected = true) { SportsFollow.toggleWord(w); mark(); fill() } }
                s.label("BROWSE")
                s.card("Leagues by sport", "${SportsFollow.leagues().count { SportsLeagues.isEspn(it) }} on") { s.dismiss(); leagues(act, mark) { done() } }
                s.card("Teams", "${SportsFollow.teams().size} followed") { s.dismiss(); teams(act, teamsOf, nameOf, mark) { done() } }
                s.card("More football leagues", "${SportsFollow.leagues().count { it.startsWith(SportsLeagues.DB) }} on, with tables") { s.dismiss(); moreFootball(act, dbIndex, mark) { done() } }
                s.card("Wrestling and boxing", if (SportsFollow.isOn(SportsLeagues.WRESTLING)) "On" else "Off", selected = SportsFollow.isOn(SportsLeagues.WRESTLING)) { SportsFollow.setOn(SportsLeagues.WRESTLING, !SportsFollow.isOn(SportsLeagues.WRESTLING)); mark(); fill() }
                s.card("Hide scores", if (Prefs.hideScores) "On: times and teams only" else "Off", selected = Prefs.hideScores) { Prefs.hideScores = !Prefs.hideScores; mark(); fill() }
            } else {
                val w = q.trim()
                val lg = SportsLeagues.espn.filter { it.name.contains(w, true) || it.group.contains(w, true) }.take(12)
                val tm = allTeams().filter { it.second.name.contains(w, true) || it.second.abbr.equals(w, true) }.distinctBy { it.first + it.second.id }.take(30)
                if (lg.isNotEmpty()) s.label("LEAGUES")
                lg.forEach { l -> s.card(l.name, l.group, selected = SportsFollow.isOn(l.key)) { SportsFollow.setOn(l.key, !SportsFollow.isOn(l.key)); mark(); fill() } }
                if (tm.isNotEmpty()) s.label("TEAMS")
                tm.forEach { (k, x) -> s.card(x.name, nameOf(k), selected = SportsFollow.isTeam(k, x.id)) { SportsFollow.toggleTeam(k, x.id, x.name); mark(); fill() } }
                if (w.length >= 2) { s.label("A NAME"); s.card("“$w”", "Follow any game with this name, such as a player, driver or fighter", selected = SportsFollow.isWord(w)) { SportsFollow.toggleWord(w); mark(); fill() } }
            }
            s.focusAt(at)
        }
        val field = s.field("Search teams, leagues and names", "") { v -> q = v; fill() }
        field.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
            override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
            override fun afterTextChanged(e: android.text.Editable?) { q = e?.toString().orEmpty(); fill() }
        })
        fill(); s.show()
    }

    /** One row of a checklist: [header] is a heading shown above it (when it starts a new group). */
    private class Item(val name: String, val sub: String?, val on: Boolean, val header: String? = null)

    /** A list of choices that stay open: OK ticks or unticks, and [toggle] is told which one was pressed. */
    private fun checklist(act: Activity, title: String, note: String?, items: List<Item>, toggle: (Int) -> Unit, back: () -> Unit) {
        val s = Sheet(act, title, note).onDismiss { back() }
        var state = items.map { it.on }
        fun fill() {
            s.clear()
            s.card("Done") { s.dismiss() }
            items.forEachIndexed { i, it -> it.header?.let { h -> s.label(h) }
                s.card(it.name, it.sub, selected = state[i]) { toggle(i); state = state.toMutableList().also { x -> x[i] = !x[i] }; val at = s.focusIndex(); fill(); s.focusAt(at) } }
        }
        fill(); s.show(); s.focusAt(1)
    }

    /** The Follow screen from Settings and from the page: the saved team lists are read first (off the main thread), so teams can be found by name. */
    fun fromSettings(act: Activity) {
        Http.background {
            val saved = savedTeams()
            Http.post { show(act, emptyList(), { k -> saved[k].orEmpty() }, { k -> SportsLeagues.find(k)?.name ?: k }) { } }
        }
    }

    /** Same, for the Sports page, which knows more (the teams of the leagues on screen, the football extras). */
    fun fromPage(act: Activity, dbIndex: List<DbLeague>, teamsOf: (String) -> List<SportsTeam>, nameOf: (String) -> String, changed: () -> Unit) {
        Http.background {
            val saved = savedTeams()
            Http.post { show(act, dbIndex, { k -> (teamsOf(k) + saved[k].orEmpty()).distinctBy { it.id } }, nameOf, changed) }
        }
    }

    /** Every league in one list, a heading for each sport, so there is nothing to dig through. */
    private fun leagues(act: Activity, mark: () -> Unit, back: () -> Unit) {
        val list = SportsLeagues.groups.flatMap { g -> SportsLeagues.espn.filter { it.group == g } }
        val items = list.mapIndexed { i, l -> Item(l.name, null, SportsFollow.isOn(l.key), if (i == 0 || list[i - 1].group != l.group) l.group else null) }
        checklist(act, "Leagues", "Press OK to follow or stop following. Press Done when finished.", items, { i -> SportsFollow.setOn(list[i].key, !SportsFollow.isOn(list[i].key)); mark() }, back)
    }

    /** Every team of every league that is on, in one list (followed ones first), with its league under its name. */
    private fun teams(act: Activity, teamsOf: (String) -> List<SportsTeam>, nameOf: (String) -> String, mark: () -> Unit, back: () -> Unit) {
        val on = SportsFollow.leagues().filter { it != SportsLeagues.WRESTLING }
        data class T(val league: String, val team: SportsTeam)
        val all = on.flatMap { k -> teamsOf(k).filter { it.id.isNotEmpty() }.map { T(k, it) } } +
            SportsFollow.teams().filter { f -> on.none { k -> k == f.league } }.map { f -> T(f.league, SportsTeam(f.id, f.name, "", null, 0, null)) }
        if (all.isEmpty()) { Sheet.message(act, "Teams", "No teams are known yet. Turn on some leagues first, open the Sports page so it loads them, then come back. You can also hold OK on any game to follow its teams.", Sheet.Act("Back") { back() }); return }
        val list = all.sortedWith(compareBy({ !SportsFollow.isTeam(it.league, it.team.id) }, { it.team.name }))
        val items = list.mapIndexed { i, x -> Item(x.team.name, nameOf(x.league), SportsFollow.isTeam(x.league, x.team.id), if (i == 0) (if (SportsFollow.isTeam(x.league, x.team.id)) "Following" else "Teams") else if (SportsFollow.isTeam(list[i - 1].league, list[i - 1].team.id) && !SportsFollow.isTeam(x.league, x.team.id)) "Other teams" else null) }
        checklist(act, "Teams", "Press OK to follow a team. Its games get their own row on Home.", items, { i -> SportsFollow.toggleTeam(list[i].league, list[i].team.id, list[i].team.name); mark() }, back)
    }

    private fun moreFootball(act: Activity, index: List<DbLeague>, mark: () -> Unit, back: () -> Unit) {
        if (index.isEmpty()) {
            Pop.toast(act, "Loading the football leagues…")
            Http.background {
                val loaded = SportsData.text("sportsdb/index.json", 6 * 3600_000L).first?.let { SportsParse.index(it) }.orEmpty()
                Http.post { if (loaded.isEmpty()) { Pop.toast(act, "The football league list could not be loaded. Try again later.", true); back() } else moreFootball(act, loaded, mark, back) }
            }
            return
        }
        val list = index.sortedBy { it.name }
        checklist(act, "More football leagues", "These have league tables.", list.map { Item(it.name, null, SportsFollow.isOn(SportsLeagues.DB + it.id)) }, { i -> val k = SportsLeagues.DB + list[i].id; SportsFollow.setOn(k, !SportsFollow.isOn(k)); mark() }, back)
    }
}
