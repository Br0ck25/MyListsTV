package tv.myliststv.launcher.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.view.inputmethod.InputMethodManager
import tv.myliststv.launcher.data.*

/**
 * Settings > Tracking, as in Nuvio: connect Trakt, Simkl and MDBList by a code, and pick where Library, Watch Progress and More Like This come from.
 * Back from any page under Tracking comes back to Tracking (not to Account): every sub-page returns here when it closes, however it closes.
 */
object TrackingSettings {
    fun show(act: Activity, changed: () -> Unit) {
        val s = Sheet(act, "Tracking", "Connect the services you already use. Anything you watch here is sent to every connected one.")
        for (svc in Tracking.Service.values()) {
            val sub = when { !Tracking.configured(svc) -> "Not set up in this build"; Tracking.connected(svc) -> "Connected" + Tracking.username(svc).let { if (it.isEmpty()) "" else " as $it" }; else -> "Not connected" }
            s.card(svc.label, sub) { s.dismiss(); if (Tracking.connected(svc)) account(act, svc, changed) else connect(act, svc, changed) }
        }
        if (Tracking.connectedAny()) {
            s.label("Where each page takes its data from")
            source(act, s, "Library", { Tracking.librarySource }, { Tracking.librarySource = it }, "library", changed)
            source(act, s, "Watch Progress", { Tracking.progressSource }, { Tracking.progressSource = it }, "progress", changed)
            source(act, s, "More Like This", { Tracking.relatedSource }, { Tracking.relatedSource = it }, "related", changed)
        }
        s.card("Done", highlighted = true) { s.dismiss() }
        s.show(); s.focusAt(0)
    }

    /** A way back to the Tracking page that runs once, whichever of the page's buttons or the Back key got there first. */
    private class Back(val act: Activity, val changed: () -> Unit) {
        private var done = false
        fun go() { if (!done) { done = true; Http.post { show(act, changed) } } }
        fun leave() { done = true }
        /** Back to Tracking even after [leave] (the page ended on its own: connected). */
        fun now() { done = true; Http.post { show(act, changed) } }
    }

    private fun source(act: Activity, s: Sheet, title: String, get: () -> String, set: (String) -> Unit, page: String, changed: () -> Unit) {
        val opts = Tracking.sourcesFor(page).let { if (get() in it) it else it + get() }
        s.card(title, null, Tracking.sourceLabel(get())) {
            s.dismiss()
            val b = Back(act, changed)
            Sheet.menu(act, title, "Where this page comes from.", opts.map { id -> (Tracking.sourceLabel(id) + if (id == get()) "  ✓" else "") to { set(id); changed(); b.go() } } + ("Back" to { b.go() })).onDismiss { b.go() }
        }
    }

    private fun account(act: Activity, svc: Tracking.Service, changed: () -> Unit) {
        val who = Tracking.username(svc).ifEmpty { "your account" }
        val b = Back(act, changed)
        val s = Sheet(act, svc.label, "Connected as $who. What you watch here is sent to ${svc.label}.")
        s.card("Disconnect", "This box forgets the account. Nothing in ${svc.label} changes.") {
            b.leave(); s.dismiss()
            val c = Back(act, changed)
            Sheet.confirm(act, "Disconnect ${svc.label}?", "Watching here will no longer be sent to ${svc.label}.", "Disconnect", "Keep connected") {
                Tracking.disconnect(svc)
                if (Tracking.librarySource == svc.id) Tracking.librarySource = "local"
                if (Tracking.progressSource == svc.id) Tracking.progressSource = "local"
                if (Tracking.relatedSource == svc.id) Tracking.relatedSource = "local"
                changed(); c.go()
            }.onDismiss { c.go() }
        }
        s.card("Back", highlighted = true) { s.dismiss() }
        s.onDismiss { b.go() }
        s.show(); s.focusAt(1)
    }

    private fun open(act: Activity, url: String) { try { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) { Pop.toast(act, "No browser to open that", true) } }

