package tv.myliststv.launcher.ui

import android.app.Activity
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import tv.myliststv.launcher.data.Prefs
import tv.myliststv.launcher.data.SportsGame

/**
 * The big card at the top of Sports Home: the game that is on now (or the next one). Left and right on the remote, or the arrows on a touch screen,
 * go through the others (up to 8); OK opens the game, holding OK opens its menu.
 */
class SportsHero(private val act: Activity, private val open: (SportsGame) -> Unit, private val menu: (SportsGame) -> Unit) {
    val view = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
    private val card = FrameLayout(act)
    private val face = GameFace(act)
    private val count = Ui.text(act, "", 12f, Ui.DIM, false, 1)
    private var games: List<SportsGame> = emptyList()
    private var at = 0

    init {
        card.isFocusable = true; card.isClickable = true
        card.background = Ui.rounded(act, Ui.BG, Ui.R_CARD, Ui.FILL_STRONG); card.foreground = Ui.focusBg(act, Ui.R_CARD, Ui.CLEAR)
        face.root.setPadding(Ui.dp(act, 20), Ui.dp(act, 14), Ui.dp(act, 20), Ui.dp(act, 14))
        card.addView(face.root, FrameLayout.LayoutParams(-1, -2).apply { gravity = Gravity.CENTER_VERTICAL })
        card.setOnClickListener { games.getOrNull(at)?.let(open) }
        card.setOnLongClickListener { games.getOrNull(at)?.let(menu); true }
        card.setOnKeyListener { _, code, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN || games.size < 2) false
            else when (code) { KeyEvent.KEYCODE_DPAD_LEFT -> { go(-1); true }; KeyEvent.KEYCODE_DPAD_RIGHT -> { go(1); true }; else -> false }
        }
        val bar = Ui.hbox(act, 12).apply { gravity = Gravity.CENTER_VERTICAL }
        // Touch only: with a remote, left and right on the card do this, so the arrows are not a stop on the way down.
        fun arrow(label: String, d: Int) = Ui.button(act, label) { go(d) }.also { it.isFocusable = false }
        bar.addView(arrow("‹", -1)); bar.addView(count); bar.addView(arrow("›", 1))
        view.addView(card, Ui.matchWrap())
        view.addView(bar, Ui.matchWrap().apply { topMargin = Ui.dp(act, 4) })
        view.visibility = View.GONE
    }

    private fun go(d: Int) { if (games.isEmpty()) return; at = (at + d + games.size) % games.size; draw() }

    private fun draw() {
        val g = games.getOrNull(at) ?: return
        face.bind(g, Prefs.hideScores)
        count.text = "${at + 1} of ${games.size}"
    }

    /** Sets the games; the one on show stays when it is still there. */
    fun set(list: List<SportsGame>) {
        val keep = games.getOrNull(at)?.id
        games = list; at = list.indexOfFirst { it.id == keep }.coerceAtLeast(0)
        view.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        draw()
    }

    val shown get() = view.visibility == View.VISIBLE
    fun focus() = card.requestFocus()
}
