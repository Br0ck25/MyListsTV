package tv.myliststv.launcher.screens

import androidx.annotation.OptIn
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
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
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
 * A live channel full screen. Up and Down (or a swipe on a phone) change channel, the number keys jump to a channel number, OK pauses and resumes,
 * Left and Right go back and forward ten seconds (the player keeps a little of what it has played, so a live channel can be paused and rewound, up to
 * about a minute), and holding OK opens a menu (channel list, favorite, back to live). The channels are those the Live TV page was showing.
 * Changing channel keeps the last picture on screen until the new one starts, or says it will not play.
 */
@OptIn(UnstableApi::class)
class LivePlayerActivity : Activity() {
    private val stats = PlayerStats()
    private lateinit var controls: LinearLayout
    private lateinit var fill: View
    private lateinit var track: FrameLayout
    private lateinit var clockText: TextView
    private lateinit var endsText: TextView
    private lateinit var topInfo: LinearLayout
    private lateinit var player: ExoPlayer
    private lateinit var playerView: PlayerView
    private lateinit var root: FrameLayout
    private lateinit var banner: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var chNum: TextView
    private lateinit var chName: TextView
    private lateinit var shiftLabel: TextView
    private lateinit var nowTitle: TextView
    private lateinit var nowTime: TextView
    private lateinit var nextTitle: TextView
    private lateinit var status: TextView
    private lateinit var typed: TextView
    private lateinit var star: TextView
    private lateinit var playBtn: ImageView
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

    /** How far behind live the picture is, in ms: grows while paused and with each rewind, shrinks with each forward. (A stream that tells its own live offset is asked instead.) */
    private var shiftMs = 0L
    private var pausedAt = 0L
    /** The most the player is asked to keep behind live: the back buffer is this long (see [PlayerEngine.liveLoadControl]). */
    private val maxShiftMs = PlayerEngine.liveBackMs - 5_000L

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
        // The last picture stays while the next channel starts (or fails), instead of going black.
        playerView = PlayerView(c).apply { useController = false; resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT; setShutterBackgroundColor(Ui.BG); setKeepContentOnPlayerReset(true) }
        root.addView(playerView, FrameLayout.LayoutParams(-1, -1))

