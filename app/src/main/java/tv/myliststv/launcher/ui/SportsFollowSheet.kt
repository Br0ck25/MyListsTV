package tv.myliststv.launcher.ui

import android.app.Activity
import tv.myliststv.launcher.data.*

/**
 * "Showing N leagues" on All events: every league in one list, a heading for each sport, wrestling and boxing last. OK ticks or unticks, the list stays
 * open, and Done closes it (and [changed] runs when something was changed). Following teams is on its own page ([tv.myliststv.launcher.screens.SportsPickActivity]).
 */
object SportsFollowSheet {
    private class Item(val key: String, val name: String, val header: String?)

    fun chooseLeagues(act: Activity, changed: () -> Unit) {
        var dirty = false
        val list = SportsLeagues.groups.flatMap { g -> SportsLeagues.espn.filter { it.group == g } }
        val items = list.mapIndexed { i, l -> Item(l.key, l.name, if (i == 0 || list[i - 1].group != l.group) l.group else null) } + Item(SportsLeagues.WRESTLING, "Wrestling and boxing", "Wrestling and boxing")
        val s = Sheet(act, "Leagues on All events", "Press OK to show or hide a league. Press Done when finished.")
        s.onDismiss { if (dirty) { dirty = false; changed() } }
        var state = items.map { SportsFollow.shows(it.key) }
        fun fill() {
            s.clear()
            s.card("Done") { s.dismiss() }
            items.forEachIndexed { i, it ->
                it.header?.let { h -> s.label(h) }
                s.card(it.name, null, selected = state[i]) {
                    if (!SportsFollow.setShown(it.key, !state[i])) Pop.toast(act, "It stays on while you follow one of its teams") else { dirty = true; state = state.toMutableList().also { x -> x[i] = !x[i] } }
                    val at = s.focusIndex(); fill(); s.focusAt(at)
                }
            }
        }
        fill(); s.show(); s.focusAt(1)
    }
}
