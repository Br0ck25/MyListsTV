package tv.myliststv.launcher.screens

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.GestureDetector
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import tv.myliststv.launcher.R
import tv.myliststv.launcher.data.*
import tv.myliststv.launcher.ui.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A live channel full screen. Up and Down (or a swipe on a phone) change channel, the number keys jump to a channel number, OK shows what is on
 * (hold it to star the channel), and Left opens the channel list. The channels are those the Live TV page was showing.
 */
class LivePlayerActivity : Activity() {
    private lateinit var player: ExoPlayer
    private lateinit var root: FrameLayout
    private lateinit var banner: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var chNum: TextView
    private lateinit var chName: TextView
    private lateinit var nowTitle: TextView
    private lateinit var nowTime: TextView
    private lateinit var nextTitle: TextView
    private lateinit var status: TextView
    private lateinit var typed: TextView
    private lateinit var star: TextView
    private lateinit var panel: FrameLayout
    private lateinit var panelList: RecyclerView
    private val handler = Handler(Looper.getMainLooper())
    private val hm = SimpleDateFormat("h:mm a", Locale.getDefault())
    private val phone by lazy { Phone.isPhone(this) }

    private var queue: List<LiveTv.Channel> = emptyList()
    private var index = 0
    private var digits = ""
    private var retries = 0
    private var inPip = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        queue = LiveTv.queue.ifEmpty { LiveTv.channels }
        val key = intent.getStringExtra("key")
        index = queue.indexOfFirst { it.key == key }
        if (queue.isEmpty() || index < 0) { finish(); return }
        if (phone) Phone.edgeToEdge(this)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildUi()
        buildPlayer()
        tune(index)
    }

    private fun buildUi() {
        val c = this
        root = FrameLayout(c).apply { setBackgroundColor(Ui.BG) }
        val view = PlayerView(c).apply { useController = false; resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT; setShutterBackgroundColor(Ui.BG) }
        root.addView(view, FrameLayout.LayoutParams(-1, -1))
        playerView = view

        status = Ui.text(c, "", 20f, Ui.TEXT, true).apply { gravity = Gravity.CENTER; visibility = View.GONE }
        root.addView(status, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        typed = Ui.text(c, "", 34f, Ui.TEXT, true).apply { visibility = View.GONE; setPadding(Ui.dp(c, 16), Ui.dp(c, 6), Ui.dp(c, 16), Ui.dp(c, 6)); background = Ui.rounded(c, Ui.SCRIM_SLATE, Ui.R_CARD) }
        root.addView(typed, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { topMargin = Ui.dp(c, 30); rightMargin = Ui.dp(c, 30) })

        // What is on, at the bottom.
        banner = Ui.vbox(c).apply {
            background = Ui.scrimShade(); visibility = View.GONE
            setPadding(Ui.dp(c, if (phone) 16 else 40), Ui.dp(c, 36), Ui.dp(c, if (phone) 16 else 40), Ui.dp(c, 24))
        }
        val head = Ui.hbox(c, 12).apply { gravity = Gravity.CENTER_VERTICAL }
        chNum = Ui.text(c, "", 30f, Ui.ACCENT, true, 1); chName = Ui.text(c, "", 24f, Ui.TEXT, true, 1)
        head.addView(chNum); head.addView(chName, LinearLayout.LayoutParams(0, -2, 1f))
        banner.addView(head)
        nowTitle = Ui.text(c, "", 20f, Ui.TEXT, false, 1); nowTime = Ui.text(c, "", 14f, Ui.DIM, false, 1); nextTitle = Ui.text(c, "", 14f, Ui.DIM, false, 1)
        banner.addView(nowTitle, Ui.wrap().apply { topMargin = Ui.dp(c, 4) }); banner.addView(nowTime); banner.addView(nextTitle, Ui.wrap().apply { topMargin = Ui.dp(c, 2) })
        if (phone) {
            val row = Ui.hbox(c, 14).apply { gravity = Gravity.CENTER }
            row.addView(Ui.iconButton(c, R.drawable.ic_next, "Previous channel") { step(-1) }.apply { rotation = 180f }, LinearLayout.LayoutParams(Ui.dp(c, 48), Ui.dp(c, 48)))
            row.addView(Ui.iconButton(c, R.drawable.ic_episodes, "Channels") { openPanel() }, LinearLayout.LayoutParams(Ui.dp(c, 48), Ui.dp(c, 48)))
            row.addView(Ui.iconButton(c, R.drawable.ic_next, "Next channel") { step(1) }, LinearLayout.LayoutParams(Ui.dp(c, 48), Ui.dp(c, 48)))
            banner.addView(row, Ui.matchWrap().apply { topMargin = Ui.dp(c, 12) })
        }
        root.addView(banner, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        // The back arrow and the star, at the top (phone).
        topBar = Ui.hbox(c, 8).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(c, 12), Ui.dp(c, 12), Ui.dp(c, 12), 0); visibility = View.GONE }
        topBar.addView(Ui.iconButton(c, R.drawable.ic_back, "Back") { finish() }, LinearLayout.LayoutParams(Ui.dp(c, 44), Ui.dp(c, 44)))
        topBar.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
        star = Ui.button(c, "☆") { toggleFavourite() }
        topBar.addView(star)
        if (phone) root.addView(topBar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        // The channel list, from the left.
        panel = FrameLayout(c).apply { background = android.graphics.drawable.ColorDrawable(Ui.GLASS); visibility = View.GONE }
        panelList = RecyclerView(c).apply {
            layoutManager = LinearLayoutManager(c); itemAnimator = null; clipToPadding = false
            setPadding(Ui.dp(c, 10), Ui.dp(c, 12), Ui.dp(c, 10), Ui.dp(c, 12))
            adapter = PanelAdapter()
        }
        panel.addView(panelList, FrameLayout.LayoutParams(-1, -1))
        root.addView(panel, FrameLayout.LayoutParams(Ui.dp(c, if (phone) 300 else 340), -1, Gravity.START))

        if (phone) {
            val taps = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent) = true
                override fun onSingleTapConfirmed(e: MotionEvent): Boolean { if (panel.visibility == View.VISIBLE) closePanel() else toggleBanner(); return true }
                override fun onFling(a: MotionEvent?, b: MotionEvent, vx: Float, vy: Float): Boolean {
                    if (a == null || Math.abs(vy) < Math.abs(vx) || Math.abs(b.y - a.y) < Ui.dp(c, 60)) return false
                    step(if (vy < 0) 1 else -1); return true
                }
            })
            @Suppress("ClickableViewAccessibility")
            playerView.setOnTouchListener { _, e -> taps.onTouchEvent(e) }
            Phone.fitBars(root, listOf(topBar), listOf(banner))
        }
        setContentView(root)
        if (!phone) root.requestFocus()
    }

    private lateinit var playerView: PlayerView

    private fun buildPlayer() {
        player = ExoPlayer.Builder(this, PlayerEngine.renderers(this)).setLoadControl(PlayerEngine.loadControl()).build()
        player.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        player.setHandleAudioBecomingNoisy(true)
        playerView.player = player
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_BUFFERING -> handler.postDelayed(showLoading, 700)
                    Player.STATE_READY -> { handler.removeCallbacks(showLoading); retries = 0; setStatus(null) }
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                handler.removeCallbacks(showLoading)
                if (retries < 2) { retries++; setStatus("Trying again…"); handler.postDelayed({ player.prepare() }, 2500) }
                else setStatus("This channel will not play. Try another.")
            }
        })
    }

    private val showLoading = Runnable { setStatus("Loading…") }
    private fun setStatus(t: String?) { status.text = t ?: ""; status.visibility = if (t == null) View.GONE else View.VISIBLE }

    // ---- Changing channel

    private fun tune(i: Int) {
        index = ((i % queue.size) + queue.size) % queue.size
        val ch = queue[index]
        Prefs.liveLast = ch.key
        retries = 0; setStatus("Loading…")
        val headers = ch.userAgent?.let { mapOf("User-Agent" to it) } ?: emptyMap()
        player.setMediaSource(PlayerEngine.mediaSourceFactory(this, headers).createMediaSource(MediaItem.fromUri(ch.url)))
        player.prepare(); player.playWhenReady = true
        showBanner()
    }

    private fun step(by: Int) { tune(index + by) }

    private fun toggleFavourite() {
        val ch = queue[index]
        val on = LiveTv.toggleFavourite(ch)
        Pop.toast(this, if (on) "Added to favorites" else "Removed from favorites")
        star.text = if (on) "★" else "☆"
    }

    // ---- What is on

    private val hideBanner = Runnable { banner.visibility = View.GONE; topBar.visibility = View.GONE }

    private fun showBanner() {
        val ch = queue[index]; val now = LiveTv.now(ch); val next = LiveTv.next(ch)
        chNum.text = ch.number.toString(); chName.text = ch.name
        nowTitle.text = now?.title ?: ""; nowTitle.visibility = if (now == null) View.GONE else View.VISIBLE
        nowTime.text = if (now != null) "${hm.format(Date(now.start))} — ${hm.format(Date(now.stop))}" else ""; nowTime.visibility = if (now == null) View.GONE else View.VISIBLE
        nextTitle.text = if (next != null) "Next: ${next.title}  ${hm.format(Date(next.start))}" else ""; nextTitle.visibility = if (next == null) View.GONE else View.VISIBLE
        star.text = if (LiveTv.isFavourite(ch)) "★" else "☆"
        banner.visibility = View.VISIBLE; if (phone) topBar.visibility = View.VISIBLE
        handler.removeCallbacks(hideBanner); handler.postDelayed(hideBanner, 5000)
    }

    private fun toggleBanner() { if (banner.visibility == View.VISIBLE) hideBanner.run() else showBanner() }

    // ---- The channel list

    private fun openPanel() {
        panel.visibility = View.VISIBLE
        handler.removeCallbacks(hideBanner); banner.visibility = View.GONE; topBar.visibility = View.GONE
        panelList.scrollToPosition(index)
        panelList.post { (panelList.findViewHolderForAdapterPosition(index)?.itemView ?: panelList.getChildAt(0))?.requestFocus() }
    }

    private fun closePanel() { panel.visibility = View.GONE; root.requestFocus(); showBanner() }

    private inner class PanelAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val c = parent.context
            val row = Ui.vbox(c).apply {
                setPadding(Ui.dp(c, 12), Ui.dp(c, 8), Ui.dp(c, 12), Ui.dp(c, 8)); Ui.rowStyle(c, this, fill = Ui.CLEAR); isFocusable = true; isClickable = true
                layoutParams = RecyclerView.LayoutParams(-1, -2).apply { topMargin = Ui.dp(c, 2); bottomMargin = Ui.dp(c, 2) }
            }
            row.addView(Ui.text(c, "", 16f, Ui.TEXT, true, 1).apply { id = 1 })
            row.addView(Ui.text(c, "", 13f, Ui.DIM, false, 1).apply { id = 2 })
            return object : RecyclerView.ViewHolder(row) {}
        }
        override fun getItemCount() = queue.size
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            val ch = queue[position]
            h.itemView.findViewById<TextView>(1).text = "${ch.number}  ${ch.name}"
            h.itemView.findViewById<TextView>(2).text = LiveTv.now(ch)?.title ?: ch.group
            h.itemView.setOnClickListener { panel.visibility = View.GONE; root.requestFocus(); tune(position) }
        }
    }

    // ---- Keys

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (panel.visibility == View.VISIBLE) {
            if (e.keyCode == KeyEvent.KEYCODE_BACK && e.action == KeyEvent.ACTION_UP) { closePanel(); return true }
            if (e.keyCode == KeyEvent.KEYCODE_BACK) return true
            return super.dispatchKeyEvent(e)
        }
        if (e.action == KeyEvent.ACTION_DOWN) {
            val k = e.keyCode
            when {
                k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_CHANNEL_UP -> { step(if (k == KeyEvent.KEYCODE_CHANNEL_UP) 1 else -1); return true }
                k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_CHANNEL_DOWN -> { step(if (k == KeyEvent.KEYCODE_CHANNEL_DOWN) -1 else 1); return true }
                k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_MENU -> { openPanel(); return true }
                k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER -> { if (e.repeatCount == 0) e.startTracking(); return true }
                k in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> { typeDigit(k - KeyEvent.KEYCODE_0); return true }
                k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { player.playWhenReady = !player.playWhenReady; return true }
            }
        } else if (e.action == KeyEvent.ACTION_UP && (e.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || e.keyCode == KeyEvent.KEYCODE_ENTER) && !e.isCanceled) {
            toggleBanner(); return true
        }
        return super.dispatchKeyEvent(e)
    }

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) { toggleFavourite(); showBanner(); return true }
        return super.onKeyLongPress(keyCode, event)
    }

    /** Number keys: the digits show at the top right, and a moment after the last one the player goes to that channel number. */
    private fun typeDigit(d: Int) {
        digits = (digits + d).takeLast(4)
        typed.text = digits; typed.visibility = View.VISIBLE
        handler.removeCallbacks(goNumber); handler.postDelayed(goNumber, 1600)
    }
    private val goNumber = Runnable {
        val n = digits.toIntOrNull(); digits = ""; typed.visibility = View.GONE
        val i = queue.indexOfFirst { it.number == n }
        if (i >= 0) tune(i) else Pop.toast(this, "No channel $n", true)
    }

    // ---- Picture in picture (a phone keeps playing in a small window)

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!phone || android.os.Build.VERSION.SDK_INT < 26 || !player.playWhenReady) return
        try { enterPictureInPictureMode(android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(16, 9)).build()) } catch (_: Exception) { }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        if (isInPictureInPictureMode) { banner.visibility = View.GONE; topBar.visibility = View.GONE; panel.visibility = View.GONE; status.visibility = View.GONE }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && phone) Phone.immersive(this)
    }

    override fun onStop() {
        super.onStop()
        if (!inPip) player.pause()
    }

    override fun onStart() { super.onStart(); if (::player.isInitialized) player.playWhenReady = true }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (::player.isInitialized) player.release()
        super.onDestroy()
    }
}
