package tv.myliststv.launcher.ui

import android.app.Activity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import tv.myliststv.launcher.data.*
import tv.myliststv.launcher.services.RecService
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * "Downloads" as a page: what is recording now, what is scheduled, what is downloading, and what is saved (recordings and downloads, on this device, a USB drive
 * or a network share). OK plays a saved one; holding OK (or a tap on a running one) opens its menu: stop, delete, try again, or copy it to this device.
 * The list follows the recordings and downloads as they change.
 */
class DownloadsScreen(private val act: Activity) {
    private val body = Ui.vbox(act)
    private val scroll = ScrollView(act).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; addView(body) }
    private val buttons = Ui.hbox(act, 8)
    private var shownSig = ""
    private val listener: () -> Unit = { if (running) redraw(false) }
    private var running = false

    val view: View = Ui.vbox(act).also {
        val side = Ui.dp(act, Phone.edge(act, 48))
        buttons.setPadding(side, Ui.dp(act, 12), side, Ui.dp(act, 4))
        it.addView(android.widget.HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(buttons) }, Ui.matchWrap())
        body.setPadding(side, Ui.dp(act, 4), side, Ui.dp(act, 56))
        it.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    fun start() {
        running = true
        buttons.removeAllViews()
        buttons.addView(Ui.button(act, "Settings") { RecSettingsSheet.show(act) { redraw(true) } })
        Recs.listen(listener)
        redraw(true)
    }

    fun stop() { running = false; Recs.unlisten(listener) }

    private fun clock(ms: Long) = SimpleDateFormat("EEE h:mm a", Locale.getDefault()).format(ms)

    private fun status(r: Rec): String = when (r.state) {
        Rec.RECORDING -> "Recording · " + VideoFiles.sizeText(r.bytes).ifEmpty { "starting" } + " · until " + SimpleDateFormat("h:mm a", Locale.getDefault()).format(r.stopMs)
        Rec.SCHEDULED -> "Scheduled · " + clock(r.startMs)
        Rec.QUEUED -> "Waiting to download"
        Rec.DOWNLOADING -> if (r.total > 0) "Downloading · ${(r.bytes * 100 / r.total).coerceIn(0, 100)}%  ·  " + VideoFiles.sizeText(r.bytes) else "Downloading · " + VideoFiles.sizeText(r.bytes)
        Rec.FAILED -> "Failed" + (if (r.error.isNotEmpty()) ": " + r.error else "")
        else -> listOf(VideoFiles.sizeText(r.bytes), where(r)).filter { it.isNotEmpty() }.joinToString(" · ")
    }

    private fun where(r: Rec): String = RecStorage.choices(act).firstOrNull { it.id == r.target }?.label ?: if (r.target.startsWith("smb:")) "Network share" else if (r.target.startsWith("usb:")) "USB drive" else "This device"

    private fun redraw(force: Boolean) {
        val all = Recs.all().sortedByDescending { it.createdAt }
        // Only when something shown has changed: a download reports every second and a rebuild would take the focus away.
        val sig = all.joinToString("|") { it.id + it.state + (it.bytes / (1 shl 20)) + it.error + it.title }
        if (!force && sig == shownSig) return
        shownSig = sig
        val focused = (0 until body.childCount).firstOrNull { body.getChildAt(it).hasFocus() } ?: -1
        body.removeAllViews()
        if (all.isEmpty()) body.addView(Ui.text(act, "Nothing here yet. Record a show from Live TV or a game from Sports, or download a movie or episode from its page.", 14f, Ui.DIM, false, 4).apply { setPadding(0, Ui.dp(act, 16), 0, 0) }, Ui.matchWrap())
        fun section(title: String, list: List<Rec>) {
            if (list.isEmpty()) return
            body.addView(Ui.text(act, title.uppercase() + " · " + list.size, 13f, Ui.DIM, true), Ui.matchWrap().apply { topMargin = Ui.dp(act, 14); bottomMargin = Ui.dp(act, 4); leftMargin = Ui.dp(act, 4) })
            list.forEach { body.addView(row(it), Ui.matchWrap().apply { topMargin = Ui.dp(act, 6) }) }
        }
        section("Recording now", all.filter { it.isRec && it.state == Rec.RECORDING })
        section("Scheduled", all.filter { it.isRec && it.state == Rec.SCHEDULED }.sortedBy { it.startMs })
        section("Downloading", all.filter { !it.isRec && (it.live || it.waiting) })
        section("Failed", all.filter { it.state == Rec.FAILED })
        section("Recordings", all.filter { it.isRec && it.done })
        section("Downloads", all.filter { !it.isRec && it.done })
        if (focused >= 0) body.getChildAt(focused.coerceAtMost(body.childCount - 1))?.let { if (it.isFocusable) it.requestFocus() }
    }

    private fun row(r: Rec): View {
        val c = act
        val v = Ui.hbox(c, 12).apply { setPadding(Ui.dp(c, 14), Ui.dp(c, 10), Ui.dp(c, 14), Ui.dp(c, 10)); Ui.rowStyle(c, this); isFocusable = true; isClickable = true }
        val mid = Ui.vbox(c)
        mid.addView(Ui.text(c, r.title, 16f, Ui.TEXT, true, 1))
        mid.addView(Ui.text(c, listOf(r.sub).filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { if (r.isRec) "Recording" else "Download" }, 13f, Ui.DIM, false, 1))
        mid.addView(Ui.text(c, status(r), 13f, when (r.state) { Rec.FAILED -> Ui.BAD; Rec.RECORDING -> Ui.BAD; Rec.DONE -> Ui.TEXT2; else -> Ui.ACCENT }, false, 2))
        v.addView(mid, LinearLayout.LayoutParams(0, -2, 1f))
        v.setOnClickListener { if (r.done || r.state == Rec.RECORDING) play(r) else menu(r) }
        v.setOnLongClickListener { menu(r); true }
        return v
    }

    private fun play(r: Rec) { if (r.location.isEmpty()) menu(r) else Downloads.play(act, r) }

    private fun menu(r: Rec) {
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (r.done || r.state == Rec.RECORDING) items += "Play" to { play(r) }
        if (r.state == Rec.RECORDING) items += "Stop recording (keep what is saved)" to { RecService.stop(act, r); Pop.toast(act, "Stopped") }
        if (r.state == Rec.DOWNLOADING || r.state == Rec.QUEUED) items += "Cancel the download" to { RecService.delete(act, r); Pop.toast(act, "Cancelled") }
        if (r.state == Rec.SCHEDULED) items += "Cancel the recording" to { RecService.delete(act, r); Pop.toast(act, "Cancelled") }
        if (r.state == Rec.FAILED) {
            if (!r.isRec) items += "Try again" to { r.state = Rec.QUEUED; r.error = ""; Recs.changed(); RecService.kick(act) }
            items += "Remove from the list" to { RecService.delete(act, r) }
        }
        if (r.done) {
            if (r.target != Rec.DEVICE) items += "Download to this device" to { Downloads.copyHere(act, r) }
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
            val places = RecStorage.choices(act)
            fun name(id: String) = (places.firstOrNull { it.id == id } ?: places.first()).label
            fun cycle(id: String) = places[(places.indexOfFirst { it.id == id }.coerceAtLeast(0) + 1) % places.size].id
            s.label("SAVE TO")
            s.card("Recordings", "Where new recordings go", name(Recs.recTarget)) { Recs.recTarget = cycle(Recs.recTarget); fill() }
            s.card("Downloads", "Where movies and episodes go", name(Recs.dlTarget)) { Recs.dlTarget = cycle(Recs.dlTarget); fill() }
            s.card("Download over Wi-Fi only", null, if (Recs.dlWifiOnly) "On" else "Off", selected = Recs.dlWifiOnly) { Recs.dlWifiOnly = !Recs.dlWifiOnly; fill() }
            s.card("Done") { s.dismiss(); changed() }
            s.focusAt(at)
        }
        fill(); s.show(); s.focusAt(0)
    }
}
