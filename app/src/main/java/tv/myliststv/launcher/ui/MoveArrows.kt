package tv.myliststv.launcher.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.TextView

/**
 * The Up and Down arrows beside anything that can be put in a different order (Home rows, pages, addons, followed teams). Each is a button of its own: OK or a tap
 * moves the row one place, and the caller redraws the list and puts the focus back on the same arrow of the same row, so a run of presses keeps moving it and the
 * row can be watched going. At the top Up, and at the bottom Down, are dimmed and do nothing.
 */
object MoveArrows {
    fun one(c: Context, up: Boolean, enabled: Boolean, move: () -> Unit): TextView =
        Ui.text(c, if (up) "▲" else "▼", 16f, Ui.TEXT, true).apply {
            gravity = Gravity.CENTER; isFocusable = true; isClickable = true
            background = Ui.pillBg(c, Ui.FILL, Ui.FOCUS_FILL); alpha = if (enabled) 1f else 0.3f
            contentDescription = if (up) "Move up" else "Move down"
            setOnClickListener { if (enabled) move() }
        }

    /** The pair, Up then Down, each 44 dp wide. */
    fun pair(c: Context, canUp: Boolean, canDown: Boolean, move: (Int) -> Unit): Pair<View, View> = one(c, true, canUp) { move(-1) } to one(c, false, canDown) { move(1) }
}