    private fun message(act: Activity, title: String, text: String, changed: () -> Unit, retry: (() -> Unit)?) {
        val b = Back(act, changed)
        val acts = ArrayList<Sheet.Act>()
        if (retry != null) acts += Sheet.Act("Try again", true) { b.leave(); retry() }
        acts += Sheet.Act("Back", retry == null) { b.go() }
        Sheet.message(act, title, text, *acts.toTypedArray()).onDismiss { b.go() }
    }

    /** MDBList without an OAuth app: the viewer pastes the API key from mdblist.com (Preferences). */
    private fun keyEntry(act: Activity, changed: () -> Unit) {
        val b = Back(act, changed)
        val s = Sheet(act, "Connect MDBList", "Paste your API key from mdblist.com (Preferences, then API). It stays on this box, encrypted.")
        lateinit var go: android.view.View
        val key = s.field("API key") { (act.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(null, 0); go.requestFocus() }
        if (Phone.isPhone(act)) s.card("Open mdblist.com") { open(act, "https://mdblist.com/preferences/") }
        go = s.card("Connect", highlighted = true) {
            val k = key.text.toString().trim()
            if (k.isEmpty()) { Pop.toast(act, "Paste the key first", true); return@card }
            b.leave(); s.dismiss(); Pop.toast(act, "Checking the key…")
            Tracking.saveKey(k) { err -> if (err == null) { Pop.toast(act, "MDBList connected"); changed() }; if (err == null) b.now() else message(act, "Could not connect", err, changed) { keyEntry(act, changed) } }
        }
        s.card("Cancel") { s.dismiss() }
        s.onDismiss { b.go() }
        s.show(); key.requestFocus()
    }

    private fun connect(act: Activity, svc: Tracking.Service, changed: () -> Unit) {
        if (!Tracking.configured(svc)) { message(act, svc.label, "This build has no ${svc.label} app id yet.", changed, null); return }
        Pop.toast(act, "Getting a code from ${svc.label}…")
        Tracking.start(svc) { session, err ->
            if (session == null) {
                if (err == Tracking.NEED_KEY) keyEntry(act, changed) else message(act, "Could not start", err ?: "Try again", changed) { connect(act, svc, changed) }
                return@start
            }
            val b = Back(act, changed)
            val s = Sheet(act, "Connect ${svc.label}", "On your phone or computer open ${session.url.removePrefix("https://")} and enter this code. Or scan the picture.")
            s.image(Qr.bitmap(session.urlWithCode, Ui.dp(act, 190)), session.url.removePrefix("https://"))
            s.text(session.userCode)
            var open = true
            if (Phone.isPhone(act)) s.card("Open ${session.url.removePrefix("https://")}", "The code is filled in for you.", highlighted = true) { open(act, session.urlWithCode) }
            s.card("Cancel") { s.dismiss() }
            s.onDismiss { open = false; b.go() }
            s.show(); s.focusAt(0)
            fun end(after: () -> Unit) { open = false; b.leave(); s.dismiss(); after() }
            fun loop(wait: Long): Unit = Http.postDelayed(wait) {
                if (!open) return@postDelayed
                Http.background {
                    val r = Tracking.poll(session)
                    Http.post {
                        if (!open) return@post
                        when (r) {
                            is Tracking.Poll.Pending -> loop(session.intervalMs)
                            is Tracking.Poll.Slow -> loop(r.intervalMs)
                            is Tracking.Poll.Done -> end { Pop.toast(act, "${svc.label} connected"); changed(); b.now() }
                            is Tracking.Poll.Expired -> end { message(act, "Code expired", "Ask for a new one.", changed) { connect(act, svc, changed) } }
                            is Tracking.Poll.Denied -> end { message(act, "Not allowed", "${svc.label} said no.", changed, null) }
                            is Tracking.Poll.Failed -> end { message(act, "Could not connect", r.why, changed) { connect(act, svc, changed) } }
                        }
                    }
                }
            }
            loop(session.intervalMs)
        }
    }
}
