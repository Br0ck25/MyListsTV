package tv.myliststv.launcher.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.app.Activity
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.widget.LinearLayout
import android.widget.TextView

/**
 * A phone held upright. The screens are drawn for a wide picture, so when the screen is taller than it is wide the pages go in a bar
 * along the bottom edge and the wide parts (the hero text, the side margins) shrink. A TV is never upright, so none of this reaches it.
 */
object Phone {
    fun portrait(c: Context) = c.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT

    /** A phone or tablet, as opposed to a TV box: no TV user interface and no Leanback feature. */
    fun isPhone(c: Context) = (c.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) != Configuration.UI_MODE_TYPE_TELEVISION &&
        !c.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)

    /** The page draws behind the status bar at the top and the navigation bar at the bottom (see [fitBars] for keeping the controls clear of them). Call before setContentView. */
    fun edgeToEdge(a: Activity) {
        val w = a.window
        WindowCompat.setDecorFitsSystemWindows(w, false)
        w.statusBarColor = Ui.CLEAR; w.navigationBarColor = Ui.CLEAR
        if (android.os.Build.VERSION.SDK_INT >= 29) w.isNavigationBarContrastEnforced = false
        if (android.os.Build.VERSION.SDK_INT >= 28) w.attributes = w.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
    }

    /**
     * Keeps controls clear of the bars the page now draws behind: [top] views get the status bar's height added to their top padding, [bottom] views the navigation bar's
     * height to their bottom padding. [also] hears the two heights for anything placed by margin instead.
     */
    fun fitBars(root: View, top: List<View>, bottom: List<View>, also: ((Int, Int) -> Unit)? = null) {
        var t = 0; var b = 0
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, ins ->
            val i = ins.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            top.forEach { it.setPadding(it.paddingLeft, it.paddingTop + i.top - t, it.paddingRight, it.paddingBottom) }
            bottom.forEach { it.setPadding(it.paddingLeft, it.paddingTop, it.paddingRight, it.paddingBottom + i.bottom - b) }
            t = i.top; b = i.bottom
            also?.invoke(i.top, i.bottom)
            ins
        }
        root.requestApplyInsets()
    }

    /** The player: the picture takes the whole screen and both bars hide (a swipe from the edge brings them back for a moment). */
    fun immersive(a: Activity) {
        val c = WindowCompat.getInsetsController(a.window, a.window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
    }

    /** A side margin: [v] design units, but only 16 on an upright phone so everything lines up with the page's own title. */
    fun edge(c: Context, v: Int) = if (portrait(c)) v - 32 else v

    /** The bar along the bottom edge that holds the pages. */
    fun bar(c: Context): LinearLayout = Ui.hbox(c).apply {
        // A rounded bar floating over the page, not a strip glued to the edge.
        background = Ui.rounded(c, Ui.ELEVATED, Ui.R_PILL, Ui.FILL); setPadding(Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6))
        elevation = Ui.dpf(c, 10f)
    }

    /** A page button of that bar: its picture over its name, all of them the same width. */
    fun styleTab(c: Context, v: TextView, icon: Int) {
        val d = c.getDrawable(icon)!!.mutate(); val s = Ui.dp(c, 26); d.setBounds(0, 0, s, s)
        v.setCompoundDrawables(null, d, null, null); v.compoundDrawablePadding = Ui.dp(c, 3)
        v.gravity = Gravity.CENTER; v.maxLines = 1; Ui.size(v, 11f)
        v.setPadding(Ui.dp(c, 2), Ui.dp(c, 8), Ui.dp(c, 2), Ui.dp(c, 8))
        // The open page sits on a soft pill; the others are just dim.
        v.background = android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_selected), Ui.rounded(c, Ui.FILL_STRONG, Ui.R_PILL))
            addState(intArrayOf(), Ui.pillBg(c, Ui.CLEAR))
        }
        v.layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
    }
}
