package tv.myliststv.launcher.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import tv.myliststv.launcher.data.*

/**
 * Settings > Tracking, as in Nuvio: connect Trakt, Simkl and MDBList by a code, and pick where Library, Watch Progress and More Like This come from.
 * The Tracking page stays open under every page that opens from it, so Back lands on it exactly where it was, and a change redraws its rows in place
 * (the same focused row, no slide, no jump to the top). Keep new sub-pages to that rule: open over the parent, redraw the parent with [Page.fill].
 */
object TrackingSettings {
    private class Page(val act: Activity, val changed: () -> Unit) {
        lateinit var sheet: Sheet
        /** Redraws the rows where they stand, with the focus on the row that had it. */
        fun fill() {
            val s = sheet; val at = s.focusIndex(); s.clear()
            for (svc in Tracking.Service.values()) {
                val sub = when { !Tracking.configured(svc) -> "Not set up in this build"; Tracking.connected(svc) -> "Connected" + Tracking.username(svc).let { if (it.isEmpty()) "" else " as $it" }; else -> "Not connected" }
                s.card(svc.label, sub) { if (Tracking.connected(svc)) account(this, svc) else connect(this, svc) }
            }
            if (Tracking.connectedAny()) {
                s.label("Where each page takes its data from")
                source(this, "Library", { Tracking.librarySource }, { Tracking.librarySource = it }, "library")
                source(this, "Watch Progress", { Tracking.progressSource }, { Tracking.progressSource = it }, "progress")
                source(this, "More Like This", { Tracking.relatedSource }, { Tracking.relatedSource = it }, "related")
            }
            s.card("Done", highlighted = true) { s.dismiss() }
            s.focusAt(at)
        }
        /** Something changed under this page: redraw it and tell Settings. */
        fun again() { fill(); changed() }
    }

    fun show(act: Activity, changed: () -> Unit) {
        val p = Page(act, changed)
        p.sheet = Sheet(act, "Tracking", "Connect the services you already use. Anything you watch here is sent to every connected one.")
        p.fill(); p.sheet.show(); p.sheet.focusAt(0)
    }

    private fun source(p: Page, title: String, get: () -> String, set: (String) -> Unit, page: String) {
        val opts = Tracking.sourcesFor(page).let { if (get() in it) it else it + get() }
        p.sheet.card(title, null, Tracking.sourceLabel(get())) {
            Sheet.menu(p.act, title, "Where this page comes from.", opts.map { id -> (Tracking.sourceLabel(id) + if (id == get()) "  ✓" else "") to { set(id); p.again() } } + ("Back" to { }))
        }
    }

    private fun account(p: Page, svc: Tracking.Service) {
        val who = Tracking.username(svc).ifEmpty { "your account" }
        val s = Sheet(p.act, svc.label, "Connected as $who. What you watch here is sent to ${svc.label}.")
        s.card("Disconnect", "This box forgets the account. Nothing in ${svc.label} changes.") {
            s.dismiss()
            Sheet.confirm(p.act, "Disconnect ${svc.label}?", "Watching here will no longer be sent to ${svc.label}.", "Disconnect", "Keep connected") {
                Tracking.disconnect(svc)
                if (Tracking.librarySource == svc.id) Tracking.librarySource = "local"
                if (Tracking.progressSource == svc.id) Tracking.progressSource = "local"
                if (Tracking.relatedSource == svc.id) Tracking.relatedSource = "local"
                p.again()
            }
        }
        s.card("Back", highlighted = true) { s.dismiss() }
        s.show(); s.focusAt(1)
    }

    private fun openUrl(act: Activity, url: String) { try { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) { Pop.toast(act, "No browser to open that", true) } }

    private fun message(p: Page, title: String, text: String, retry: (() -> Unit)?) {
        val acts = ArrayList<Sheet.Act>()
        if (retry != null) acts += Sheet.Act("Try again", true) { retry() }
        acts += Sheet.Act("Back", retry == null)
        Sheet.message(p.act, title, text, *acts.toTypedArray())
    }

    /** MDBList without an OAuth app: the viewer pastes the API key from mdblist.com (Preferences). */
    private fun keyEntry(p: Page) {
        val act = p.act
        val s = Sheet(act, "Connect MDBList", "Paste your API key from mdblist.com (Preferences, then API). It stays on this box, encrypted.")
        lateinit var go: android.view.View
        val key = s.field("API key") { go.requestFocus() }
        if (Phone.isPhone(act)) s.card("Open mdblist.com") { openUrl(act, "https://mdblist.com/preferences/") }
        go = s.card("Connect", highlighted = true) {
            val k = key.text.toString().trim()
            if (k.isEmpty()) { Pop.toast(act, "Paste the key first", true); return@card }
            s.dismiss(); Pop.toast(act, "Checking the key…")
            Tracking.saveKey(k) { err -> if (err == null) { Pop.toast(act, "MDBList connected"); p.again() } else message(p, "Could not connect", err) { keyEntry(p) } }
        }
        s.card("Cancel") { s.dismiss() }
        s.show(); key.requestFocus()
    }

    private fun connect(p: Page, svc: Tracking.Service) {
        val act = p.act
        if (!Tracking.configured(svc)) { message(p, svc.label, "This build has no ${svc.label} app id yet.", null); return }
        Pop.toast(act, "Getting a code from ${svc.label}…")
        Tracking.start(svc) { session, err ->
            if (session == null) {
                if (err == Tracking.NEED_KEY) keyEntry(p) else message(p, "Could not start", err ?: "Try again") { connect(p, svc) }
                return@start
            }
            val s = Sheet(act, "Connect ${svc.label}", "On your phone or computer open ${session.url.removePrefix("https://")} and enter this code. Or scan the picture.")
            s.image(Qr.bitmap(session.urlWithCode, Ui.dp(act, 190)), session.url.removePrefix("https://"))
            s.text(session.userCode)
            var waiting = true
            if (Phone.isPhone(act)) s.card("Open ${session.url.removePrefix("https://")}", "The code is filled in for you.", highlighted = true) { openUrl(act, session.urlWithCode) }
            s.card("Cancel") { s.dismiss() }
            s.onDismiss { waiting = false }
            s.show(); s.focusAt(0)
            fun end(after: () -> Unit) { waiting = false; s.dismiss(); after() }
            fun loop(wait: Long): Unit = Http.postDelayed(wait) {
                if (!waiting) return@postDelayed
                Http.background {
                    val r = Tracking.poll(session)
                    Http.post {
                        if (!waiting) return@post
                        when (r) {
                            is Tracking.Poll.Pending -> loop(session.intervalMs)
                            is Tracking.Poll.Slow -> loop(r.intervalMs)
                            is Tracking.Poll.Done -> end { Pop.toast(act, "${svc.label} connected"); p.again() }
                            is Tracking.Poll.Expired -> end { message(p, "Code expired", "Ask for a new one.") { connect(p, svc) } }
                            is Tracking.Poll.Denied -> end { message(p, "Not allowed", "${svc.label} said no.", null) }
                            is Tracking.Poll.Failed -> end { message(p, "Could not connect", r.why) { connect(p, svc) } }
                        }
                    }
                }
            }
            loop(session.intervalMs)
        }
    }
}
