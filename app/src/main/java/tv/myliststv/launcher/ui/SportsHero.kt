package tv.myliststv.launcher.ui

import android.app.Activity
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import tv.myliststv.launcher.data.GameState
import tv.myliststv.launcher.data.ImageLoader
import tv.myliststv.launcher.data.Prefs
import tv.myliststv.launcher.data.SportsFollow
import tv.myliststv.launcher.data.SportsFormat
import tv.myliststv.launcher.data.SportsGame
import tv.myliststv.launcher.data.SportsLeagues
import tv.myliststv.launcher.data.SportsTeam

/**
 * The big card at the top of My Sports: the game that is on now (or the next one), the away team's colour on the left and the home team's on the right,
 * each with its logo and name, and under them the league, the time, where and on what network. Left and right on the remote, or a swipe on a touch
 * screen, go through the others (up to 8); OK opens the game, holding OK opens its menu.
 */
class SportsHero(private val act: Activity, private val open: (SportsGame) -> Unit, private val menu: (SportsGame) -> Unit) {
    val view = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
    private val card = FrameLayout(act)
    private val left = View(act)
    private val right = View(act)
    private val tag = Ui.text(act, "", 12f, Ui.TEXT, true, 1)
    private val awayLogo = ImageView(act).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private val homeLogo = ImageView(act).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private val awayName = Ui.text(act, "", 30f, Ui.TEXT, true, 1)
    private val homeName = Ui.text(act, "", 30f, Ui.TEXT, true, 1).apply { gravity = Gravity.END }
    private val middle = Ui.text(act, "AT", 13f, Ui.TEXT, true, 1)
    private val info = Ui.text(act, "", 14f, Ui.TEXT, false, 1)
    private val count = Ui.text(act, "", 12f, Ui.DIM, false, 1)
    private var games: List<SportsGame> = emptyList()
    private var at = 0

    init {
        val c = act
        card.isFocusable = true; card.isClickable = true; card.clipToOutline = true
        card.background = Ui.rounded(c, Ui.CARD, Ui.R_PANEL); card.foreground = Ui.focusBg(c, Ui.R_PANEL, Ui.CLEAR)
        val halves = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        halves.addView(left, LinearLayout.LayoutParams(0, -1, 1f)); halves.addView(right, LinearLayout.LayoutParams(0, -1, 1f))
        card.addView(halves, FrameLayout.LayoutParams(-1, -1))

        val pad = Ui.dp(c, 20)
        tag.setPadding(Ui.dp(c, 10), Ui.dp(c, 4), Ui.dp(c, 10), Ui.dp(c, 4)); tag.background = Ui.rounded(c, Ui.SCRIM_SLATE, Ui.R_PILL)
        card.addView(tag, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(pad, Ui.dp(c, 12), 0, 0) })

