package tv.myliststv.launcher.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import tv.myliststv.launcher.data.ImageLoader

/** A pill like [Ui.button] with a small picture in front of its name (a league's logo). Without a logo it is just the name. */
object SportsChips {
    fun logoPill(c: Context, label: String, logo: String?, selected: Boolean, run: () -> Unit): View {
        val pill = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(c, if (logo.isNullOrEmpty()) 18 else 12), Ui.dp(c, 6), Ui.dp(c, 18), Ui.dp(c, 6))
            background = Ui.pillBg(c); isFocusable = true; isClickable = true; isSelected = selected
            setOnClickListener { run() }
        }
        if (!logo.isNullOrEmpty()) pill.addView(ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER; ImageLoader.load(this, logo, Ui.dp(c, 28), Ui.dp(c, 28), alpha = true) }, LinearLayout.LayoutParams(Ui.dp(c, 28), Ui.dp(c, 28)).apply { rightMargin = Ui.dp(c, 8) })
        pill.addView(Ui.text(c, label, 15f, Ui.TEXT, true, 1))
        return pill
    }
}
