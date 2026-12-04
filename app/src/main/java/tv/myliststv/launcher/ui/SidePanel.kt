package tv.myliststv.launcher.ui

import tv.myliststv.launcher.*

import android.app.Activity
import android.app.Dialog
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import tv.myliststv.launcher.data.Prefs

/**
 * A tall rounded panel on the right edge over a dimmed screen: the bell opens in it (Settings is the same panel, drawn by its own screen).
 * [show] puts the page in; Back closes it.
 */
class SidePanel(private val act: Activity) {
    private val dialog = Dialog(act, R.style.Theme_MyListsTV_Panel)
    private val frame = FrameLayout(act)

    init {
        dialog.window!!.apply {
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND); setDimAmount(0.7f)
            setGravity(Gravity.END or Gravity.TOP)
            setLayout(width(), act.resources.displayMetrics.heightPixels)   // a dialog window only wraps its content unless it is given the height
        }
        frame.background = Ui.rounded(act, Ui.GLASS, Ui.R_DIALOG)
        frame.clipToOutline = true
        val root = FrameLayout(act).apply { setPadding(0, Ui.dp(act, MARGIN), Ui.dp(act, MARGIN), Ui.dp(act, MARGIN)); addView(frame, FrameLayout.LayoutParams(-1, -1)) }
        dialog.setContentView(root)
    }

    /** The panel is as wide as designed but never wider than the screen less a margin on its left (a phone's larger Settings scale would push it off the left edge). */
    private fun width() = minOf(Ui.dp(act, WIDTH + MARGIN), act.resources.displayMetrics.widthPixels - Ui.dp(act, MARGIN))

    fun show(page: View) {
        frame.removeAllViews(); frame.addView(page)
        dialog.show()
        slideIn(frame)
        // The size is set once the dialog is showing: setting it earlier is overridden when the content is attached.
        dialog.window!!.setLayout(width(), act.resources.displayMetrics.heightPixels)
        focusFirst(page)
    }

    fun dismiss() = dialog.dismiss()
    fun onDismiss(run: () -> Unit) = dialog.setOnDismissListener { run() }

    private fun focusables(v: View, out: ArrayList<View> = ArrayList()): ArrayList<View> {
        if (v.isFocusable && v.visibility == View.VISIBLE) out += v
        if (v is ViewGroup) for (i in 0 until v.childCount) focusables(v.getChildAt(i), out)
        return out
    }
    private fun focusFirst(page: View) { page.post { focusables(page).firstOrNull()?.requestFocus() } }

    companion object {
        /** Panel width and the gap around it, in design units. */
        const val WIDTH = 400
        const val MARGIN = 24

        /** Slides a panel in from the right edge of the screen (not in lite mode). Every panel and pop-up opens this way. */
        fun slideIn(v: View) {
            if (Prefs.lite()) return
            v.translationX = Ui.dpf(v.context, (WIDTH + MARGIN).toFloat())
            v.animate().translationX(0f).setDuration(220).start()
        }

        /** A page's padding, so every page lines up. */
        fun page(c: Activity): LinearLayout = Ui.vbox(c).apply { setPadding(Ui.dp(c, 14), Ui.dp(c, 14), Ui.dp(c, 14), Ui.dp(c, 16)) }

        /** The whole screen of an activity that is a drawer (Settings, Arrange): a clear window dimmed over what is behind it, with the panel down the right edge holding [page]. */
        fun drawer(c: Activity, page: View): View {
            val panel = FrameLayout(c).apply { background = Ui.rounded(c, Ui.GLASS, Ui.R_DIALOG); clipToOutline = true; addView(page, FrameLayout.LayoutParams(-1, -1)) }
            slideIn(panel)
            val m = Ui.dp(c, MARGIN)
            return FrameLayout(c).apply { setBackgroundColor(Ui.SCRIM_SLATE); setPadding(0, m, m, m); addView(panel, FrameLayout.LayoutParams(minOf(Ui.dp(c, WIDTH), c.resources.displayMetrics.widthPixels - m - Ui.dp(c, 8)), -1, Gravity.END)) }   // never wider than the screen: a phone's larger Settings scale would push it off the left edge
        }

        /** The top row of a drawer page: a back arrow and the title. OK runs [back]. It has no row number, so a page's own rows can be numbered from 0. */
        fun backRow(c: Activity, title: String, back: () -> Unit): View = Ui.hbox(c, 12).apply {
            tag = -1; isFocusable = true; isClickable = true; background = Ui.menuRowBg(c)
            setPadding(Ui.dp(c, 12), Ui.dp(c, 8), Ui.dp(c, 14), Ui.dp(c, 8))
            addView(Ui.iconTile(c, R.drawable.ic_back, 32))
            addView(Ui.text(c, title, 24f, Ui.TEXT, true, 1), LinearLayout.LayoutParams(0, -2, 1f))
            setOnClickListener { back() }
        }

        /** The title line: an optional icon, the title, and an optional control at the right end. */
        fun header(c: Activity, title: String, icon: Int? = null, end: View? = null): View = Ui.hbox(c, 12).apply {
            setPadding(Ui.dp(c, 12), 0, Ui.dp(c, 12), 0)
            if (icon != null) addView(Ui.iconTile(c, icon, 32))
            addView(Ui.text(c, title, 24f, Ui.TEXT, true, 1), LinearLayout.LayoutParams(0, -2, 1f))
            if (end != null) addView(end)
        }
    }
}
