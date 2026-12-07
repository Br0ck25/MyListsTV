package tv.myliststv.launcher.ui

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.media3.ui.PlayerView
import tv.myliststv.launcher.data.*

/**
 * The fine-tuning of the picture for the live player, the same five values as the movie player's Zoom panel (size, width, height, left/right, up/down), in a
 * pop-up. Each change is applied and kept at once, for the channel that is on ([PlayerPrefs.zoom] under a key of its own), so the channel comes back the same way.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
object ZoomSheet {
    /** The key one channel's zoom is kept under. */
    fun key(channelKey: String) = "live:$channelKey"

    /** Draws [playerView] at [z]; the subtitles are kept the right shape. [w] and [h] are the size of the screen it sits in. */
    fun apply(playerView: PlayerView, w: Int, h: Int, z: Zoom) {
        val sx = z.w / 100f; val sy = z.h / 100f; val tx = z.x / 100f * w; val ty = z.y / 100f * h
        playerView.pivotX = w / 2f; playerView.pivotY = h / 2f
        playerView.scaleX = sx; playerView.scaleY = sy; playerView.translationX = tx; playerView.translationY = ty
        playerView.subtitleView?.let { sv ->
            sv.pivotX = w / 2f; sv.pivotY = h / 2f
            sv.scaleX = 1f / sx; sv.scaleY = 1f / sy; sv.translationX = -tx / sx; sv.translationY = -ty / sy
        }
    }

    /** [video] gives the picture's width over height (0 if not known yet), [screen] the screen's; [changed] runs after each change with the new zoom. */
    fun show(act: Activity, channelName: String, key: String, video: () -> Float, screen: () -> Float, changed: (Zoom) -> Unit) {
        var zoom = PlayerPrefs.zoom(key)
        val s = Sheet(act, "Zoom", "$channelName. Minus and plus change a value. It is kept for this channel.")
        val values = ArrayList<TextView>()
        fun signed(v: Int) = if (v > 0) "+$v%" else "$v%"
        fun refresh() {
            val t = listOf("${zoom.overall}%", "${zoom.w}%", "${zoom.h}%", signed(zoom.x), signed(zoom.y))
            values.forEachIndexed { i, v -> v.text = t[i] }
        }
        fun set(z: Zoom) { zoom = z.clamped(); PlayerPrefs.setZoom(key, zoom); changed(zoom); refresh() }
        listOf("Zoom", "Width", "Height", "Position left / right", "Position up / down").forEachIndexed { i, label ->
            val value = Ui.text(act, "", 14f, Ui.TEXT, true).apply { gravity = Gravity.CENTER; background = Ui.rounded(act, Ui.CARD, Ui.R_TILE) }
            values += value
            fun nudge(by: Int) = set(when (i) { 0 -> zoom.zoomedBy(by); 1 -> zoom.copy(w = zoom.w + by); 2 -> zoom.copy(h = zoom.h + by); 3 -> zoom.copy(x = zoom.x + by); else -> zoom.copy(y = zoom.y + by) })
            fun step(t: String, by: Int) = Ui.button(act, t) { nudge(by) }.apply { Ui.size(this, 16f); setPadding(0, 0, 0, 0) }
            val row = Ui.hbox(act, 6).apply { gravity = Gravity.CENTER_VERTICAL }
            row.addView(Ui.text(act, label, 14f, Ui.TEXT, true, 1), LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(step("−", -1), LinearLayout.LayoutParams(Ui.dp(act, 40), Ui.dp(act, 38)))
            row.addView(value, LinearLayout.LayoutParams(Ui.dp(act, 64), Ui.dp(act, 38)))
            row.addView(step("+", 1), LinearLayout.LayoutParams(Ui.dp(act, 40), Ui.dp(act, 38)))
            s.list.addView(row, Ui.matchWrap().apply { topMargin = Ui.dp(act, 8); leftMargin = Ui.dp(act, 12); rightMargin = Ui.dp(act, 12) })
        }
        s.card("Fill the screen", "The same on both sides, so the black bars go.") { set(Zoom.fill(video(), screen())) }
        s.card("Reset all") { set(Zoom()) }
        s.card("Done") { s.dismiss() }
        refresh(); s.show()
        ((s.list.getChildAt(0) as? LinearLayout)?.getChildAt(1) as? View)?.requestFocus()
    }
}
