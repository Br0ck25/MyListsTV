package tv.myliststv.launcher.ui

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import tv.myliststv.launcher.data.*
import tv.myliststv.launcher.screens.LivePlayerActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * "Live TV" as a page, like the guide of a TV box: on a TV a small preview and the programme's details above a timeline of every channel
 * (the programme guide), with groups to pick from; on a phone a list of channels with what is on now. OK or a tap plays full screen,
 * and holding opens a menu (add to favorites).
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class LiveScreen(private val act: Activity) {
    private val handler = Handler(Looper.getMainLooper())
    private val phone = Phone.portrait(act)
    private val root = FrameLayout(act)
    val view: View get() = root

    private var group = Prefs.liveGroup
    private var list: List<LiveTv.Channel> = emptyList()
    private var built = false

    // The guide's time scale: where the timeline starts, how wide a minute is, and how far it is scrolled.
    private var base = 0L
    private val ppm = Ui.dpf(act, 4.5f)
    private val headW = Ui.dp(act, 250)
    private val rowH = Ui.dp(act, 44)
    private var scrollPx = 0
    private var scroller: ValueAnimator? = null

    private val clock = SimpleDateFormat("EEE, MMM d, h:mm a", Locale.getDefault())
    private val hm = SimpleDateFormat("h:mm a", Locale.getDefault())

    private val message = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(Ui.dp(act, 40), 0, Ui.dp(act, 40), 0) }
    private val body = Ui.vbox(act).apply { visibility = View.GONE }
    private val groupsRow = Ui.hbox(act, 8)
    private val guide = RecyclerView(act)
    private val phoneList = RecyclerView(act)
    private lateinit var timeHeader: TimeHeader
    private lateinit var nowLine: NowLine

    // The details of the programme under the focus (TV).
    private val infoTitle = Ui.text(act, "", 24f, Ui.TEXT, true, 2)
    private val infoTime = Ui.text(act, "", 14f, Ui.DIM, false, 1)
    private val infoDesc = Ui.text(act, "", 15f, Ui.TEXT2, false, 4)
    private val infoGroup = Ui.text(act, "", 14f, Ui.DIM, false, 1)
    private val infoBar = View(act).apply { setBackgroundColor(Ui.ACCENT) }
    private val infoBarBg = FrameLayout(act).apply { setBackgroundColor(Ui.TRACK) }
    private val previewBox = FrameLayout(act).apply { setBackgroundColor(Ui.CARD) }
    private var preview: androidx.media3.exoplayer.ExoPlayer? = null
    private var previewKey = ""

    init {
        root.addView(body, FrameLayout.LayoutParams(-1, -1))
        root.addView(message, FrameLayout.LayoutParams(-1, -1))
    }

    // ---- Lifecycle

    private var askedAccount = false

    fun start() {
        if (!LiveTv.configured) {
            showSetup()
            // Signed in on this box, with no playlists here yet: they may be on the account (added on another device).
            if (!askedAccount && Prefs.accountLink.isNotEmpty()) { askedAccount = true; SetupSync.pull { if (LiveTv.configured) start() } }
            return
        }
        showMessage("Loading channels…", null)
        LiveTv.load(act, guideReady = { if (built) refreshGuide() }) { ok, err -> if (ok) ready() else showMessage(err ?: "No channels.", "Retry") { LiveTv.load(act, true, { if (built) refreshGuide() }) { o, e -> if (o) ready() else showMessage(e ?: "No channels.", null) } } }
    }

    private var recSig = ""
    private val recListener: () -> Unit = {
        val sig = Recs.all().filter { it.isRec && (it.state == Rec.RECORDING || it.state == Rec.SCHEDULED) }.joinToString(",") { it.id + it.state }
        if (sig != recSig) { recSig = sig; if (built) refreshGuide() }   // a red dot appears or goes on the channel and the show
    }

    fun pause() { handler.removeCallbacksAndMessages(null); stopPreview(); Recs.unlisten(recListener) }
    /** Back from a full-screen channel: the focus returns to that channel in the guide. (Landing on the tab never takes the focus from it, as the other pages.) */
    fun resume() { Recs.unlisten(recListener); Recs.listen(recListener); if (built) { tick(); if (cameBack && root.findFocus() == null) focusLast(); cameBack = false } }
    private var cameBack = false

    /** Down from the tabs: onto what is on now in the channel last watched. False when there is no guide to enter (a phone, or nothing loaded yet). */
    fun enter(): Boolean { if (!built || phone || body.visibility != View.VISIBLE || list.isEmpty()) return false; focusLast(); return true }
    fun stop() = pause()

    private fun tick() {
        handler.removeCallbacks(minute)
        handler.postDelayed(minute, 30_000)
    }
    private val minute = Runnable { if (built) { refreshGuide(); tick() } }

    // ---- States

    private fun showMessage(text: String, action: String?, run: (() -> Unit)? = null) {
        body.visibility = View.GONE; message.visibility = View.VISIBLE; message.removeAllViews()
        message.addView(Ui.text(act, text, 20f, Ui.TEXT, true).apply { gravity = Gravity.CENTER })
        if (action != null) message.addView(Ui.button(act, action, true) { run?.invoke() }, Ui.wrap().apply { topMargin = Ui.dp(act, 16) })
        message.addView(Ui.button(act, "Playlist settings") { LiveSetup.show(act) { start() } }, Ui.wrap().apply { topMargin = Ui.dp(act, 10) })
    }

    private fun showSetup() {
        body.visibility = View.GONE; message.visibility = View.VISIBLE; message.removeAllViews()
        message.addView(Ui.text(act, "Live TV", 30f, Ui.TEXT, true).apply { gravity = Gravity.CENTER })
        message.addView(Ui.text(act, "Add your IPTV playlist (an M3U link, or an Xtream login) and its programme guide to watch live channels here.", 15f, Ui.DIM).apply { gravity = Gravity.CENTER }, Ui.wrap().apply { topMargin = Ui.dp(act, 10) })
        val add = Ui.button(act, "Add a playlist", true) { LiveSetup.show(act) { start() } }
        message.addView(add, Ui.wrap().apply { topMargin = Ui.dp(act, 18) })
    }

    private fun ready() {
        message.visibility = View.GONE; body.visibility = View.VISIBLE
        if (!built) build()
        built = true
        fillGroups()
        pick(group, false)
        tick()
    }

    // ---- Layout

    private fun build() {
        val side = Ui.dp(act, if (phone) Phone.edge(act, 48) else 28)
        if (!phone) {
            val top = Ui.hbox(act, 16).apply { setPadding(side, Ui.dp(act, 6), side, Ui.dp(act, 8)) }
            top.addView(previewBox, LinearLayout.LayoutParams(Ui.dp(act, 252), Ui.dp(act, 142)))
            val info = Ui.vbox(act)
            info.addView(infoTitle)
            val line = Ui.hbox(act, 12).apply { gravity = Gravity.CENTER_VERTICAL }
            line.addView(infoTime)
            infoBarBg.addView(infoBar, FrameLayout.LayoutParams(0, -1))
            line.addView(infoBarBg, LinearLayout.LayoutParams(Ui.dp(act, 80), Ui.dp(act, 4)))
            line.addView(View(act), LinearLayout.LayoutParams(0, 1, 1f))
            line.addView(infoGroup)
            info.addView(line, Ui.matchWrap().apply { topMargin = Ui.dp(act, 4) })
            info.addView(infoDesc, Ui.matchWrap().apply { topMargin = Ui.dp(act, 6) })
            top.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
            body.addView(top, Ui.matchWrap())
        }
        val gs = HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; clipToPadding = false; setPadding(side, Ui.dp(act, 6), side, Ui.dp(act, 6)); addView(groupsRow) }
        body.addView(gs, Ui.matchWrap())
        if (phone) {
            phoneList.layoutManager = LinearLayoutManager(act)
            phoneList.clipToPadding = false; phoneList.itemAnimator = null
            phoneList.setPadding(side, Ui.dp(act, 4), side, Ui.dp(act, 56))
            phoneList.adapter = PhoneAdapter()
            body.addView(phoneList, LinearLayout.LayoutParams(-1, 0, 1f))
        } else {
            timeHeader = TimeHeader()
            body.addView(timeHeader, LinearLayout.LayoutParams(-1, Ui.dp(act, 26)))
            val frame = FrameLayout(act)
            guide.layoutManager = LinearLayoutManager(act)
            guide.clipToPadding = false; guide.itemAnimator = null; guide.setItemViewCacheSize(4)
            guide.setPadding(0, Ui.dp(act, 2), 0, Ui.dp(act, 40))
            guide.adapter = GuideAdapter()
            frame.addView(guide, FrameLayout.LayoutParams(-1, -1))
            nowLine = NowLine()
            frame.addView(nowLine, FrameLayout.LayoutParams(-1, -1))
            body.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))
        }
    }

    /** Favorites, All channels, then each group of the playlist, and the playlist's own settings at the end. */
    private fun fillGroups() {
        groupsRow.removeAllViews()
        val names = listOf(LiveTv.FAVOURITES to "★ Favorites", "" to "All channels") + LiveTv.groups().filter { it !in Prefs.liveHiddenGroups }.map { it to it }
        // Down from a group goes to what is on now in the first channel in view.
        val down = View.OnKeyListener { _, k, e ->
            if (!phone && k == android.view.KeyEvent.KEYCODE_DPAD_DOWN && e.action == android.view.KeyEvent.ACTION_DOWN) { (guide.getChildAt(0) as? GuideRow)?.focusNow(); true } else false
        }
        names.forEach { (g, label) -> groupsRow.addView(Ui.button(act, label) { pick(g, true) }.also { it.isSelected = g == group; it.setOnKeyListener(down) }) }
        groupsRow.addView(Ui.button(act, "Playlist") { LiveSetup.show(act) { LiveTv.load(act, true, { if (built) refreshGuide() }) { ok, err -> if (ok) ready() else showMessage(err ?: "No channels.", null) } } })
    }

    private fun pick(g: String, user: Boolean) {
        group = g; Prefs.liveGroup = g
        list = LiveTv.inGroup(g).ifEmpty { if (g == LiveTv.FAVOURITES) emptyList() else LiveTv.channels }
        for (k in 0 until groupsRow.childCount) {
            val label = (groupsRow.getChildAt(k) as? TextView)?.text?.toString()
            groupsRow.getChildAt(k).isSelected = (label == "★ Favorites" && g == LiveTv.FAVOURITES) || (label == "All channels" && g == "") || (label == g)
        }
        val nowMs = System.currentTimeMillis()
        base = (nowMs - 30 * 60_000L) / (30 * 60_000L) * (30 * 60_000L)
        scrollPx = 0
        if (phone) phoneList.adapter?.notifyDataSetChanged() else { guide.adapter?.notifyDataSetChanged(); applyScroll(); guide.scrollToPosition(0) }
        if (list.isEmpty()) { infoTitle.text = if (g == LiveTv.FAVOURITES) "No favorites yet. Hold OK on a channel to add it." else ""; return }
    }

    private fun refreshGuide() { if (phone) phoneList.adapter?.notifyDataSetChanged() else { guide.adapter?.notifyDataSetChanged(); nowLine.invalidate(); timeHeader.invalidate() } }

    private fun focusLast() {
        if (phone) return
        val i = list.indexOfFirst { it.key == Prefs.liveLast }.coerceAtLeast(0)
        guide.scrollToPosition(i)
        guide.post { guideRow(i)?.focusNow() ?: guide.post { guideRow(i)?.focusNow() } }
    }

    private fun guideRow(i: Int) = guide.findViewHolderForAdapterPosition(i)?.itemView as? GuideRow

    // ---- Playing

    private fun play(ch: LiveTv.Channel) {
        stopPreview()
        LiveTv.queue = list
        Prefs.liveLast = ch.key; cameBack = true
        act.startActivity(Intent(act, LivePlayerActivity::class.java).putExtra("key", ch.key))
    }

    private fun menu(ch: LiveTv.Channel) {
        val fav = LiveTv.isFavourite(ch)
        Sheet.menu(act, ch.name, ch.group.ifEmpty { null }, listOf(
            "Watch" to { play(ch) },
            RecordSheet.activeOn(ch).let { r -> if (r == null) "Record" to { RecordSheet.channel(act, ch, LiveTv.now(ch)) } else (if (r.state == Rec.RECORDING) "\u25CF Stop recording" else "\u25CF Cancel the recording") to { RecordSheet.cancel(act, r) } },
            (if (fav) "Remove from favorites" else "Add to favorites") to {
                LiveTv.toggleFavourite(ch)
                Pop.toast(act, if (fav) "Removed from favorites" else "Added to favorites")
                if (group == LiveTv.FAVOURITES) pick(group, true) else refreshGuide()
            }))
    }

    // ---- The preview and the details above the guide

    private fun cellFocused(ch: LiveTv.Channel, p: LiveTv.Programme?, cell: View, left: Int, width: Int) {
        // Bring the cell into view along the timeline.
        val vis = guide.width - headW
        var target = scrollPx
        if (width > vis || left - scrollPx < 0) target = (left - Ui.dp(act, 8)).coerceAtLeast(0)
        else if (left + width - scrollPx > vis) target = left + width - vis + Ui.dp(act, 8)
        if (target != scrollPx) scrollTo(target)
        val now = System.currentTimeMillis()
        infoTitle.text = p?.title?.ifEmpty { ch.name } ?: ch.name
        infoTime.text = if (p != null) "${hm.format(Date(p.start))} — ${hm.format(Date(p.stop))}" else ch.number.toString()
        infoDesc.text = p?.desc.orEmpty()
        infoGroup.text = p?.category?.ifEmpty { ch.group } ?: ch.group
        val frac = if (p != null && p.start <= now && now < p.stop) (now - p.start).toFloat() / (p.stop - p.start) else 0f
        infoBarBg.visibility = if (p != null && p.start <= now && now < p.stop) View.VISIBLE else View.INVISIBLE
        infoBar.layoutParams = (infoBar.layoutParams as FrameLayout.LayoutParams).apply { this.width = (Ui.dp(act, 80) * frac).toInt() }
        handler.removeCallbacks(startPreview)
        previewKey = ch.key
        handler.postDelayed(startPreview, 900)
    }

    private val startPreview = Runnable {
        val ch = list.firstOrNull { it.key == previewKey } ?: return@Runnable
        if (!act.window.decorView.hasWindowFocus()) return@Runnable
        try {
            val p = preview ?: androidx.media3.exoplayer.ExoPlayer.Builder(act, PlayerEngine.renderers(act)).build().also { pl ->
                preview = pl
                val pv = androidx.media3.ui.PlayerView(act).apply { useController = false; setKeepContentOnPlayerReset(true); resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT; setShutterBackgroundColor(Ui.BG); player = pl }
                previewBox.removeAllViews(); previewBox.addView(pv, FrameLayout.LayoutParams(-1, -1))
            }
            val headers = ch.userAgent?.let { mapOf("User-Agent" to it) } ?: emptyMap()
            p.setMediaSource(PlayerEngine.mediaSourceFactory(act, headers).createMediaSource(androidx.media3.common.MediaItem.fromUri(ch.url)))
            p.prepare(); p.playWhenReady = true
        } catch (_: Exception) { }
    }

    private fun stopPreview() {
        handler.removeCallbacks(startPreview)
        preview?.let { try { it.release() } catch (_: Exception) { } }
        preview = null; previewBox.removeAllViews()
    }

    // ---- Scrolling the timeline (every row shares one offset)

    private fun scrollTo(px: Int) {
        scroller?.cancel()
        val from = scrollPx
        scroller = ValueAnimator.ofInt(from, px).apply { duration = if (Prefs.lite()) 0 else 140; addUpdateListener { scrollPx = it.animatedValue as Int; applyScroll() }; start() }
    }

    private fun applyScroll() {
        for (k in 0 until guide.childCount) (guide.getChildAt(k) as? GuideRow)?.strip?.translationX = -scrollPx.toFloat()
        if (::timeHeader.isInitialized) { timeHeader.invalidate(); nowLine.invalidate() }
    }

    private fun xOf(t: Long) = headW + (t - base) / 60_000f * ppm - scrollPx

    /** The half-hour marks above the guide, and the date and time at the left. */
    private inner class TimeHeader : View(act) {
        private val paint = Paint(Ui.text(act, "", 13f).paint).apply { color = Ui.DIM }
        private val date = Paint(Ui.text(act, "", 13f).paint).apply { color = Ui.BRAND; isFakeBoldText = true }
        override fun onDraw(canvas: Canvas) {
            val y = height * 0.72f
            var t = base
            while (xOf(t) < width) {
                val x = xOf(t)
                if (x > headW) canvas.drawText(hm.format(Date(t)), x - paint.measureText(hm.format(Date(t))) / 2, y, paint)
                t += 30 * 60_000L
            }
            canvas.drawRect(0f, 0f, headW - Ui.dpf(act, 6f), height.toFloat(), Paint().apply { color = Ui.BG })
            canvas.drawText(clock.format(Date()), Ui.dpf(act, Phone.edge(act, 28).toFloat()), y, date)
        }
    }

    /** A thin line at the current time across the guide. */
    private inner class NowLine : View(act) {
        private val paint = Paint().apply { color = Ui.BRAND; strokeWidth = Ui.dpf(act, 1.5f) }
        init { isFocusable = false; isClickable = false }
        override fun onDraw(canvas: Canvas) {
            val x = xOf(System.currentTimeMillis())
            if (x > headW && x < width) canvas.drawLine(x, 0f, x, height.toFloat(), paint)
        }
    }

    // ---- The guide's rows

    private inner class GuideRow : LinearLayout(act) {
        val num = Ui.text(act, "", 15f, Ui.DIM, false, 1).apply { gravity = Gravity.CENTER }
        val logo = ImageView(act).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        val name = Ui.text(act, "", 15f, Ui.TEXT, true, 1)
        val strip = FrameLayout(act)
        private val cells = FrameLayout(act).apply { clipChildren = true; clipToPadding = true }
        var channel: LiveTv.Channel? = null

        init {
            orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = RecyclerView.LayoutParams(-1, rowH)
            clipChildren = false
            val head = Ui.hbox(act, 6).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(act, Phone.edge(act, 28)), 0, Ui.dp(act, 6), 0) }
            head.addView(num, LayoutParams(Ui.dp(act, 34), -2))
            head.addView(logo, LayoutParams(Ui.dp(act, 60), Ui.dp(act, 34)))
            head.addView(name, LayoutParams(0, -2, 1f))
            addView(head, LayoutParams(headW, -1))
            cells.addView(strip, FrameLayout.LayoutParams((30 * 60 * ppm).toInt(), -1))
            addView(cells, LayoutParams(0, -1, 1f))
        }

        fun bind(ch: LiveTv.Channel) {
            channel = ch
            num.text = ch.number.toString(); name.text = if (RecordSheet.activeOn(ch) != null) RecordSheet.dotted(ch.name) else ch.name
            if (ch.logo.isNullOrEmpty()) logo.setImageDrawable(null) else ImageLoader.load(logo, ch.logo, Ui.dp(act, 60), Ui.dp(act, 34), alpha = true)
            strip.removeAllViews()
            val now = System.currentTimeMillis()
            val progs = LiveTv.programmes(ch).filter { it.stop > base && it.start < base + 30 * 3600_000L }
            val gap = Ui.dp(act, 2)
            if (progs.isEmpty()) addCell(ch, null, 0, (6 * 60 * ppm).toInt() - gap, "No information", false)
            else progs.forEach { p ->
                val l = (((p.start - base).coerceAtLeast(0)) / 60_000f * ppm).toInt()
                val r = ((p.stop - base) / 60_000f * ppm).toInt()
                addCell(ch, p, l, (r - l - gap).coerceAtLeast(Ui.dp(act, 24)), p.title.ifEmpty { ch.name }, p.start <= now && now < p.stop)
            }
            strip.translationX = -scrollPx.toFloat()
        }

        private fun addCell(ch: LiveTv.Channel, p: LiveTv.Programme?, left: Int, width: Int, title: String, current: Boolean) {
            val rec = p != null && RecordSheet.activeAt(ch, p) != null
            val v = Ui.text(act, if (rec) RecordSheet.dotted(title) else title, 15f, if (p == null) Ui.DIM else Ui.TEXT, false, 1).apply {
                ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER_VERTICAL
                setPadding(Ui.dp(act, 12), 0, Ui.dp(act, 8), 0)
                background = Ui.menuRowBg(act, Ui.R_TILE, if (current) Ui.ELEVATED else Ui.CARD, false)
                isFocusable = true; isClickable = true
                setOnClickListener { play(ch) }
                setOnLongClickListener { menu(ch); true }
                setOnFocusChangeListener { v, f -> if (f) { cellFocused(ch, p, v, left, width); Prefs.liveLast = ch.key } }
                tag = current
            }
            strip.addView(v, FrameLayout.LayoutParams(width, -1).apply { topMargin = Ui.dp(act, 2); bottomMargin = Ui.dp(act, 2); leftMargin = left })
        }

        /** Puts the focus on what is on now in this channel (its first cell when nothing is). */
        fun focusNow() {
            var first: View? = null
            for (k in 0 until strip.childCount) { val c = strip.getChildAt(k); if (first == null) first = c; if (c.tag == true) { c.requestFocus(); return } }
            first?.requestFocus()
        }
    }

    private inner class GuideAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = object : RecyclerView.ViewHolder(GuideRow()) {}
        override fun getItemCount() = list.size
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) { (h.itemView as GuideRow).bind(list[position]) }
    }

    // ---- The phone's list: a row for each channel with what is on now

    private inner class PhoneAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val row = Ui.hbox(act, 12).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(act, 10), Ui.dp(act, 8), Ui.dp(act, 10), Ui.dp(act, 8))
                Ui.rowStyle(act, this); isFocusable = true; isClickable = true
                layoutParams = RecyclerView.LayoutParams(-1, -2).apply { topMargin = Ui.dp(act, 3); bottomMargin = Ui.dp(act, 3) }
            }
            row.addView(ImageView(act).apply { scaleType = ImageView.ScaleType.FIT_CENTER; id = tv.myliststv.launcher.R.id.row_logo }, LinearLayout.LayoutParams(Ui.dp(act, 64), Ui.dp(act, 40)))
            val col = Ui.vbox(act)
            col.addView(Ui.text(act, "", 15f, Ui.TEXT, true, 1).apply { id = tv.myliststv.launcher.R.id.row_title })
            col.addView(Ui.text(act, "", 13f, Ui.DIM, false, 1).apply { id = tv.myliststv.launcher.R.id.row_sub })
            col.addView(FrameLayout(act).apply { setBackgroundColor(Ui.TRACK); id = tv.myliststv.launcher.R.id.row_bar; addView(View(act).apply { setBackgroundColor(Ui.ACCENT); id = tv.myliststv.launcher.R.id.row_fill }, FrameLayout.LayoutParams(0, -1)) }, LinearLayout.LayoutParams(-1, Ui.dp(act, 3)).apply { topMargin = Ui.dp(act, 5) })
            row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            return object : RecyclerView.ViewHolder(row) {}
        }
        override fun getItemCount() = list.size
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            val ch = list[position]; val v = h.itemView
            val now = LiveTv.now(ch)
            v.findViewById<TextView>(tv.myliststv.launcher.R.id.row_title).text = "${ch.number}  ${ch.name}".let { t -> if (RecordSheet.activeOn(ch) != null) RecordSheet.dotted(t) else t }
            v.findViewById<TextView>(tv.myliststv.launcher.R.id.row_sub).text = now?.title ?: ch.group
            val img = v.findViewById<ImageView>(tv.myliststv.launcher.R.id.row_logo)
            if (ch.logo.isNullOrEmpty()) img.setImageDrawable(null) else ImageLoader.load(img, ch.logo, Ui.dp(act, 64), Ui.dp(act, 40), alpha = true)
            val bar = v.findViewById<View>(tv.myliststv.launcher.R.id.row_bar); val fill = v.findViewById<View>(tv.myliststv.launcher.R.id.row_fill)
            bar.visibility = if (now != null) View.VISIBLE else View.INVISIBLE
            bar.post { if (now != null) fill.layoutParams = (fill.layoutParams as FrameLayout.LayoutParams).apply { width = (bar.width * (System.currentTimeMillis() - now.start).toFloat() / (now.stop - now.start)).toInt() } }
            v.setOnClickListener { play(ch) }
            v.setOnLongClickListener { menu(ch); true }
        }
    }
}
