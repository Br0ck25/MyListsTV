package tv.myliststv.launcher.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/**
 * A phone held upright. The screens are drawn for a wide picture, so when the screen is taller than it is wide the pages go in a bar
 * along the bottom edge and the wide parts (the hero text, the side margins) shrink. A TV is never upright, so none of this reaches it.
 */
object Phone {
    fun portrait(c: Context) = c.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT

    /** A side margin: [v] design units, but only 16 on an upright phone so everything lines up with the page's own title. */
    fun edge(c: Context, v: Int) = if (portrait(c)) v - 32 else v

    /** The bar along the bottom edge that holds the pages. */
    fun bar(c: Context): LinearLayout = Ui.hbox(c).apply {
        background = ColorDrawable(Ui.GLASS); setPadding(Ui.dp(c, 4), Ui.dp(c, 2), Ui.dp(c, 4), Ui.dp(c, 2))
    }

    /** A page button of that bar: its picture over its name, all of them the same width. */
    fun styleTab(c: Context, v: TextView, icon: Int) {
        val d = c.getDrawable(icon)!!.mutate(); val s = Ui.dp(c, 24); d.setBounds(0, 0, s, s)
        v.setCompoundDrawables(null, d, null, null); v.compoundDrawablePadding = Ui.dp(c, 2)
        v.gravity = Gravity.CENTER; v.maxLines = 1; Ui.size(v, 11f)
        v.setPadding(Ui.dp(c, 2), Ui.dp(c, 6), Ui.dp(c, 2), Ui.dp(c, 6))
        v.layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
    }
}
