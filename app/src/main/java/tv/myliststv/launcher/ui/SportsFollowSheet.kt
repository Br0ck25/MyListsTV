package tv.myliststv.launcher.ui

import android.app.Activity
import tv.myliststv.launcher.data.*

/**
 * Picking what the Sports page follows: leagues (in groups), teams (per league), more football leagues (the feed's extras), wrestling and boxing, and
 * Hide scores. Every list is a checklist: OK ticks or unticks, the list stays open, and the page refreshes when it is closed.
 */
object SportsFollowSheet {
    private var dirty = false

    /** [teamsOf] gives the teams known for a league (the ones seen in its recent games, or the extras' full list); [changed] runs when the Follow menu closes after a change. */
    fun show(act: Activity, dbIndex: List<DbLeague>, teamsOf: (String) -> List<SportsTeam>, nameOf: (String) -> String, changed: () -> Unit) {
        val mark = { dirty = true }
        val done = { if (dirty) { dirty = false; changed() } }
        fun menu() {
            val s = Sheet(act, "Follow", "Choose what the Sports page shows.")
            s.onDismiss { done() }
            s.card("Leagues", "${SportsFollow.leagues().count { SportsLeagues.isEspn(it) }} on") { s.dismiss(); leagues(act, mark) { done() } }
            s.card("Teams", "${SportsFollow.teams().size} followed") { s.dismiss(); teams(act, teamsOf, nameOf, mark) { done() } }
            s.card("More football leagues", "${SportsFollow.leagues().count { it.startsWith(SportsLeagues.DB) }} on, with tables") { s.dismiss(); moreFootball(act, dbIndex, mark) { done() } }
            s.card("Wrestling and boxing", if (SportsFollow.isOn(SportsLeagues.WRESTLING)) "On" else "Off", selected = SportsFollow.isOn(SportsLeagues.WRESTLING)) {
                SportsFollow.setOn(SportsLeagues.WRESTLING, !SportsFollow.isOn(SportsLeagues.WRESTLING)); mark(); s.dismiss(); menu()
            }
            s.card("Hide scores", if (Prefs.hideScores) "On: times and teams only" else "Off", selected = Prefs.hideScores) { Prefs.hideScores = !Prefs.hideScores; mark(); s.dismiss(); menu() }
            s.show()
        }
        menu()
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

    /** The Follow menu from Settings: the saved league summaries are read first (off the main thread), so their teams can be listed. */
    fun fromSettings(act: Activity) {
        Http.background {
            SportsFollow.toLoad().filter { SportsLeagues.isEspn(it) }.forEach { SportsData.cached(it) }
            Http.post { show(act, emptyList(), { k -> if (k.startsWith(SportsLeagues.DB)) emptyList() else SportsData.inMemory(k)?.teams.orEmpty() }, { k -> SportsLeagues.find(k)?.name ?: k }) { } }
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
