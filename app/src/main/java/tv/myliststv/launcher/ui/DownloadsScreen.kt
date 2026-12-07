package tv.myliststv.launcher.ui

import android.app.Activity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.recyclerview.widget.RecyclerView
import tv.myliststv.launcher.data.*
import tv.myliststv.launcher.services.RecService
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * "Downloads" as a page, laid out like the rest of the app: a grid of posters for each of what is recording now, what is scheduled, what is downloading, what failed,
 * and what is saved (recordings and downloads, on this device, a USB drive or a network share). A card shows its status in the corner and its progress along the
 * bottom. OK plays a saved one; holding OK (or a tap on one that is not saved yet) opens its menu: stop, delete, try again, or copy it to this device. Under them
 * are the series rules ("record every episode"). The cards follow the recordings and downloads as they change, without taking the focus.
 */
class DownloadsScreen(private val act: Activity) {
    private val body = Ui.vbox(act)
    private val scroll = ScrollView(act).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; addView(body) }
    private val buttons = Ui.hbox(act, 8)
    private val lite = Prefs.lite()
    private var structSig = ""
    private val listener: () -> Unit = { if (running) redraw(false) }
    private var running = false

    /** One grid on the page: its cards, and which recording or download each is. */
    private class Sec(val adapter: CardAdapter, val ids: List<String>)
    private val secs = ArrayList<Sec>()

    /** What the viewer's other devices (the TV, the phone) have scheduled or are recording, as the account last said. */
    private var others: List<RecStatus.Other> = emptyList()
    private var loopId = 0
    private fun othersLoop(id: Int) { if (running && id == loopId) { RecStatus.fetch { o -> if (running && id == loopId) { others = o; redraw(false) } }; Http.postDelayed(60_000L) { othersLoop(id) } } }

    private val column = Ui.vbox(act)
    /** Drives on this box (those not switched off in Settings) and the scan of its videos, made once when the page opens. */
    private var roots: List<FileItem> = emptyList()
    private var videos: List<LocalFiles.Video> = emptyList()
    private var browser: FilesScreen? = null

    val view: View = android.widget.FrameLayout(act).also { f -> f.addView(column, android.widget.FrameLayout.LayoutParams(-1, -1)) }

    init { column.also {
        val side = Ui.dp(act, Phone.edge(act, 48))
        buttons.setPadding(side, Ui.dp(act, 12), side, Ui.dp(act, 4))
        it.addView(android.widget.HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(buttons) }, Ui.matchWrap())
        // The cards' glow has room inside the page (see CardGrid.apply), so the page itself clips: scrolled content must not draw over the Settings button.
        body.clipChildren = false
        it.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
    } }

    /** The grid at the top of the page, so reaching its first row shows the heading above it (the page otherwise stops at the card and leaves the heading over the buttons). */
    private var topGrid: View? = null
    private val focusWatch = android.view.ViewTreeObserver.OnGlobalFocusChangeListener { _, now ->
        // The card in focus goes to the middle of the page, so its whole poster shows (the first row stops at the top, where its heading is).
        if (now != null && now.isFocusable && isIn(now, scroll) && now !== scroll) scroll.post {
            if (!now.isAttachedToWindow || !now.hasFocus()) return@post
            val r = android.graphics.Rect(0, 0, now.width, now.height); scroll.offsetDescendantRectToMyCoords(now, r)
            val room = scroll.height - scroll.paddingTop - scroll.paddingBottom
            scroll.smoothScrollTo(0, (r.centerY() - room / 2).coerceAtLeast(0))
        }
    }

    private fun isIn(v: View, parent: View): Boolean { var p: View? = v.parent as? View; while (p != null) { if (p === parent) return true; p = p.parent as? View }; return false }

    fun start() {
        running = true
        scroll.viewTreeObserver.addOnGlobalFocusChangeListener(focusWatch)
        buttons.removeAllViews()
        buttons.addView(Ui.button(act, "Settings") { RecSettingsSheet.show(act) { redraw(true) } }.also { b -> b.setOnFocusChangeListener { _, has -> if (has) scroll.smoothScrollTo(0, 0) } })
        Recs.listen(listener)
        Http.background { RecStatus.publish() }
        others = RecStatus.others()
        redraw(true)
        othersLoop(++loopId)
        loadRoots()
    }

    /** Down from the tab bar lands on the Settings button (or, inside the files, on the first folder). */
    fun enter(): Boolean = browser == null && buttons.getChildAt(0)?.requestFocus() == true

    fun stop() { running = false; try { scroll.viewTreeObserver.removeOnGlobalFocusChangeListener(focusWatch) } catch (_: Exception) {}; Recs.unlisten(listener); closeBrowser() }

    private fun loadRoots() {
        if (!LocalFiles.allowed(act)) return
        Http.background {
            val v = try { LocalFiles.scan(act) } catch (_: Throwable) { emptyList() }
            val r = LocalFiles.roots(v, LocalFiles.labels(act))
            Http.post { if (running) { videos = v; roots = r; redraw(true) } }
        }
    }

    /** The answer to the question about reading the videos on this box. */
    fun onPermission() { loadRoots(); redraw(true) }

    private fun openBrowser(title: String, path: String, share: SmbShare?) {
        val b = FilesScreen(act).also { it.onExit = { closeBrowser() }; it.useVideos(videos); it.startAt(title, path, share) }
        browser = b; column.visibility = View.GONE; (view as android.widget.FrameLayout).addView(b.view, android.widget.FrameLayout.LayoutParams(-1, -1))
    }

    private fun closeBrowser() {
        val b = browser ?: return
        browser = null; (view as android.widget.FrameLayout).removeView(b.view); column.visibility = View.VISIBLE
    }

    /** Back goes up a folder, then out of the files to the page. False when the page itself is showing. */
    fun back(): Boolean {
        val b = browser ?: return false
        if (!b.back()) closeBrowser()
        return true
    }

    private fun clock(ms: Long) = SimpleDateFormat("EEE h:mm a", Locale.getDefault()).format(ms)

    /** The line under a card's title in its menu. */
    private fun status(r: Rec): String = when (r.state) {
        Rec.RECORDING -> "Recording · " + VideoFiles.sizeText(r.bytes).ifEmpty { "starting" } + " · until " + SimpleDateFormat("h:mm a", Locale.getDefault()).format(r.stopMs)
        Rec.SCHEDULED -> "Scheduled · " + clock(r.startMs) + if (tv.myliststv.launcher.services.ExactAlarm.allowed(act)) "" else " · may start late: allow exact alarms"
        Rec.QUEUED -> "Waiting to download"
        Rec.DOWNLOADING -> if (r.total > 0) "Downloading · ${(r.bytes * 100 / r.total).coerceIn(0, 100)}%  ·  " + VideoFiles.sizeText(r.bytes) else "Downloading · " + VideoFiles.sizeText(r.bytes)
        Rec.FAILED -> "Failed" + (if (r.error.isNotEmpty()) ": " + r.error else "")
        else -> listOf(VideoFiles.sizeText(r.bytes), where(r)).filter { it.isNotEmpty() }.joinToString(" · ")
    }

    private fun where(r: Rec): String = RecStorage.choices(act).firstOrNull { it.id == r.target }?.label ?: if (r.target.startsWith("smb:")) "Network share" else if (r.target.startsWith("usb:")) "USB drive" else "This device"

    /** The small label in a card's corner: its state, or (for a saved one that is not on this device) where it is. */
    private fun badgeOf(r: Rec): String? = when (r.state) {
        Rec.RECORDING -> "● REC"
        Rec.SCHEDULED -> clock(r.startMs) + if (tv.myliststv.launcher.services.ExactAlarm.allowed(act)) "" else " ⚠"
        Rec.QUEUED -> "Waiting"
        Rec.DOWNLOADING -> if (r.total > 0) "${(r.bytes * 100 / r.total).coerceIn(0, 100)}%" else VideoFiles.sizeText(r.bytes).ifEmpty { "…" }
        Rec.FAILED -> "Failed"
        else -> if (r.target.startsWith("smb:")) "Share" else if (r.target.startsWith("usb:")) "USB" else null
    }

    private fun progressOf(r: Rec): Float = when (r.state) {
        Rec.DOWNLOADING -> if (r.total > 0) (r.bytes.toFloat() / r.total).coerceIn(0.01f, 1f) else 0f
        Rec.RECORDING -> if (r.stopMs > r.startMs) ((System.currentTimeMillis() - r.startMs).toFloat() / (r.stopMs - r.startMs)).coerceIn(0.02f, 1f) else 0f
        else -> 0f
    }

    private fun fill(m: CardModel, r: Rec) { m.badge = badgeOf(r); m.progress = progressOf(r) }

    /** A poster when it has one; without it the card shows the title (and, for a recording, the channel) on the plain tile. */
    private fun model(r: Rec): CardModel {
        val m = CardModel(if (r.poster.isNullOrEmpty()) r.title + (if (r.sub.isNotEmpty()) "\n" + r.sub else "") else r.title, r.poster, r.sub.ifEmpty { null }, payload = r.id)
        fill(m, r); return m
    }

    /** What is listed under "Files": each drive on this box, then each network share, unless switched off in Settings. Key, card, opener. */
    private fun sources(): List<Triple<String, CardModel, () -> Unit>> {
        val out = ArrayList<Triple<String, CardModel, () -> Unit>>()
        if (!LocalFiles.allowed(act)) out += Triple("allow", CardModel("Allow access to videos", null, "So videos on this box and on USB drives can be listed"), { act.requestPermissions(arrayOf(LocalFiles.permission), FilesScreen.REQ) })
        roots.filter { it.path !in Recs.hiddenSources }.forEach { r -> out += Triple("l" + r.path + r.count, CardModel(r.name, null, "${r.count} video${if (r.count == 1) "" else "s"}", folder = true), { openBrowser(r.name, r.path, null) }) }
        SmbShares.all().filter { it.shown }.forEach { sh -> out += Triple("s" + sh.id + sh.name, CardModel(sh.label, null, sh.host, folder = true), { openBrowser(sh.label, sh.startPath, sh) }) }
        return out
    }

    private fun redraw(force: Boolean) {
        val all = Recs.all().sortedByDescending { it.createdAt }
        val rules = RecRules.all()
        // The page is rebuilt only when what is on it changed; progress alone updates the cards where they are, so the focus stays.
        val othersSig = others.joinToString("|") { o -> o.id + o.items.joinToString(",") { it.id + it.state + it.startMs + it.title } }
        val struct = othersSig + "~" + all.joinToString("|") { it.id + it.state + it.error + it.title + it.poster + it.target } + "#" + sources().joinToString("|") { it.first } + "#" + rules.joinToString("|") { it.id + it.keepLast }
        if (!force && struct == structSig) {
            secs.forEach { sec -> sec.ids.forEachIndexed { i, id -> Recs.find(id)?.let { r -> sec.adapter.refresh(i) { m -> fill(m, r) } } } }
            return
        }
        structSig = struct
        val side = Ui.dp(act, Phone.edge(act, 48))
        val keepAt = scroll.scrollY
        body.removeAllViews(); secs.clear(); topGrid = null
        if (all.isEmpty() && rules.isEmpty()) body.addView(Ui.text(act, "Nothing here yet. Record a show from Live TV or a game from Sports, or download a movie or episode from its page.", 14f, Ui.DIM, false, 4).apply { setPadding(side, Ui.dp(act, 16), side, 0) }, Ui.matchWrap())
        fun section(title: String, list: List<Rec>) {
            if (list.isEmpty()) return
            body.addView(Ui.text(act, title.uppercase() + " · " + list.size, 13f, Ui.DIM, true).apply { setPadding(side, Ui.dp(act, 14), side, Ui.dp(act, 2)) }, Ui.matchWrap())
            val grid = CardGrid.Flat(act); CardGrid.apply(grid, act, 118, 6, 28); CardGrid.flat(grid); grid.clipChildren = false
            val models = list.map(::model)
            val ad = CardAdapter(CardKind.POSTER, models, lite, { }, { m -> Recs.find(m.payload as? String ?: "")?.let { r -> if (r.done || r.state == Rec.RECORDING) play(r) else menu(r) } }, { m -> Recs.find(m.payload as? String ?: "")?.let(::menu) })
            grid.adapter = CardGrid.fit(ad, act, 118)
            secs += Sec(ad, list.map { it.id })
            if (topGrid == null) topGrid = grid
            body.addView(grid, Ui.matchWrap())
        }
        otherDevices(side)
        section("Recording now", all.filter { it.isRec && it.state == Rec.RECORDING })
        section("Scheduled", all.filter { it.isRec && it.state == Rec.SCHEDULED }.sortedBy { it.startMs })
        section("Downloading", all.filter { !it.isRec && (it.live || it.waiting) })
        section("Failed", all.filter { it.state == Rec.FAILED })
        section("Recordings", all.filter { it.recordingLike && it.done })
        section("Downloads", all.filter { !it.recordingLike && it.done })
        val src = sources()
        if (src.isNotEmpty()) {
            body.addView(Ui.text(act, "FILES ON THIS BOX AND YOUR NETWORK", 13f, Ui.DIM, true).apply { setPadding(side, Ui.dp(act, 14), side, Ui.dp(act, 2)) }, Ui.matchWrap())
            val grid = CardGrid.Flat(act); CardGrid.apply(grid, act, 118, 6, 28); CardGrid.flat(grid); grid.clipChildren = false
            val ad = CardAdapter(CardKind.POSTER, src.map { it.second }, lite, { }, { m -> src.firstOrNull { it.second === m }?.third?.invoke() })
            grid.adapter = CardGrid.fit(ad, act, 118)
            if (topGrid == null) topGrid = grid
            body.addView(grid, Ui.matchWrap())
        }
        if (rules.isNotEmpty()) {
            body.addView(Ui.text(act, "SERIES RULES · " + rules.size, 13f, Ui.DIM, true).apply { setPadding(side, Ui.dp(act, 14), side, Ui.dp(act, 2)) }, Ui.matchWrap())
            rules.forEach { body.addView(ruleRow(it), Ui.matchWrap().apply { topMargin = Ui.dp(act, 6); leftMargin = side; rightMargin = side }) }
        }
        body.setPadding(0, 0, 0, Ui.dp(act, 56))
        scroll.post { scroll.scrollTo(0, keepAt) }
    }

    /** Recordings on the viewer's other devices: read-only cards, the state in the corner and the device's name under the title. */
    private fun otherDevices(side: Int) {
        val list = others.flatMap { o -> o.items.map { o to it } }.sortedWith(compareBy({ it.second.state != Rec.RECORDING }, { it.second.startMs }))
        if (list.isEmpty()) return
        body.addView(Ui.text(act, "ON YOUR OTHER DEVICES · " + list.size, 13f, Ui.DIM, true).apply { setPadding(side, Ui.dp(act, 14), side, Ui.dp(act, 2)) }, Ui.matchWrap())
        val grid = CardGrid.Flat(act); CardGrid.apply(grid, act, 118, 6, 28); CardGrid.flat(grid); grid.clipChildren = false
        val models = list.map { (dev, i) ->
            CardModel(if (i.poster.isNullOrEmpty()) i.title + (if (i.sub.isNotEmpty()) "\n" + i.sub else "") else i.title, i.poster, "on " + dev.name, payload = dev to i).also {
                it.badge = when (i.state) { Rec.RECORDING -> "● REC"; Rec.SCHEDULED -> clock(i.startMs); Rec.DONE -> "Saved"; else -> "Failed" }
            }
        }
        val ad = CardAdapter(CardKind.POSTER, models, lite, { }, { m -> (m.payload as? Pair<*, *>)?.let { p -> val dev = p.first as RecStatus.Other; val i = p.second as RecStatus.Item; otherDetails(dev, i) } })
        grid.adapter = CardGrid.fit(ad, act, 118)
        if (topGrid == null) topGrid = grid
        body.addView(grid, Ui.matchWrap())
    }

    internal fun otherStatus(dev: RecStatus.Other, i: RecStatus.Item): String = when (i.state) {
        Rec.RECORDING -> "Recording now on ${dev.name}, until " + SimpleDateFormat("h:mm a", Locale.getDefault()).format(i.stopMs)
        Rec.SCHEDULED -> "Scheduled on ${dev.name} for " + clock(i.startMs)
        Rec.DONE -> "Recorded on ${dev.name}"
        else -> "Did not record on ${dev.name}" + if (i.error.isNotEmpty()) ": " + i.error else ""
    }

    private fun otherDetails(dev: RecStatus.Other, i: RecStatus.Item) {
        val where = if (i.where.isNotEmpty()) "\nSaved to: " + i.where else ""
        val sent = i.id.startsWith("job-") && (i.state == Rec.RECORDING || i.state == Rec.SCHEDULED)   // a recording left on the account can be stopped from here, home or away
        val open = i.state == Rec.RECORDING || i.state == Rec.SCHEDULED
        if (!open) { Sheet.message(act, i.title, otherStatus(dev, i) + where, Sheet.Act("OK", true)); return }
        val stop = if (i.state == Rec.RECORDING) "Stop recording" else "Cancel recording"
        val told = { err: String? -> Pop.toast(act, err ?: if (i.state == Rec.RECORDING) "Stopping. Anything already saved stays." else "Cancelled", err != null); RecJobs.refresh { } }
        Sheet.message(act, i.title, otherStatus(dev, i) + where, Sheet.Act(stop, false) {
            if (sent) RecJobs.cancel(act, i.id.removePrefix("job-")) { told(it) } else RecJobs.stopOn(dev.id, i.id) { told(it) }   // sent through the account, or set up on that TV itself
        }, Sheet.Act("Keep", true))
    }

    private fun ruleRow(rule: RecRule): View {
        val c = act
        val v = Ui.hbox(c, 12).apply { setPadding(Ui.dp(c, 14), Ui.dp(c, 10), Ui.dp(c, 14), Ui.dp(c, 10)); Ui.rowStyle(c, this); isFocusable = true; isClickable = true }
        val mid = Ui.vbox(c)
        mid.addView(Ui.text(c, rule.title, 16f, Ui.TEXT, true, 1))
        mid.addView(Ui.text(c, "Every episode on " + rule.channelName + (if (rule.keepLast > 0) " · keeps the last ${rule.keepLast}" else ""), 13f, Ui.DIM, false, 1))
        v.addView(mid, LinearLayout.LayoutParams(0, -2, 1f))
        val open = {
            Sheet.menu(act, rule.title, "Records every episode on ${rule.channelName}", listOf(
                "Keep: " + (if (rule.keepLast == 0) "everything" else "the last ${rule.keepLast}") + "  (change)" to { rule.keepLast = listOf(0, 3, 5, 10).let { l -> l[(l.indexOf(rule.keepLast).coerceAtLeast(0) + 1) % l.size] }; RecRules.add(rule); RecRules.scan(act) },
                "Stop recording every episode" to { RecRules.remove(rule.id); Recs.all().filter { it.seriesId == rule.id && it.state == Rec.SCHEDULED }.forEach { RecService.delete(act, it) }; Pop.toast(act, "Stopped") }))
        }
        v.setOnClickListener { open() }; v.setOnLongClickListener { open(); true }
        return v
    }

    private fun play(r: Rec) {
        if (r.location.isEmpty()) { menu(r); return }
        // A saved film or episode opens its page (from there it plays, and the other episodes are one tap away); a recording just plays.
        if (!r.isRec && r.done && r.metaId.startsWith("tt")) { act.startActivity(android.content.Intent(act, tv.myliststv.launcher.screens.DetailsActivity::class.java).putExtra("meta", Json.metaToJson(Meta(r.metaId, r.metaType.ifEmpty { "movie" }, r.title, r.poster)))); return }
        Downloads.play(act, r)
    }

    private fun menu(r: Rec) {
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (r.done || r.state == Rec.RECORDING) items += "Play" to { play(r) }
        if (r.state == Rec.RECORDING) items += "Stop recording (keep what is saved)" to { RecService.stop(act, r); Pop.toast(act, "Stopped") }
        if (r.state == Rec.DOWNLOADING || r.state == Rec.QUEUED) items += "Cancel the download" to { RecService.delete(act, r); Pop.toast(act, "Cancelled") }
        if (r.state == Rec.SCHEDULED && !tv.myliststv.launcher.services.ExactAlarm.allowed(act)) items += "Allow exact alarms (so it starts on time)" to { tv.myliststv.launcher.services.ExactAlarm.open(act) }
        if (r.state == Rec.SCHEDULED) items += "Cancel the recording" to { RecService.delete(act, r); Pop.toast(act, "Cancelled") }
        if (r.state == Rec.FAILED) {
            if (!r.isRec) items += "Try again" to { r.state = Rec.QUEUED; r.error = ""; Recs.changed(); RecService.kick(act) }
            items += "Remove from the list" to { RecService.delete(act, r) }
        }
        if (r.done) {
            val here = RecStorage.resolve(act, r.target).id
            RecStorage.choices(act).filter { it.id != here }.forEach { p -> items += "Move to " + p.label to { Downloads.transfer(act, r, p.id, true) } }
            if (here != Rec.DEVICE) items += "Copy to this device" to { Downloads.transfer(act, r, Rec.DEVICE, false) }
            items += "Delete the file" to { Sheet.confirm(act, "Delete " + r.title + "?", "The file is deleted from " + where(r) + ".", "Delete", "Keep") { RecService.delete(act, r); Pop.toast(act, "Deleted") } }
        }
        Sheet.menu(act, r.title, status(r), items)
    }
}

