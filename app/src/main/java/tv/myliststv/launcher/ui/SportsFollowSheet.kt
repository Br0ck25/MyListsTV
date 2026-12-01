package tv.myliststv.launcher.ui

import android.app.Activity
import tv.myliststv.launcher.data.*

/**
 * Picking what the Sports page follows: leagues (in groups), teams (per league), more football leagues (the feed's extras), wrestling and boxing, and
 * Hide scores. Every list is a checklist: OK ticks or unticks, the list stays open, and the page refreshes when it is closed.
 */
object SportsFollowSheet {
    /** [teamsOf] gives the teams known for a league (the ones seen in its recent games, or the extras' full list); [changed] runs when the Follow menu closes after a change. */
    fun show(act: Activity, dbIndex: List<DbLeague>, teamsOf: (String) -> List<SportsTeam>, nameOf: (String) -> String, changed: () -> Unit) {
        var dirty = false
        val mark = { dirty = true }
        fun menu() {
            val s = Sheet(act, "Follow", "Choose what the Sports page shows.")
            s.onDismiss { if (dirty) changed() }
            s.card("Leagues", "${SportsFollow.leagues().count { SportsLeagues.isEspn(it) }} on") { s.dismiss(); leagueGroups(act, mark) { show(act, dbIndex, teamsOf, nameOf, changed) } }
            s.card("Teams", "${SportsFollow.teams().size} followed") { s.dismiss(); teamLeagues(act, teamsOf, nameOf, mark) { show(act, dbIndex, teamsOf, nameOf, changed) } }
            s.card("More football leagues", "${SportsFollow.leagues().count { it.startsWith(SportsLeagues.DB) }} on, with tables") { s.dismiss(); moreFootball(act, dbIndex, mark) { show(act, dbIndex, teamsOf, nameOf, changed) } }
            s.card("Wrestling and boxing", if (SportsFollow.isOn(SportsLeagues.WRESTLING)) "On" else "Off", selected = SportsFollow.isOn(SportsLeagues.WRESTLING)) {
                SportsFollow.setOn(SportsLeagues.WRESTLING, !SportsFollow.isOn(SportsLeagues.WRESTLING)); mark(); s.dismiss(); menu()
            }
            s.card("Hide scores", if (Prefs.hideScores) "On: times and teams only" else "Off", selected = Prefs.hideScores) { Prefs.hideScores = !Prefs.hideScores; mark(); s.dismiss(); menu() }
            s.show()
        }
        menu()
    }

    /** A list of choices that stay open: [items] are (name, line under it, ticked), [toggle] is told which one was pressed. */
    private fun checklist(act: Activity, title: String, note: String?, items: List<Triple<String, String?, Boolean>>, toggle: (Int) -> Unit, back: () -> Unit) {
        val s = Sheet(act, title, note)
        var state = items.map { it.third }
        fun fill() {
            s.clear()
            items.forEachIndexed { i, (name, sub, _) -> s.card(name, sub, selected = state[i]) { toggle(i); state = state.toMutableList().also { it[i] = !it[i] }; val at = s.focusIndex(); fill(); s.focusAt(at) } }
            s.card("Back") { s.dismiss(); back() }
        }
        fill(); s.show(); s.focusAt(0)
    }

    /** The Follow menu from Settings: the saved league summaries are read first (off the main thread), so their teams can be listed. */
    fun fromSettings(act: Activity) {
        Http.background {
            SportsFollow.toLoad().filter { SportsLeagues.isEspn(it) }.forEach { SportsData.cached(it) }
            Http.post { show(act, emptyList(), { k -> if (k.startsWith(SportsLeagues.DB)) emptyList() else SportsData.inMemory(k)?.teams.orEmpty() }, { k -> SportsLeagues.find(k)?.name ?: k }) { } }
        }
    }

    private fun leagueGroups(act: Activity, mark: () -> Unit, back: () -> Unit) {
        val s = Sheet(act, "Leagues", "Pick a sport.")
        SportsLeagues.groups.forEach { g -> s.card(g, "${SportsLeagues.espn.count { it.group == g && SportsFollow.isOn(it.key) }} of ${SportsLeagues.espn.count { it.group == g }} on") { s.dismiss(); leagues(act, g, mark) { leagueGroups(act, mark, back) } } }
        s.card("Back") { s.dismiss(); back() }
        s.show()
    }

    private fun leagues(act: Activity, group: String, mark: () -> Unit, back: () -> Unit) {
        val list = SportsLeagues.espn.filter { it.group == group }
        checklist(act, group, null, list.map { Triple(it.name, null, SportsFollow.isOn(it.key)) }, { i -> SportsFollow.setOn(list[i].key, !SportsFollow.isOn(list[i].key)); mark() }, back)
    }

    private fun teamLeagues(act: Activity, teamsOf: (String) -> List<SportsTeam>, nameOf: (String) -> String, mark: () -> Unit, back: () -> Unit) {
        val s = Sheet(act, "Teams", "Pick a league, then its teams. You can also hold OK on any game to follow its teams.")
        val on = SportsFollow.leagues()
        on.filter { it != SportsLeagues.WRESTLING }.forEach { k -> val n = teamsOf(k).size
            if (n > 0) s.card(nameOf(k), "$n teams, ${SportsFollow.teams().count { it.league == k }} followed") { s.dismiss(); teams(act, k, nameOf(k), teamsOf(k), mark) { teamLeagues(act, teamsOf, nameOf, mark, back) } } }
        if (on.none { teamsOf(it).isNotEmpty() }) s.text("No teams are known yet. They appear here once the page has loaded the leagues you follow.")
        s.card("Back") { s.dismiss(); back() }
        s.show()
    }

    private fun teams(act: Activity, league: String, name: String, all: List<SportsTeam>, mark: () -> Unit, back: () -> Unit) {
        val list = all.sortedBy { it.name }
        checklist(act, name, "Only teams seen in recent games are listed for most leagues.", list.map { Triple(it.name, null, SportsFollow.isTeam(league, it.id)) }, { i -> SportsFollow.toggleTeam(league, list[i].id, list[i].name); mark() }, back)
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
        checklist(act, "More football leagues", "These have league tables.", list.map { Triple(it.name, null, SportsFollow.isOn(SportsLeagues.DB + it.id)) }, { i -> val k = SportsLeagues.DB + list[i].id; SportsFollow.setOn(k, !SportsFollow.isOn(k)); mark() }, back)
    }
}
