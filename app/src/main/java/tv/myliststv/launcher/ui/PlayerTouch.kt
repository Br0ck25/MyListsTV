package tv.myliststv.launcher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View

/**
 * The player on a touch screen: a tap shows or hides the control bar, a double tap at the left or right third of the picture jumps
 * 10 seconds back or ahead, and a finger on the progress bar scrubs to that place. The remote's keys are handled by the player itself.
 */
class PlayerTouch(
    c: Context,
    private val tapped: () -> Unit,
    private val jump: (Long) -> Unit,
) {
    /** True while a finger is on the progress bar, so the bar is not moved by the clock under it. */
    var scrubbing = false
        private set

    private val detector = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean { tapped(); return true }
        override fun onDoubleTap(e: MotionEvent): Boolean {
            val w = width.coerceAtLeast(1)
            when { e.x < w / 3f -> jump(-STEP_MS); e.x > w * 2 / 3f -> jump(STEP_MS); else -> tapped() }
            return true
        }
    })
    private var width = 0

    /** Taps and double taps on the picture. */
    @SuppressLint("ClickableViewAccessibility")
    fun onPicture(v: View) = v.setOnTouchListener { view, e -> width = view.width; detector.onTouchEvent(e) }

    /** A finger on [hit] (a tall strip around the progress bar): [moved] gets the place as 0..1 while it drags, [done] when it lets go. */
    @SuppressLint("ClickableViewAccessibility")
    fun onBar(hit: View, moved: (Float) -> Unit, done: (Float) -> Unit) = hit.setOnTouchListener { view, e ->
        val f = (e.x / view.width.coerceAtLeast(1)).coerceIn(0f, 1f)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { scrubbing = true; view.parent.requestDisallowInterceptTouchEvent(true); moved(f) }
            MotionEvent.ACTION_MOVE -> moved(f)
            MotionEvent.ACTION_UP -> { scrubbing = false; done(f) }
            MotionEvent.ACTION_CANCEL -> scrubbing = false
        }
        true
    }

    companion object {
        private const val STEP_MS = 10_000L

        /** [row] (a panel row that the remote adjusts with Left and Right) with a minus and a plus button beside it for a finger. The buttons stay out of the remote's focus. */
        fun withSteppers(c: Context, row: View, minus: () -> Unit, plus: () -> Unit): View = Ui.hbox(c, 6).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(row, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
            fun step(t: String, run: () -> Unit) = addView(Ui.button(c, t, false, run).apply { isFocusable = false }, android.widget.LinearLayout.LayoutParams(Ui.dp(c, 44), Ui.dp(c, 40)))
            step("−", minus); step("+", plus)
        }
    }
}