/** How recordings and downloads are set up: how early and late a recording starts and ends, and where each is saved. */
object RecSettingsSheet {
    private val PRE = listOf(0, 1, 2, 5, 10, 15)
    private val POST = listOf(0, 5, 10, 15, 30, 60)
    private fun mins(v: Int) = if (v == 0) "On time" else "$v min"
    private fun next(list: List<Int>, v: Int) = list[(list.indexOf(v).let { if (it < 0) 0 else it } + 1) % list.size]

    fun show(act: Activity, changed: () -> Unit) {
        val s = Sheet(act, "Recordings and downloads", "Recordings start early and end late so nothing at the edges is missed.")
        fun fill() {
            val at = s.focusIndex(); s.clear()
            s.label("LIVE TV")
            s.card("Start early", "Before a show begins", mins(Recs.preMin)) { Recs.preMin = next(PRE, Recs.preMin); fill() }
            s.card("End late", "After a show should end", mins(Recs.postMin)) { Recs.postMin = next(POST, Recs.postMin); fill() }
            s.label("SPORTS")
            s.card("Start early", "Before a game starts", mins(Recs.sportsPreMin)) { Recs.sportsPreMin = next(listOf(5, 10, 15, 20, 30), Recs.sportsPreMin); fill() }
            s.card("End late", "For overtime and the wrap-up", mins(Recs.sportsPostMin)) { Recs.sportsPostMin = next(listOf(0, 15, 30, 45, 60, 90), Recs.sportsPostMin); fill() }
            s.label("SAVE TO")
            s.card("Recordings", "Place and folder", RecStorage.resolve(act, Recs.recTarget).label + "  ·  " + Recs.recFolder(RecStorage.resolve(act, Recs.recTarget).id)) { StorageSettings.saveTo(act, true) { fill() } }
            s.card("Downloads", "Place and folder", RecStorage.resolve(act, Recs.dlTarget).label + "  ·  " + Recs.dlFolder(RecStorage.resolve(act, Recs.dlTarget).id)) { StorageSettings.saveTo(act, false) { fill() } }
            s.card("Network shares", "Add, change or hide", SmbShares.all().size.toString()) { StorageSettings.shares(act) { fill() } }
            s.card("Drives on this box", "Show or hide on this page") { StorageSettings.local(act) { fill() } }
            s.card("Download over Wi-Fi only", null, if (Recs.dlWifiOnly) "On" else "Off", selected = Recs.dlWifiOnly) { Recs.dlWifiOnly = !Recs.dlWifiOnly; fill() }
            s.card("Done") { s.dismiss(); changed() }
            s.focusAt(at)
        }
        fill(); s.show(); s.focusAt(0)
    }
}
