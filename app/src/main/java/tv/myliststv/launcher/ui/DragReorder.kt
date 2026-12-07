package tv.myliststv.launcher.ui

import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlin.math.abs

/**
 * On a phone, a row that can be put in a different order is held and dragged: hold a row for a moment, it lifts, then slide it up or down and the other rows make
 * room; let go to drop it. [onDrop] gets the row's place among the movable rows before and after. A TV has the arrows of [MoveArrows] instead.
 */
object DragReorder {
    private const val HOLD_MS = 350L

    /** The grip drawn at the end of a row on a phone, to show it can be dragged. */
    fun grip(c: android.content.Context) = Ui.text(c, "≡", 24f, Ui.DIM, true)

    /** Makes [row] (a child of [list]) draggable; [movable] says which siblings it may swap places with. */
    fun attach(list: LinearLayout, row: View, movable: (View) -> Boolean, onDrop: (from: Int, to: Int) -> Unit) {
        val slop = ViewConfiguration.get(row.context).scaledTouchSlop
        val handler = Handler(Looper.getMainLooper())
        var downY = 0f; var lastY = 0f; var dragging = false
        var startTop = 0; var startScroll = 0; var before: List<View> = emptyList()
        var sv: ScrollView? = null
        fun movables() = (0 until list.childCount).map { list.getChildAt(it) }.filter(movable)
        fun scrollNow() = sv?.scrollY ?: 0
        fun desired(): Float {
            val m = movables()
            val lo = m.minOfOrNull { it.top }?.toFloat() ?: 0f
            val hi = (m.maxOfOrNull { it.bottom }?.toFloat() ?: 0f) - row.height
            return (startTop + (lastY - downY) + (scrollNow() - startScroll)).coerceIn(lo, maxOf(lo, hi))
        }
        fun update() {
            val d = desired(); val center = d + row.height / 2f; val i = list.indexOfChild(row)
            if (!list.isLayoutRequested) {
                val prev = list.getChildAt(i - 1); val next = list.getChildAt(i + 1)
                if (prev != null && movable(prev) && center < prev.top + prev.height / 2f) { list.removeViewAt(i - 1); list.addView(prev, i, prev.layoutParams) }
                else if (next != null && movable(next) && center > next.top + next.height / 2f) { list.removeViewAt(i + 1); list.addView(next, i, next.layoutParams) }
            }
            row.translationY = d - row.top
        }
        val pre = ViewTreeObserver.OnPreDrawListener { if (dragging) row.translationY = desired() - row.top; true }
        val edge = Ui.dp(row.context, 90); val speed = Ui.dp(row.context, 10)
        val auto = object : Runnable {
            override fun run() {
                if (!dragging) return
                sv?.let { s ->
                    val loc = IntArray(2); s.getLocationOnScreen(loc)
                    val y = lastY - loc[1]
                    val by = if (y < edge) -speed else if (y > s.height - edge) speed else 0
                    if (by != 0) { s.scrollBy(0, by); update() }
                }
                handler.postDelayed(this, 16)
            }
        }
        val start = Runnable {
            dragging = true; startTop = row.top; before = movables()
            var p = row.parent; while (p != null && sv == null) { if (p is ScrollView) sv = p; p = p.parent }
            startScroll = scrollNow()
            (row.parent as? ViewGroup)?.requestDisallowInterceptTouchEvent(true)
            sv?.requestDisallowInterceptTouchEvent(true)
            row.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            row.translationZ = Ui.dp(row.context, 12).toFloat(); row.scaleX = 1.02f; row.scaleY = 1.02f
            row.viewTreeObserver.addOnPreDrawListener(pre)
            handler.post(auto)
        }
        fun finish(drop: Boolean) {
            handler.removeCallbacks(start); handler.removeCallbacks(auto)
            if (!dragging) return
            dragging = false
            if (row.viewTreeObserver.isAlive) row.viewTreeObserver.removeOnPreDrawListener(pre)
            val from = before.indexOf(row); val to = movables().indexOf(row)
            row.animate().translationY(0f).scaleX(1f).scaleY(1f).setDuration(120).withEndAction {
                row.translationZ = 0f
                if (drop && from >= 0 && to >= 0 && from != to) onDrop(from, to)
            }.start()
        }
        val touch = View.OnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downY = e.rawY; lastY = downY; dragging = false; handler.postDelayed(start, HOLD_MS); false }
                MotionEvent.ACTION_MOVE -> if (dragging) { lastY = e.rawY; update(); true } else { if (abs(e.rawY - downY) > slop) handler.removeCallbacks(start); false }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { val was = dragging; finish(e.actionMasked == MotionEvent.ACTION_UP); was }
                else -> dragging
            }
        }
        fun hook(v: View) { if (v === row || v.isClickable) v.setOnTouchListener(touch); if (v is ViewGroup) for (k in 0 until v.childCount) hook(v.getChildAt(k)) }
        row.isClickable = true   // so the row itself is the one that receives the touch, not the list behind it
        hook(row)
    }
}
