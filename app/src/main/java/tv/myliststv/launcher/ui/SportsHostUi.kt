package tv.myliststv.launcher.ui

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import tv.myliststv.launcher.data.*
import tv.myliststv.launcher.screens.LivePlayerActivity
import tv.myliststv.launcher.screens.SportsGameActivity

/**
 * Sports, wherever the viewer is in the app: while the app is in front, every 20 seconds it looks at the games of the followed teams ([SportsAlerts.check]).
 * A team that scores (or a game that ends) slides a score card in from the right for seven seconds; a game about to start (one the viewer asked to be reminded of,
 * or a followed team's when that is on) opens a small panel: watch it on the channel that has it, open the game, or dismiss. Nothing is kept: the cards and the
 * panel are drawn on top of the page that is open, and the reminder also goes in the bell.
 */
object SportsHostUi {
    private const val EVERY_MS = 20_000L
    private const val CARD_MS = 7_000L
    private val handler = Handler(Looper.getMainLooper())
    private var started = 0
    private var top: Activity? = null
    private var running = false
    private val cards = ArrayDeque<SportsAlerts.Alert>()
    /** A game about to start, the channel that has it, and whether that is sure (the guide or the viewer's pick says so, not only the network's name). */
    private class Notice(val due: SportsAlerts.Due, val channel: LiveTv.Channel?, val sure: Boolean)
    private val notices = ArrayDeque<Notice>()
    private val armed = HashMap<String, Any>()
    private var card: View? = null
    private var cardOn: Activity? = null
    private var panel: Sheet? = null

    /** True while one of the app's screens is in front (then the panel here shows the reminders, not a notification). */
    fun inFront() = started > 0

    fun install(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityStarted(a: Activity) { started++; if (!running) { running = true; handler.postDelayed(loop, 5_000L) } }
            override fun onActivityResumed(a: Activity) { top = a; pump() }
            override fun onActivityPaused(a: Activity) { if (top === a) top = null; if (cardOn === a) dropCard() }
            override fun onActivityStopped(a: Activity) { started-- }
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
    }

    /** Checks while a screen is in front; with none, it stops (the next screen to start starts it again). */
    private val loop = object : Runnable { override fun run() { if (started > 0) { look(); handler.postDelayed(this, EVERY_MS) } else running = false } }

    private fun look() {
        Http.background {
            val r = try { SportsAlerts.check(System.currentTimeMillis()) { SportsEspn.scoreboard(it) } } catch (_: Exception) { return@background }
            if (r.alerts.isEmpty() && r.due.isEmpty()) return@background
            val now = System.currentTimeMillis()
            val withChannel = r.due.map { d ->
                val m = d.game?.takeIf { LiveTv.channels.isNotEmpty() }?.let { g -> try { SportsWatch.find(g, LiveTv.channels, { LiveTv.programmes(it) }, SportsWatch.picksFor(g), now).firstOrNull() } catch (_: Exception) { null } }
                Notice(d, m?.channel, m != null && m.why != SportsWatch.Why.NETWORK)
            }
            Http.post {
                notices += withChannel; withChannel.forEach { bell(it.due, now) }
                // A score card waits the viewer's own delay, and is left out when it is the game they are watching in the live player (then only other games show).
                if (r.alerts.isNotEmpty()) handler.postDelayed({
                    Http.background {
                        val keep = r.alerts.filter { !(Prefs.sportsHideWatched && watchingGame(it.game)) }
                        Http.post { cards += keep; pump() }
                    }
                }, Prefs.sportsCardDelay * 1000L)
                pump()
            }
        }
    }

    /** Is the live player showing a channel that is sure to have this game (not just one that carries the network)? */
    private fun watchingGame(g: SportsGame): Boolean {
        val key = LiveTv.watching ?: return false
        return try { SportsWatch.find(g, LiveTv.channels, { LiveTv.programmes(it) }, SportsWatch.picksFor(g), System.currentTimeMillis()).any { it.channel.key == key && it.why != SportsWatch.Why.NETWORK } } catch (_: Exception) { false }
    }