        status = Ui.text(c, "", 20f, Ui.TEXT, true).apply { gravity = Gravity.CENTER; visibility = View.GONE; setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 16), Ui.dp(c, 8)); background = Ui.rounded(c, Ui.SCRIM_SLATE, Ui.R_CARD) }
        root.addView(status, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        typed = Ui.text(c, "", 34f, Ui.TEXT, true).apply { visibility = View.GONE; setPadding(Ui.dp(c, 16), Ui.dp(c, 6), Ui.dp(c, 16), Ui.dp(c, 6)); background = Ui.rounded(c, Ui.SCRIM_SLATE, Ui.R_CARD) }
        root.addView(typed, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { topMargin = Ui.dp(c, 30); rightMargin = Ui.dp(c, 30) })

        // What is on, at the bottom: the movie player's bar (title, a progress line for the show, the round play button and one icon for each job), without what a live channel cannot do.
        banner = Ui.vbox(c).apply {
            background = Ui.scrimBottom(); visibility = View.GONE
            setPadding(Ui.dp(c, if (phone) 16 else 48), Ui.dp(c, 60), Ui.dp(c, if (phone) 16 else 48), Ui.dp(c, 24))
        }
        val head = Ui.hbox(c, 12).apply { gravity = Gravity.CENTER_VERTICAL }
        chNum = Ui.text(c, "", 30f, Ui.ACCENT, true, 1); chName = Ui.text(c, "", 24f, Ui.TEXT, true, 1)
        shiftLabel = Ui.text(c, "", 15f, Ui.TEXT, true, 1).apply { setPadding(Ui.dp(c, 12), Ui.dp(c, 4), Ui.dp(c, 12), Ui.dp(c, 4)); background = Ui.rounded(c, Ui.BRAND_FILL, Ui.R_PILL) }
        head.addView(chNum); head.addView(chName, LinearLayout.LayoutParams(0, -2, 1f)); head.addView(shiftLabel)
        banner.addView(head)
        nowTitle = Ui.text(c, "", 20f, Ui.TEXT, false, 1); nowTime = Ui.text(c, "", 14f, Ui.DIM, false, 1); nextTitle = Ui.text(c, "", 14f, Ui.DIM, false, 1)
        banner.addView(nowTitle, Ui.wrap().apply { topMargin = Ui.dp(c, 4) }); banner.addView(nowTime); banner.addView(nextTitle, Ui.wrap().apply { topMargin = Ui.dp(c, 2) })
        track = FrameLayout(c).apply { background = Ui.rounded(c, Ui.TRACK_PLAYER, Ui.R_PILL); clipToOutline = true }
        fill = View(c).apply { setBackgroundColor(Ui.ACCENT) }
        track.addView(fill, FrameLayout.LayoutParams(0, -1))
        banner.addView(FrameLayout(c).apply { addView(track, FrameLayout.LayoutParams(-1, Ui.dp(c, 8), Gravity.CENTER_VERTICAL)) }, LinearLayout.LayoutParams(-1, Ui.dp(c, 28)).apply { topMargin = Ui.dp(c, 4) })
        controls = Ui.hbox(c, 12).apply { gravity = Gravity.CENTER_VERTICAL }
        val big = Ui.dp(c, 54); val small = Ui.dp(c, 44)
        playBtn = ImageView(c).apply {
            setImageResource(R.drawable.ic_pause); setColorFilter(Ui.BG)
            val p = Ui.dp(c, 12); setPadding(p, p, p, p)
            background = Ui.rounded(c, Ui.TEXT, Ui.R_PILL); foreground = Ui.focusBg(c, Ui.R_PILL, Ui.CLEAR)
            isFocusable = true; isClickable = true; setOnClickListener { togglePause() }
        }
        controls.addView(playBtn, LinearLayout.LayoutParams(big, big))
        fun icon(res: Int, desc: String, rot: Float = 0f, run: () -> Unit) = controls.addView(Ui.iconButton(c, res, desc, run).apply { rotation = rot }, LinearLayout.LayoutParams(small, small))
        icon(R.drawable.ic_next, "Previous channel", 180f) { step(-1) }
        icon(R.drawable.ic_next, "Next channel") { step(1) }
        icon(R.drawable.ic_record, "Record") { val ch = queue[index]; RecordSheet.channel(this, ch, LiveTv.now(ch)) }
        icon(R.drawable.ic_cc, "Subtitles") { trackMenu(C.TRACK_TYPE_TEXT) }
        icon(R.drawable.ic_audio, "Audio") { trackMenu(C.TRACK_TYPE_AUDIO) }
        icon(R.drawable.ic_zoom, "Picture size") { sizeMenu() }
        icon(R.drawable.ic_episodes, "Channels") { openPanel() }
        star = Ui.button(c, "\u2606") { toggleFavourite() }
        controls.addView(star)
        icon(R.drawable.ic_info, "Stream info") { infoSheet() }
        banner.addView(HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; isFillViewport = true; addView(controls) }, Ui.matchWrap().apply { topMargin = Ui.dp(c, 4) })
        shiftLabel.setOnClickListener { goLive() }
        root.addView(banner, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        // The time and when the show ends, at the top right, with the bar (as in the movie player).
        clockText = Ui.text(c, "", 22f, Ui.TEXT, false).apply { gravity = Gravity.END }
        endsText = Ui.text(c, "", 14f, Ui.TEXT2, false).apply { gravity = Gravity.END }
        topInfo = Ui.vbox(c).apply { addView(clockText); addView(endsText, Ui.wrap().apply { topMargin = Ui.dp(c, 2); gravity = Gravity.END }); visibility = View.GONE }
        root.addView(topInfo, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { topMargin = Ui.dp(c, 28); rightMargin = Ui.dp(c, if (phone) 16 else 48) })
        root.viewTreeObserver.addOnGlobalLayoutListener { topInfo.visibility = banner.visibility }

        // The back arrow, at the top (phone).
        topBar = Ui.hbox(c, 8).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(c, 12), Ui.dp(c, 12), Ui.dp(c, 12), 0); visibility = View.GONE }
        topBar.addView(Ui.iconButton(c, R.drawable.ic_back, "Back") { finish() }, LinearLayout.LayoutParams(Ui.dp(c, 44), Ui.dp(c, 44)))
        if (phone) root.addView(topBar, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START))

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
                override fun onDoubleTap(e: MotionEvent): Boolean { seekBy(if (e.x < playerView.width / 2f) -10_000 else 10_000); return true }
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

    private fun buildPlayer() {
        player = ExoPlayer.Builder(this, PlayerEngine.renderers(this)).setLoadControl(PlayerEngine.liveLoadControl()).build()
        player.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        player.setHandleAudioBecomingNoisy(true)
        player.addAnalyticsListener(stats)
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
        Prefs.liveLast = ch.key; LiveTv.watching = ch.key; stats.reset()
        root.post { ZoomSheet.apply(playerView, root.width, root.height, PlayerPrefs.zoom(ZoomSheet.key(ch.key))) }   // each channel keeps its own zoom
        retries = 0; shiftMs = 0; pausedAt = 0; setStatus("Loading…")
        val headers = ch.userAgent?.let { mapOf("User-Agent" to it) } ?: emptyMap()
        val begin = { url: String, h: Map<String, String> -> player.setMediaSource(PlayerEngine.mediaSourceFactory(this, h).createMediaSource(MediaItem.fromUri(url))); player.prepare(); player.playWhenReady = true }
        if (AddonChannels.isAddress(ch.url)) {
            player.stop(); setStatus("Finding a stream…")
            AddonChannels.resolve(ch.url) { s -> if (!isFinishing && queue.getOrNull(index)?.key == ch.key) { if (s == null) setStatus("This channel has no stream right now. Try another.") else begin(s.url, headers + s.headers) } }
        } else begin(ch.url, headers)
        showBanner()
    }

    private fun step(by: Int) { tune(index + by) }

    private fun toggleFavourite() {
        val ch = queue[index]
        val on = LiveTv.toggleFavourite(ch)
        Pop.toast(this, if (on) "Added to favorites" else "Removed from favorites")
        star.text = if (on) "★" else "☆"
    }

    // ---- Pause and rewind

    private val liveWindow get() = player.isCurrentMediaItemLive && player.isCurrentMediaItemSeekable

    /** How far behind live, in ms. */
    private fun behind(): Long {
        if (liveWindow && player.currentLiveOffset != C.TIME_UNSET) return player.currentLiveOffset
        return shiftMs + if (!player.playWhenReady && pausedAt > 0) System.currentTimeMillis() - pausedAt else 0
    }

    private fun togglePause() {
        if (player.playWhenReady) { pausedAt = System.currentTimeMillis(); player.playWhenReady = false }
        else { if (pausedAt > 0) shiftMs += System.currentTimeMillis() - pausedAt; pausedAt = 0; player.playWhenReady = true }
        showBanner()
    }

    /** Back or forward by [ms] (negative is back) within what the player kept; forward past the live edge goes to live. */
    private fun seekBy(ms: Long) {
        if (player.playbackState == Player.STATE_IDLE) return
        val now = behind()
        if (ms < 0) {
            if (now - ms > maxShiftMs) { Pop.toast(this, "That is as far back as this channel is kept"); return }
            shiftMs = now - ms; pausedAt = if (player.playWhenReady) 0 else System.currentTimeMillis()
            player.seekTo((player.currentPosition + ms).coerceAtLeast(0))
        } else {
            if (now <= 0L) return
            if (now - ms <= 1_500L) { goLive(); return }
            shiftMs = now - ms; pausedAt = if (player.playWhenReady) 0 else System.currentTimeMillis()
            player.seekTo(player.currentPosition + ms)
        }
        showBanner()
    }

    /** Back to the live picture: a stream with a live window jumps to its edge, any other opens the channel again. */
    private fun goLive() {
        if (behind() <= 0L && player.playWhenReady) return
        if (liveWindow) { player.seekToDefaultPosition(); player.playWhenReady = true; shiftMs = 0; pausedAt = 0; showBanner() } else tune(index)
    }

    // ---- What is on

    private val hideBanner = object : Runnable {
        override fun run() { if (player.playWhenReady && behind() < 1_500L && !controls.hasFocus()) { banner.visibility = View.GONE; topBar.visibility = View.GONE } else handler.postDelayed(this, 1000) }
    }

    private val tick = object : Runnable {
        override fun run() { if (banner.visibility == View.VISIBLE) { updateShift(); handler.postDelayed(this, 500) } }
    }

    private fun updateShift() {
        val b = behind()
        val paused = !player.playWhenReady
        shiftLabel.text = when { paused -> "❚❚  " + (if (b >= 1_500L) "−" + clock(b) else "Paused"); b >= 1_500L -> "−" + clock(b); else -> "LIVE" }
        shiftLabel.background = Ui.rounded(this, if (b < 1_500L && !paused) Ui.BAD else Ui.BRAND_FILL, Ui.R_PILL)
        playBtn.setImageResource(if (paused) R.drawable.ic_play else R.drawable.ic_pause)
        playBtn.contentDescription = if (paused) "Play" else "Pause"
        val now = LiveTv.now(queue[index])
        clockText.text = hm.format(Date()); endsText.text = if (now != null) "Ends " + hm.format(Date(now.stop)) else ""
        val f = if (now != null && now.stop > now.start) ((System.currentTimeMillis() - now.start).toFloat() / (now.stop - now.start)).coerceIn(0f, 1f) else 0f
        fill.layoutParams = (fill.layoutParams as FrameLayout.LayoutParams).also { it.width = (track.width * f).toInt() }
    }

    private fun clock(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }

    private fun showBanner() {
        val ch = queue[index]; val now = LiveTv.now(ch); val next = LiveTv.next(ch)
        chNum.text = ch.number.toString(); chName.text = ch.name
        nowTitle.text = now?.title ?: ""; nowTitle.visibility = if (now == null) View.GONE else View.VISIBLE
        nowTime.text = if (now != null) "${hm.format(Date(now.start))} — ${hm.format(Date(now.stop))}" else ""; nowTime.visibility = if (now == null) View.GONE else View.VISIBLE
        nextTitle.text = if (next != null) "Next: ${next.title}  ${hm.format(Date(next.start))}" else ""; nextTitle.visibility = if (next == null) View.GONE else View.VISIBLE
        star.text = if (LiveTv.isFavourite(ch)) "★" else "☆"
        banner.visibility = View.VISIBLE; if (phone) topBar.visibility = View.VISIBLE
        updateShift()
        handler.removeCallbacks(tick); handler.post(tick)
        handler.removeCallbacks(hideBanner); handler.postDelayed(hideBanner, 5000)
    }

    private fun toggleBanner() { if (banner.visibility == View.VISIBLE) { banner.visibility = View.GONE; topBar.visibility = View.GONE; handler.removeCallbacks(hideBanner) } else showBanner() }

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
            row.addView(Ui.text(c, "", 16f, Ui.TEXT, true, 1).apply { id = R.id.row_title })
            row.addView(Ui.text(c, "", 13f, Ui.DIM, false, 1).apply { id = R.id.row_sub })
            return object : RecyclerView.ViewHolder(row) {}
        }
        override fun getItemCount() = queue.size
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            val ch = queue[position]
            h.itemView.findViewById<TextView>(R.id.row_title).text = "${ch.number}  ${ch.name}"
            h.itemView.findViewById<TextView>(R.id.row_sub).text = LiveTv.now(ch)?.title ?: ch.group
            h.itemView.setOnClickListener { panel.visibility = View.GONE; root.requestFocus(); tune(position) }
        }
    }

    /** Audio or subtitle tracks the channel offers; the one on has a tick. */
    private fun trackMenu(type: Int) {
        val text = type == C.TRACK_TYPE_TEXT
        val groups = player.currentTracks.groups.filter { it.type == type && it.length > 0 }
        if (groups.isEmpty()) { Pop.toast(this, if (text) "No subtitles on this channel" else "No other audio on this channel"); return }
        val off = text && player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (text) items += ((if (off) "\u2713  " else "") + "Off") to { player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build() }
        groups.forEachIndexed { gi, g ->
            for (ti in 0 until g.length) {
                val f = g.getTrackFormat(ti)
                val lang = f.language?.let { java.util.Locale(it).displayLanguage } ?: "Track ${gi + 1}"
                val extra = listOfNotNull(f.label, if (!text && f.channelCount > 0) "${f.channelCount}ch" else null).joinToString(" \u00B7 ")
                val on = g.isTrackSelected(ti) && !off
                items += ((if (on) "\u2713  " else "") + lang + (if (extra.isNotEmpty()) "  \u00B7  $extra" else "")) to {
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, false).setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, ti)).build()
                }
            }
        }
        Sheet.menu(this, if (text) "Subtitles" else "Audio", queue[index].name, items)
    }

    /** How the picture fills the screen. */
    private fun sizeMenu() {
        val ch = queue[index]
        val modes = listOf("Fit (all of the picture)" to AspectRatioFrameLayout.RESIZE_MODE_FIT, "Fill (crops the edges)" to AspectRatioFrameLayout.RESIZE_MODE_ZOOM, "Stretch" to AspectRatioFrameLayout.RESIZE_MODE_FILL)
        Sheet.menu(this, "Picture size", null, modes.map { (label, mode) -> ((if (playerView.resizeMode == mode) "\u2713  " else "") + label) to { playerView.resizeMode = mode } })
    }

    /** What the player says about this channel: the picture, the sound, the decoders and the network. */
    private fun infoSheet() {
        val lines = stats.lines(player).joinToString("\n") { it.first + ": " + it.second }
        Sheet.message(this, queue[index].name, lines, Sheet.Act("Done", true))
    }

    /** Holding OK: what the remote has no buttons for. */
    private fun menu() {
        val ch = queue[index]
        val fav = LiveTv.isFavourite(ch)
        Sheet.menu(this, ch.name, ch.group.ifEmpty { null }, listOfNotNull(
            "Channel list" to { openPanel() },
            "Record" to { RecordSheet.channel(this, ch, LiveTv.now(ch)) },
            (if (fav) "Remove from favorites" else "Add to favorites") to { toggleFavourite(); showBanner() },
            if (behind() >= 1_500L) "Back to live" to { goLive() } else null))
    }

    // ---- Keys

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (panel.visibility == View.VISIBLE) {
            if (e.keyCode == KeyEvent.KEYCODE_BACK && e.action == KeyEvent.ACTION_UP) { closePanel(); return true }
            if (e.keyCode == KeyEvent.KEYCODE_BACK) return true
            return super.dispatchKeyEvent(e)
        }
        // In the control bar the arrows move between its buttons; Up goes back to the picture (Up and Down there change channel), as in the movie player.
        if (controls.hasFocus()) {
            if (e.action == KeyEvent.ACTION_DOWN) { handler.removeCallbacks(hideBanner); handler.postDelayed(hideBanner, 5000) }
            if (e.keyCode == KeyEvent.KEYCODE_DPAD_UP) { if (e.action == KeyEvent.ACTION_DOWN) root.requestFocus(); return true }
            if (e.keyCode == KeyEvent.KEYCODE_BACK) { if (e.action == KeyEvent.ACTION_UP) { root.requestFocus(); banner.visibility = View.GONE; topBar.visibility = View.GONE }; return true }
            return super.dispatchKeyEvent(e)
        }
        if (e.action == KeyEvent.ACTION_DOWN) {
            val k = e.keyCode
            when {
                k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_CHANNEL_UP -> { step(if (k == KeyEvent.KEYCODE_CHANNEL_UP) 1 else -1); return true }
                k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_CHANNEL_DOWN -> { step(if (k == KeyEvent.KEYCODE_CHANNEL_DOWN) -1 else 1); return true }
                k == KeyEvent.KEYCODE_DPAD_LEFT -> { seekBy(-10_000); return true }
                k == KeyEvent.KEYCODE_DPAD_RIGHT -> { seekBy(10_000); return true }
                k == KeyEvent.KEYCODE_MEDIA_REWIND -> { seekBy(-30_000); return true }
                k == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { seekBy(30_000); return true }
                k == KeyEvent.KEYCODE_MENU -> { menu(); return true }
                k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER -> { if (e.repeatCount == 0) e.startTracking(); return true }
                k in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> { typeDigit(k - KeyEvent.KEYCODE_0); return true }
                k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { togglePause(); return true }
                k == KeyEvent.KEYCODE_MEDIA_PLAY -> { if (!player.playWhenReady) togglePause(); return true }
                k == KeyEvent.KEYCODE_MEDIA_PAUSE -> { if (player.playWhenReady) togglePause(); return true }
            }
        } else if (e.action == KeyEvent.ACTION_UP && (e.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || e.keyCode == KeyEvent.KEYCODE_ENTER) && !e.isCanceled) {
            showBanner(); controls.getChildAt(0)?.requestFocus(); return true   // OK opens the bar, as in the movie player; the play button there (or the media key) pauses
        }
        return super.dispatchKeyEvent(e)
    }

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) { menu(); return true }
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
        LiveTv.watching = null
    }

    override fun onStart() { super.onStart(); if (::player.isInitialized && pausedAt == 0L) player.playWhenReady = true; if (::player.isInitialized) LiveTv.watching = queue[index].key }

    override fun onDestroy() {
        LiveTv.watching = null
        handler.removeCallbacksAndMessages(null)
        if (::player.isInitialized) player.release()
        super.onDestroy()
    }
}