        middle.setPadding(Ui.dp(c, 12), Ui.dp(c, 6), Ui.dp(c, 12), Ui.dp(c, 6)); middle.background = Ui.rounded(c, Ui.SCRIM_SLATE, Ui.R_PILL)
        if (!Phone.portrait(c)) {
            val awayBox = Ui.hbox(c, 12).apply { gravity = Gravity.CENTER_VERTICAL }
            awayBox.addView(awayLogo, LinearLayout.LayoutParams(Ui.dp(c, 64), Ui.dp(c, 64))); awayBox.addView(awayName)
            card.addView(awayBox, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL or Gravity.START).apply { leftMargin = pad })
            val homeBox = Ui.hbox(c, 12).apply { gravity = Gravity.CENTER_VERTICAL }
            homeBox.addView(homeName); homeBox.addView(homeLogo, LinearLayout.LayoutParams(Ui.dp(c, 64), Ui.dp(c, 64)))
            card.addView(homeBox, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL or Gravity.END).apply { rightMargin = pad })
            card.addView(middle, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            card.addView(info, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(pad, 0, 0, Ui.dp(c, 12)) })
            card.addView(count, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, pad, Ui.dp(c, 12)) })
        } else {
            // An upright phone: the two teams side by side on one line (logo over name, the name shrinks to fit), "AT" between them.
            fun col(logo: ImageView, name: TextView) = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(Ui.dp(c, 6), 0, Ui.dp(c, 6), 0)
                name.gravity = Gravity.CENTER
                androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(name, 12, 22, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                addView(logo, LinearLayout.LayoutParams(Ui.dp(c, 56), Ui.dp(c, 56))); addView(name, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(c, 6) })
            }
            val cols = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
            cols.addView(col(awayLogo, awayName), LinearLayout.LayoutParams(0, -2, 1f)); cols.addView(col(homeLogo, homeName), LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(cols, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { setMargins(pad / 2, Ui.dp(c, 52), pad / 2, 0) })
            card.addView(middle, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = Ui.dp(c, 67) })
            info.maxLines = 2
            card.addView(info, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(pad, 0, pad, Ui.dp(c, 30)) })
            card.addView(count, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, pad, Ui.dp(c, 10)) })
        }

        card.setOnClickListener { games.getOrNull(at)?.let(open) }
        card.setOnLongClickListener { games.getOrNull(at)?.let(menu); true }
        card.setOnKeyListener { _, code, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN || games.size < 2) false
            else when (code) { KeyEvent.KEYCODE_DPAD_LEFT -> { go(-1); true }; KeyEvent.KEYCODE_DPAD_RIGHT -> { go(1); true }; else -> false }
        }
        // Touch: swipe the card left or right to go through the others (no arrows).
        var downX = 0f; var downY = 0f
        val slop = android.view.ViewConfiguration.get(c).scaledTouchSlop
        card.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { downX = ev.x; downY = ev.y; false }
                android.view.MotionEvent.ACTION_MOVE -> { if (Math.abs(ev.x - downX) > slop && Math.abs(ev.x - downX) > Math.abs(ev.y - downY)) v.parent?.requestDisallowInterceptTouchEvent(true); false }
                android.view.MotionEvent.ACTION_UP -> {
                    val dx = ev.x - downX; val dy = ev.y - downY
                    val dragged = Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy)
                    // A drag is a swipe, never a tap: the touch is used up here so the card does not open.
                    if (dragged) { if (games.size > 1 && Math.abs(dx) >= Ui.dp(c, 40)) go(if (dx < 0) 1 else -1); v.isPressed = false }
                    dragged
                }
                else -> false
            }
        }
        view.addView(card, LinearLayout.LayoutParams(-1, Ui.dp(c, if (Phone.portrait(c)) 220 else 150)))
        view.visibility = View.GONE
    }

    private fun colorOf(g: SportsGame, t: SportsTeam) = if (t.color != 0) t.color else tv.myliststv.launcher.data.SportsTeamBook.colorOf(g.league, t.id)

    private fun go(d: Int) { if (games.isEmpty()) return; at = (at + d + games.size) % games.size; draw() }

    private fun team(name: TextView, logo: ImageView, t: SportsTeam?, g: SportsGame, hide: Boolean) {
        val star = if (t != null && SportsFollow.isTeam(g.league, t.id)) " ★" else ""
        val score = if (t != null && g.state == GameState.LIVE && !hide && !t.score.isNullOrEmpty()) "  ${t.score}" else ""
        name.text = (t?.name ?: "") + star + score
        if (t?.logo.isNullOrEmpty()) logo.setImageDrawable(null) else ImageLoader.load(logo, t!!.logo, Ui.dp(act, 64), Ui.dp(act, 64), alpha = true)
        logo.visibility = if (t == null) View.GONE else View.VISIBLE
    }

    private fun draw() {
        val g = games.getOrNull(at) ?: return
        val now = System.currentTimeMillis(); val tz = java.util.TimeZone.getDefault(); val hide = Prefs.hideScores
        val time = { ms: Long -> android.text.format.DateFormat.getTimeFormat(act).format(java.util.Date(ms)) }
        left.background = Ui.halfBand(g.away?.let { colorOf(g, it) } ?: 0, true); right.background = Ui.halfBand(g.home?.let { colorOf(g, it) } ?: 0, false)
        team(awayName, awayLogo, g.away, g, hide); team(homeName, homeLogo, g.home, g, hide)
        if (g.home == null || g.away == null) { awayName.text = g.title; middle.visibility = View.GONE } else middle.visibility = View.VISIBLE
        middle.text = if (g.league.startsWith(SportsLeagues.DB)) "V" else "AT"
        val followed = listOfNotNull(g.home, g.away).firstOrNull { SportsFollow.isTeam(g.league, it.id) }
        tag.text = when { g.state == GameState.LIVE -> "LIVE NOW"; followed != null -> "NEXT FOR ${followed.name.uppercase()}"; else -> "UP NEXT" }
        info.text = listOfNotNull(SportsLeagues.find(g.league)?.name ?: g.leagueName, SportsFormat.stateText(g, now, tz, time).takeIf { g.state != GameState.LIVE }, g.venue, SportsFormat.networks(g).takeIf { it.isNotEmpty() }).joinToString("  ·  ")
        count.text = if (games.size > 1) "${at + 1} of ${games.size}" + (if (act.packageManager.hasSystemFeature("android.software.leanback")) "   ◀ ▶" else "") else ""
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