    private fun bell(d: SportsAlerts.Due, now: Long) {
        val fmt = java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault())
        Alerts.add(Alerts.Item("sports:${d.gameId}", d.gameId, "sports", d.title, if (d.start > now) "Starts at ${fmt.format(d.start)}" else "Has started"))
    }

    // ---- What is on screen

    private fun pump() {
        val act = top ?: return
        if (panel == null) notices.removeFirstOrNull()?.let { openPanel(act, it) }
        if (card == null && !Prefs.hideScores) cards.removeFirstOrNull()?.let { showCard(act, it) }
    }

    private fun dropCard() { val v = card ?: return; (v.parent as? android.view.ViewGroup)?.removeView(v); card = null; cardOn = null; handler.removeCallbacksAndMessages(v) }

    private fun showCard(act: Activity, a: SportsAlerts.Alert) {
        val v = scoreCard(act, a)
        val decor = act.window.decorView as? FrameLayout ?: return
        // On a phone the top of the screen holds the status bar and the page's own buttons, so the card sits below them.
        val phone = Phone.isPhone(act)
        val bar = act.resources.getIdentifier("status_bar_height", "dimen", "android").let { if (it > 0) act.resources.getDimensionPixelSize(it) else 0 }
        decor.addView(v, FrameLayout.LayoutParams(Ui.dp(act, if (phone) 250 else 270), -2, Gravity.TOP or Gravity.END).apply { topMargin = if (phone) bar + Ui.dp(act, 72) else Ui.dp(act, 24); rightMargin = Ui.dp(act, if (phone) 12 else 24) })
        card = v; cardOn = act
        v.visibility = View.INVISIBLE
        v.post { v.translationX = (v.width + Ui.dp(act, 30)).toFloat(); v.visibility = View.VISIBLE; v.animate().translationX(0f).setDuration(260).start() }
        v.setOnClickListener { dropCard(); open(act, a.game); pump() }
        handler.postAtTime({
            v.animate().translationX((v.width + Ui.dp(act, 30)).toFloat()).setDuration(220).withEndAction { if (card === v) dropCard(); pump() }.start()
        }, v, android.os.SystemClock.uptimeMillis() + CARD_MS)
    }

    /** Each team on its colour with its score; the one that scored is bold, the headline over them. */
    private fun scoreCard(c: Activity, a: SportsAlerts.Alert): View {
        val g = a.game
        val box = Ui.vbox(c).apply { background = Ui.rounded(c, Ui.CARD, Ui.R_CARD, Ui.FILL_STRONG); clipToOutline = true; isClickable = true }
        val head = Ui.hbox(c, 8).apply { setPadding(Ui.dp(c, 12), Ui.dp(c, 8), Ui.dp(c, 12), Ui.dp(c, 6)) }
        head.addView(Ui.text(c, a.headline, 12f, Ui.TEXT, true, 1), LinearLayout.LayoutParams(0, -2, 1f))
        if (g.status.isNotBlank() && g.state == GameState.LIVE) head.addView(Ui.text(c, g.status, 12f, Ui.DIM, false, 1))
        box.addView(head)
        listOfNotNull(g.away, g.home).forEach { t ->
            val col = if (t.color != 0) t.color else SportsTeamBook.colorOf(g.league, t.id)
            val row = Ui.hbox(c, 8).apply { setPadding(Ui.dp(c, 12), Ui.dp(c, 6), Ui.dp(c, 12), Ui.dp(c, 6)); background = Ui.teamBand(c, col, 0) }
            row.addView(ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER; if (!t.logo.isNullOrEmpty()) ImageLoader.load(this, t.logo, Ui.dp(c, 22), Ui.dp(c, 22), alpha = true) }, LinearLayout.LayoutParams(Ui.dp(c, 22), Ui.dp(c, 22)))
            row.addView(Ui.text(c, t.name, 15f, Ui.TEXT, t.id == a.team?.id, 1), LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(Ui.text(c, t.score.orEmpty(), 16f, Ui.TEXT, true, 1))
            box.addView(row)
        }
        return box
    }

    private fun open(act: Activity, g: SportsGame) {
        if (g.home != null && g.away != null) act.startActivity(Intent(act, SportsGameActivity::class.java).putExtra("game", g.json().toString()))
    }

    // ---- The reminder

    private fun openPanel(act: Activity, n: Notice) {
        val d = n.due; val ch = n.channel
        val now = System.currentTimeMillis(); val mins = ((d.start - now) / 60_000L).toInt()
        val heading = when { mins <= 0 -> "Starting now"; mins == 1 -> "Starting in a minute"; else -> "Starting in $mins minutes" }
        val s = Sheet(act, heading, d.title + (d.game?.leagueName?.takeIf { it.isNotEmpty() }?.let { "  ·  $it" } ?: ""))
        var first: View? = null
        val switching = Prefs.sportsSwitch && n.sure && ch != null
        if (switching) {
            armSwitch(d, ch!!)
            val at = maxOf(d.start - 60_000L, now + 10_000L)
            s.text("Switches to ${ch.name} by itself at " + android.text.format.DateFormat.getTimeFormat(act).format(java.util.Date(at)) + ".")
        }
        if (ch != null) first = s.card("Watch on ${ch.name}", "Starts the channel now") {
            s.dismiss(); LiveTv.queue = listOf(ch); act.startActivity(Intent(act, LivePlayerActivity::class.java).putExtra("key", ch.key))
        }
        if (switching) s.card("Don't switch to it", null) { armed.remove(d.gameId); s.dismiss() }
        d.game?.takeIf { it.home != null && it.away != null }?.let { g -> val v = s.card("Open the game", "Teams, form and where it is on") { s.dismiss(); open(act, g) }; if (first == null) first = v }
        val dismiss = s.card(if (switching) "Close (it still switches)" else "Dismiss", null) { s.dismiss() }
        s.onDismiss { if (panel === s) panel = null; handler.postDelayed({ pump() }, 400) }
        panel = s; s.show(); (first ?: dismiss).requestFocus()
        handler.postDelayed({ if (panel === s && s.dialog.isShowing) s.dismiss() }, 120_000L)
    }

    // ---- Switching by itself: a minute before the start (at least ten seconds from now), ten seconds' warning, then the channel

    private fun armSwitch(d: SportsAlerts.Due, ch: LiveTv.Channel) {
        val now = System.currentTimeMillis(); val at = maxOf(d.start - 60_000L, now + 10_000L)
        val token = Any(); armed[d.gameId] = token
        handler.postAtTime({ if (armed[d.gameId] === token) countdown(d, ch) }, token, android.os.SystemClock.uptimeMillis() + (at - 10_000L - now).coerceAtLeast(0L))
    }

    private fun countdown(d: SportsAlerts.Due, ch: LiveTv.Channel) {
        val act = top ?: run { armed.remove(d.gameId); return }
        panel?.dismiss()
        var left = 10
        val s = Sheet(act, "Switching in 10", d.title + "  \u2192  " + ch.name)
        val token = armed[d.gameId] ?: return
        fun go() { armed.remove(d.gameId); s.dismiss(); LiveTv.queue = listOf(ch); act.startActivity(Intent(act, LivePlayerActivity::class.java).putExtra("key", ch.key)) }
        val now = s.card("Switch now", null) { go() }
        s.card("Cancel", null) { armed.remove(d.gameId); s.dismiss() }
        s.onDismiss { armed.remove(d.gameId) }
        s.show(); now.requestFocus()
        val tick = object : Runnable {
            override fun run() {
                if (armed[d.gameId] !== token || !s.dialog.isShowing) return
                left--; if (left <= 0) go() else { s.setTitle("Switching in $left"); handler.postDelayed(this, 1000L) }
            }
        }
        handler.postDelayed(tick, 1000L)
    }
}
