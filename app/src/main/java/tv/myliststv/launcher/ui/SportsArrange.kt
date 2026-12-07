package tv.myliststv.launcher.ui

import android.app.Activity
import android.view.View
import kotlin.math.abs
import tv.myliststv.launcher.data.*

/**
 * "Arrange" on My Sports: the order of the rows for the teams, names and leagues that are followed. Each row has Up and Down arrows that keep the focus on the row
 * as it moves; OK on a row offers Stop following. The order is kept per profile ([Prefs.sportsOrder]), so it goes with the backup.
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

    /**
     * [changed] runs when the list is closed after a change. Each row has Up and Down arrows; pressing one moves the row and the focus stays on that arrow, so
     * the row can be watched going and moved again. OK on the row itself offers Stop following.
     */
    fun show(act: Activity, nameOf: (String) -> String, changed: () -> Unit) {
        val s = Sheet(act, "Arrange My Sports", "Use the arrows (on a phone, hold a row and drag it) to move a row. The top row comes first on My Sports. OK on a row to stop following it.")
        var touched = false
        s.onDismiss { if (touched) changed() }
        fun fill(focusRow: Int = -1, up: Boolean = true) {
            s.clear()
            val order = ordered()
            val arrows = ArrayList<Pair<View, View>>()
            val rows = HashSet<View>()
            order.forEachIndexed { i, k ->
                val (name, sub) = label(k, nameOf)
                val row = s.card("${i + 1}. $name", sub) {
                    Sheet.menu(act, name, sub, listOf("Stop following" to {
                        when (k.substringBefore(':')) {
                            "t" -> k.split(':', limit = 3).let { p -> SportsFollow.toggleTeam(p[1], p[2], name) }
                            "w" -> SportsFollow.toggleWord(k.removePrefix("w:"))
                            else -> SportsFollow.setOn(k.removePrefix("l:"), false)
                        }
                        touched = true
                        if (ordered().isEmpty()) s.dismiss() else fill(i.coerceAtMost(ordered().size - 1))
                    }))
                } as android.widget.LinearLayout
                if (Phone.isPhone(act)) {
                    row.addView(DragReorder.grip(act), android.widget.LinearLayout.LayoutParams(-2, -2).apply { leftMargin = Ui.dp(act, 10) })
                    rows += row
                    DragReorder.attach(row.parent as android.widget.LinearLayout, row, { it in rows }) { from, to ->
                        var o = order; var at = from; val d = if (to > from) 1 else -1
                        repeat(abs(to - from)) { o = SportsRows.move(o, at, d); at += d }
                        Prefs.sportsOrder = o; touched = true; fill()
                    }
                    return@forEachIndexed
                }
                val pair = MoveArrows.pair(act, i > 0, i < order.size - 1) { d ->
                    Prefs.sportsOrder = SportsRows.move(order, i, d); touched = true
                    fill((i + d).coerceIn(0, order.size - 1), d < 0)
                }
                arrows += pair
                row.addView(pair.first, android.widget.LinearLayout.LayoutParams(Ui.dp(act, 44), Ui.dp(act, 40)).apply { leftMargin = Ui.dp(act, 10) })
                row.addView(pair.second, android.widget.LinearLayout.LayoutParams(Ui.dp(act, 44), Ui.dp(act, 40)).apply { leftMargin = Ui.dp(act, 6) })
            }
            s.card("Done") { s.dismiss() }
            if (focusRow >= 0) arrows.getOrNull(focusRow)?.let { (if (up) it.first else it.second).requestFocus() }
        }
        fill(); s.show(); s.focusAt(0)
    }
}
