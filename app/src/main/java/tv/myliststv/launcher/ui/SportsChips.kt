package tv.myliststv.launcher.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import tv.myliststv.launcher.data.ImageLoader

/** A sport in the Follow page's list: its picture and name, and how many things in it are followed. A league as a card: logo, name, and a line under it. */
object SportsFollowViews {
    fun sportRow(c: Context, label: String, count: Int, selected: Boolean, wide: Boolean, run: () -> Unit): View {
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(c, 16), Ui.dp(c, 9), Ui.dp(c, 12), Ui.dp(c, 9))
            background = Ui.pillBg(c); isFocusable = true; isClickable = true; isSelected = selected
            setOnClickListener { run() }
        }
        row.addView(Ui.text(c, label, 14f, Ui.TEXT, true, 1), if (wide) LinearLayout.LayoutParams(0, -2, 1f) else Ui.wrap())
        if (count > 0) row.addView(Ui.text(c, count.toString(), 12f, Ui.BG, true, 1).apply { gravity = Gravity.CENTER; setPadding(Ui.dp(c, 8), Ui.dp(c, 2), Ui.dp(c, 8), Ui.dp(c, 2)); background = Ui.rounded(c, Ui.TEXT, Ui.R_PILL) }, Ui.wrap().apply { leftMargin = Ui.dp(c, 10) })
        return row
    }

    fun leagueCard(c: Context, name: String, logo: String?, sub: String, selected: Boolean, run: () -> Unit): View {
        val card = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(c, 12), Ui.dp(c, 10), Ui.dp(c, 18), Ui.dp(c, 10))
            background = Ui.rounded(c, Ui.FILL, Ui.R_CARD, if (selected) Ui.TEXT else Ui.CLEAR); foreground = Ui.focusBg(c, Ui.R_CARD, Ui.CLEAR)
            isFocusable = true; isClickable = true; isSelected = selected
            setOnClickListener { run() }
        }
        if (!logo.isNullOrEmpty()) card.addView(ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER; ImageLoader.load(this, logo, Ui.dp(c, 40), Ui.dp(c, 40), alpha = true) }, LinearLayout.LayoutParams(Ui.dp(c, 40), Ui.dp(c, 40)).apply { rightMargin = Ui.dp(c, 10) })
        val words = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        words.addView(Ui.text(c, name, 15f, Ui.TEXT, true, 1)); words.addView(Ui.text(c, sub, 12f, Ui.TEXT2, false, 1))
        card.addView(words)
        return card
    }
}

/** A pill like [Ui.button] with a small picture in front of its name (a league's logo). Without a logo it is just the name. */
object SportsChips {
    /** A day in the All events bar: plain text, with a ring around the day that is on. */
    fun dayTab(c: Context, label: String, selected: Boolean, run: () -> Unit): View =
        Ui.text(c, label, 16f, if (selected) Ui.TEXT else Ui.DIM, selected, 1).apply {
            gravity = Gravity.CENTER; setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 16), Ui.dp(c, 8))
            background = if (selected) Ui.rounded(c, Ui.CLEAR, Ui.R_PILL, Ui.TEXT) else null
            foreground = Ui.focusBg(c, Ui.R_PILL, Ui.CLEAR)
            isFocusable = true; isClickable = true; setOnClickListener { run() }
        }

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
