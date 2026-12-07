package tv.myliststv.launcher.screens

import android.app.Activity
import tv.myliststv.launcher.R
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import tv.myliststv.launcher.data.*
import tv.myliststv.launcher.ui.*

/**
 * Multiview: two or four live channels on screen at once, each in a pane. The pane in focus has the sound, the others are muted; the arrow keys move between panes.
 * OK on a pane opens its menu: choose a channel (the live games of the viewer's teams come first, each on the channel that has it, then every channel with a search box),
 * watch it full screen, take it out, or change between two and four panes. Back leaves. What is in the panes is kept while the app is open ([SportsMultiview]).
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class MultiviewActivity : Activity() {
    private inner class Pane(val index: Int) {
        val frame = FrameLayout(this@MultiviewActivity)
        val view = PlayerView(this@MultiviewActivity)
        val label = Ui.text(this@MultiviewActivity, "", 14f, Ui.TEXT, true, 1)
        val note = Ui.text(this@MultiviewActivity, "", 15f, Ui.DIM, true).apply { gravity = Gravity.CENTER }
        var player: ExoPlayer? = null
        var channel: LiveTv.Channel? = null

        init {
            val c = this@MultiviewActivity
            frame.isFocusable = true; frame.isClickable = true; frame.clipToOutline = true
            frame.background = Ui.rounded(c, Ui.CARD, Ui.R_CARD); frame.foreground = Ui.focusBg(c, Ui.R_CARD, Ui.CLEAR)
            view.useController = false; view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT; view.setShutterBackgroundColor(Ui.CARD)
            frame.addView(view, FrameLayout.LayoutParams(-1, -1))
            label.setPadding(Ui.dp(c, 10), Ui.dp(c, 4), Ui.dp(c, 10), Ui.dp(c, 4)); label.background = Ui.rounded(c, Ui.SCRIM_SLATE, Ui.R_PILL)
            frame.addView(label, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(Ui.dp(c, 10), Ui.dp(c, 10), 0, 0) })
            frame.addView(note, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            frame.setOnClickListener { menu(index) }
            frame.setOnFocusChangeListener { _, has -> if (has) { SportsMultiview.audible = index; sound() } }
            label.visibility = View.GONE
        }

        fun load(ch: LiveTv.Channel?) {
            val c = this@MultiviewActivity
            release(); channel = ch
            if (ch == null) { note.text = "OK to choose a channel"; note.visibility = View.VISIBLE; label.visibility = View.GONE; return }
            label.text = ch.number.toString() + "  " + ch.name; label.visibility = View.VISIBLE
            note.text = "Loading…"; note.visibility = View.VISIBLE
            val p = ExoPlayer.Builder(c, PlayerEngine.renderers(c)).setLoadControl(PlayerEngine.liveLoadControl(pane = true)).build()
            // Every pane would ask for the sound: none does, the one in focus is just not muted
            p.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), false)
            p.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_READY) note.visibility = View.GONE else if (state == Player.STATE_BUFFERING) { note.text = "Loading…"; note.visibility = View.VISIBLE } }
                override fun onPlayerError(error: PlaybackException) { note.text = "This channel will not play"; note.visibility = View.VISIBLE }
            })
            val headers = ch.userAgent?.let { mapOf("User-Agent" to it) } ?: emptyMap()
            p.setMediaSource(PlayerEngine.mediaSourceFactory(c, headers).createMediaSource(MediaItem.fromUri(ch.url)))
            view.player = p; player = p; p.prepare(); p.playWhenReady = true
            p.volume = if (SportsMultiview.audible == index) 1f else 0f
        }

        fun release() { view.player = null; player?.release(); player = null }
    }

    private val panes = ArrayList<Pane>()
    private val grid by lazy { Ui.vbox(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val root = FrameLayout(c).apply { setBackgroundColor(Ui.BG) }
        val gap = Ui.dp(c, 6)
        grid.setPadding(gap, gap, gap, gap)
        root.addView(grid, FrameLayout.LayoutParams(-1, -1))
        if (Phone.isPhone(c)) Phone.edgeToEdge(this)
        // A phone has no Back key in the picture: an arrow at the top left leaves Multiview.
        val back = if (Phone.isPhone(c)) Ui.iconButton(c, R.drawable.ic_back, "Back") { finish() }.apply { background = Ui.rounded(c, Ui.SCRIM_SLATE, Ui.R_PILL) }.also { root.addView(it, FrameLayout.LayoutParams(Ui.dp(c, 44), Ui.dp(c, 44), Gravity.TOP or Gravity.START).apply { setMargins(Ui.dp(c, 10), Ui.dp(c, 10), 0, 0) }) } else null
        setContentView(root)
        if (Phone.isPhone(c)) Phone.fitBars(root, listOf(grid), listOf(grid))
        if (back != null) androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(back) { v, insets -> (v.layoutParams as FrameLayout.LayoutParams).topMargin = Ui.dp(c, 10) + insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()).top; v.requestLayout(); insets }
        if (!LiveTv.configured) { layoutPanes(); panes.forEach { it.note.text = "Add a playlist in Live TV settings" }; return }
        if (LiveTv.channels.isEmpty()) LiveTv.load(this, false, {}) { _, _ -> Http.post { if (!isFinishing) layoutPanes() } } else layoutPanes()
    }

    private fun channelOf(key: String?) = key?.let { k -> LiveTv.channels.firstOrNull { it.key == k } }

    /** Builds the panes for the layout: two side by side (one above the other on an upright phone), or four in a square. */
    private fun layoutPanes() {
        val c = this
        panes.forEach { it.release() }; panes.clear(); grid.removeAllViews()
        val n = SportsMultiview.count
        repeat(n) { panes += Pane(it) }
        val gap = Ui.dp(c, 6)
        fun cell(p: Pane) = LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(gap / 2, gap / 2, gap / 2, gap / 2) }
        if (n == 2 && Phone.portrait(c)) {
            panes.forEach { grid.addView(it.frame, LinearLayout.LayoutParams(-1, 0, 1f).apply { setMargins(0, gap / 2, 0, gap / 2) }) }
        } else if (n == 2) {
            val row = Ui.hbox(c); panes.forEach { row.addView(it.frame, cell(it)) }; grid.addView(row, LinearLayout.LayoutParams(-1, -1))
        } else {
            panes.chunked(2).forEach { two -> val row = Ui.hbox(c); two.forEach { row.addView(it.frame, cell(it)) }; grid.addView(row, LinearLayout.LayoutParams(-1, 0, 1f)) }
        }
        panes.forEach { it.load(channelOf(SportsMultiview.keys[it.index])) }
        if (SportsMultiview.audible >= n) SportsMultiview.audible = 0
        panes[SportsMultiview.audible].frame.requestFocus()
        sound()
    }

    private fun sound() { panes.forEach { it.player?.volume = if (it.index == SportsMultiview.audible) 1f else 0f } }

    private fun menu(i: Int) {
        val p = panes.getOrNull(i) ?: return
        val items = ArrayList<Pair<String, () -> Unit>>()
        items += "Choose a channel…" to { choose(i) }
        p.channel?.let { ch ->
            items += "Full screen" to { LiveTv.queue = listOf(ch); startActivity(Intent(this, LivePlayerActivity::class.java).putExtra("key", ch.key)) }
            items += "Take it out" to { SportsMultiview.clear(i); p.load(null) }
        }
        if (SportsMultiview.most() > 2) items += (if (SportsMultiview.count == 2) "Four panes" else "Two panes") to { SportsMultiview.toggleLayout(); layoutPanes() }
        items += "Close Multiview" to { finish() }
        Sheet.menu(this, "Pane ${i + 1}", p.channel?.name, items)
    }

    /** The live games of the viewer's teams (each on the channel that is sure to have it), then every channel with a search box. */
    private fun choose(i: Int) {
        val s = Sheet(this, "Choose a channel", "Live games first, or type part of a channel's name.")
        var q = ""
        val games = ArrayList<Pair<SportsGame, LiveTv.Channel>>()
        fun use(ch: LiveTv.Channel) { s.dismiss(); SportsMultiview.set(i, ch.key); panes.getOrNull(i)?.load(ch); sound() }
        fun fill() {
            s.clearFrom(1)
            if (q.isBlank() && games.isNotEmpty()) {
                s.label("LIVE GAMES")
                games.forEach { (g, ch) -> s.card(SportsAlerts.title(g), "${ch.number}  ${ch.name}", "LIVE") { use(ch) } }
                s.label("ALL CHANNELS")
            }
            val all = LiveTv.channels.filter { q.isBlank() || it.name.contains(q.trim(), true) || it.number.toString() == q.trim() }.take(40)
            if (all.isEmpty()) s.text("No channel matches.")
            all.forEach { ch -> s.card("${ch.number}  ${ch.name}", ch.group.takeIf { it.isNotEmpty() }) { use(ch) } }
        }
        val field = s.field("Search channels", "") { v -> q = v; fill() }
        field.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
            override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
            override fun afterTextChanged(e: android.text.Editable?) { q = e?.toString().orEmpty(); fill() }
        })
        fill(); s.show()
        Http.background {
            val now = System.currentTimeMillis()
            val live = SportsFollow.scope().take(8).flatMap { l -> try { SportsEspn.scoreboard(l).orEmpty() } catch (_: Exception) { emptyList() } }.filter { it.state == GameState.LIVE }.distinctBy { it.id }
            val found = live.mapNotNull { g -> try { SportsWatch.find(g, LiveTv.channels, { LiveTv.programmes(it) }, SportsWatch.picksFor(g), now).firstOrNull()?.takeIf { it.why != SportsWatch.Why.NETWORK }?.let { g to it.channel } } catch (_: Exception) { null } }.take(12)
            Http.post { if (found.isNotEmpty() && s.dialog.isShowing) { games += found; fill() } }
        }
    }

    override fun onStart() { super.onStart(); panes.forEach { it.player?.playWhenReady = true } }
    override fun onStop() { super.onStop(); panes.forEach { it.player?.pause() } }
    override fun onDestroy() { panes.forEach { it.release() }; super.onDestroy() }
}
