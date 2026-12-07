package tv.myliststv.launcher.ui

import android.content.Context
import android.graphics.Rect
import android.view.View
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import tv.myliststv.launcher.data.Prefs

/**
 * The one way a page lays cards out in a grid (Search, Library, Apps), so every page has the same card size, spacing and edges as the
 * rows on Home. The columns are as many whole cards as fit; the cards are spread evenly over the whole width, the first at the same left edge
 * as a row on Home and the last at the matching edge on the right.
 */
object CardGrid {
    private const val MARGIN = 12   // the space around each card, in the same units as Cards.kt (6 on every side)
    private const val EDGE = 42     // the space at each side of the screen, the same as the rows on Home, so the first card lines up with them
    private fun edge(c: android.content.Context) = Phone.edge(c, EDGE)

    /**
     * An upright phone shows every grid 3 posters across (2 wide cards, 1 game card), the cards sized to fill the width with the same space at each side and
     * between them, whatever the card size setting is. 0 elsewhere, where the size setting decides how many fit.
     */
    fun phoneCols(c: Context, bw: Int) = if (Phone.portrait(c)) (if (bw >= 220) 1 else if (bw >= 200) 2 else 3) else 0

    /** The width in pixels of one card in such a grid, or 0 when the grid is not one. */
    fun cardWidth(c: Context, bw: Int): Int {
        val n = phoneCols(c, bw)
        return if (n == 0) 0 else ((c.resources.displayMetrics.widthPixels - Ui.dp(c, edge(c) * 2)) / n - Ui.dp(c, MARGIN)).coerceAtLeast(Ui.dp(c, 60))
    }

    /** Sizes the cards of [a] for a grid of [bw]-wide cards (see [cardWidth]). */
    fun fit(a: CardAdapter, c: Context, bw: Int): CardAdapter { a.fitW = cardWidth(c, bw); return a }

    /**
     * Puts [a] in [grid] with the cards made wider so they fill the row: with the columns that fit at the normal size, the leftover width goes into the cards
     * and not into big gaps between them. Done once the grid has its width. (A phone grid is already sized to fill.)
     */
    fun stretch(grid: RecyclerView, a: CardAdapter, c: Context, bw: Int) {
        if (phoneCols(c, bw) > 0) { a.fitW = cardWidth(c, bw); grid.adapter = a; return }
        grid.post {
            val usable = grid.width - grid.paddingLeft - grid.paddingRight
            if (usable > 0) {
                val cols = (usable / cell(c, bw) + 0.02f).toInt().coerceAtLeast(1)
                a.fitW = (usable / cols - Ui.dp(c, MARGIN)).coerceAtLeast(Ui.dp(c, 60))
            }
            grid.adapter = a
        }
    }

    private fun cell(c: Context, bw: Int) = Ui.dp(c, bw) * Prefs.cardScale + Ui.dp(c, MARGIN)

    /** How many cards of base width [bw] (Cards.kt: 118 poster, 208 wide or app) fit across, at the chosen card size. */
    fun columns(c: Context, bw: Int): Int =
        ((c.resources.displayMetrics.widthPixels - Ui.dp(c, edge(c) * 2)) / cell(c, bw) + 0.02f).toInt().coerceAtLeast(1)

    /**
     * A grid that works out its own columns on every layout from the width it really has, so a page beside the side menu (or any width) never
     * packs in more cards than fit. The leftover width is shared as equal gaps between the columns, so the cards use the whole width.
     */
    private class FitLayout(c: Context, private val bw: Int) : GridLayoutManager(c, 1) {
        var gap = 0f
        /** False for a grid that sits whole inside a page that scrolls: it must not take a vertical drag (a finger on a card) from the page. */
        var scrolls = true
        override fun canScrollVertically() = scrolls && super.canScrollVertically()
        private var rv: RecyclerView? = null
        override fun onAttachedToWindow(view: RecyclerView) { super.onAttachedToWindow(view); rv = view }
        override fun onLayoutChildren(recycler: RecyclerView.Recycler, state: RecyclerView.State) {
            val phoneFit = cardWidth(ctx, bw)
            val fitted = if (phoneFit > 0) phoneFit else (rv?.adapter as? CardAdapter)?.fitW ?: 0   // a stretched grid (see [stretch]) has a width of its own
            val outer = if (fitted > 0) fitted + Ui.dp(ctx, MARGIN).toFloat() else cell(ctx, bw)
            val usable = width - paddingLeft - paddingRight
            if (usable > 0) {
                val cols = if (phoneFit > 0) phoneCols(ctx, bw) else (usable / outer + 0.02f).toInt().coerceAtLeast(1)
                gap = if (cols > 1) (usable - cols * outer) / (cols - 1) else 0f
                if (spanCount != cols) spanCount = cols
            }
            super.onLayoutChildren(recycler, state)
        }
        private val ctx = c
    }

    private class Spread : RecyclerView.ItemDecoration() {
        override fun getItemOffsets(out: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
            val lm = parent.layoutManager as? FitLayout ?: return
            val col = (view.layoutParams as? GridLayoutManager.LayoutParams)?.spanIndex ?: 0
            out.left = if (lm.spanCount > 1) (col * lm.gap / lm.spanCount).toInt() else 0
        }
    }

    /**
     * Puts [rv] in a grid of [bw]-wide cards with [top] and [bottom] space (in the same units as [Ui.dp]), spread over the whole width
     * between the same edges as a row on Home.
     */
    /** Makes [rv] (set up with [apply]) a grid that never scrolls itself, for one inside a ScrollView: a drag that starts on a card then scrolls the page. */
    /** A grid for inside a page's ScrollView: as tall as all its cards (a ScrollView hands down its own height as the limit, which would cut the grid to one screen). */
    class Flat(c: Context) : RecyclerView(c) {
        override fun onMeasure(widthSpec: Int, heightSpec: Int) = super.onMeasure(widthSpec, View.MeasureSpec.makeMeasureSpec(Int.MAX_VALUE shr 4, View.MeasureSpec.AT_MOST))
    }

    fun flat(rv: RecyclerView) { (rv.layoutManager as? FitLayout)?.scrolls = false; rv.isNestedScrollingEnabled = false; rv.overScrollMode = View.OVER_SCROLL_NEVER }

    fun apply(rv: RecyclerView, c: Context, bw: Int, top: Int = 6, bottom: Int = 24) {
        rv.layoutManager = FitLayout(c, bw)
        rv.clipToPadding = false; rv.itemAnimator = null
        rv.addItemDecoration(Spread())
        rv.setPadding(Ui.dp(c, edge(c)), Ui.dp(c, top), Ui.dp(c, edge(c)), Ui.dp(c, bottom))
    }
}
