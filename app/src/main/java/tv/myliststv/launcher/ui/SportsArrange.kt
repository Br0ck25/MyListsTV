package tv.myliststv.launcher.ui

import android.app.Activity
import tv.myliststv.launcher.data.*

/**
 * "Arrange" on My Sports: the order of the rows for the teams, names and leagues that are followed. OK on a row opens Move up, Move down, Move to the
 * top and Stop following; the list comes back where the row went. The order is kept per profile ([Prefs.sportsOrder]), so it goes with the backup.
 */
object SportsArrange {
    /** The keys of everything followed: "t:league:id" a team, "w:name" a name, "l:league" a league. */
    fun keys(): List<String> = SportsFollow.teams().map { "t:${it.league}:${it.id}" } + SportsFollow.words().map { "w:$it" } + SportsFollow.leagues().map { "l:$it" }

    fun ordered(): List<String> = SportsRows.order(keys(), Prefs.sportsOrder)

    private fun label(k: String, nameOf: (String) -> String): Pair<String, String> = when (k.substringBefore(':')) {
        "t" -> { val p = k.split(':', limit = 3); (SportsFollow.teams().firstOrNull { it.league == p[1] && it.id == p[2] }?.name ?: p[2]) to nameOf(p[1]) }
        "w" -> "“${k.removePrefix("w:")}”" to "A name you follow"
        else -> nameOf(k.removePrefix("l:")) to "League"
    }

    /** [changed] runs when the list is closed after a change. */
    fun show(act: Activity, nameOf: (String) -> String, changed: () -> Unit, dirty: Boolean = false, focus: Int = 0) {
        val order = ordered()
        val s = Sheet(act, "Arrange My Sports", "Press OK on a row to move it. The top row comes first on My Sports.")
        var again = false; var touched = dirty
        s.onDismiss { if (!again && touched) changed() }
        order.forEachIndexed { i, k ->
            val (name, sub) = label(k, nameOf)
            s.card("${i + 1}. $name", sub) {
                again = true; s.dismiss()
                fun moved(by: Int) { Prefs.sportsOrder = SportsRows.move(order, i, by); show(act, nameOf, changed, true, (i + by).coerceIn(0, order.size - 1)) }
                Sheet.menu(act, name, sub, listOfNotNull(
                    if (i > 0) "Move up" to { moved(-1) } else null,
                    if (i < order.size - 1) "Move down" to { moved(1) } else null,
                    if (i > 0) "Move to the top" to { moved(-i) } else null,
                    "Stop following" to {
                        when (k.substringBefore(':')) {
                            "t" -> k.split(':', limit = 3).let { p -> SportsFollow.toggleTeam(p[1], p[2], name) }
                            "w" -> SportsFollow.toggleWord(k.removePrefix("w:"))
                            else -> SportsFollow.setOn(k.removePrefix("l:"), false)
                        }
                        if (order.size > 1) show(act, nameOf, changed, true, 0) else changed()
                    }))
            }
        }
        s.card("Done") { s.dismiss() }
        s.show(); s.focusAt(focus)
    }
}
