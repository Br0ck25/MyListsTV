package tv.myliststv.launcher.ui

import android.app.Activity
import tv.myliststv.launcher.data.*

/** Settings > Tracking, as in Nuvio: connect Trakt, Simkl and MDBList by a code, and pick where Library, Watch Progress and More Like This come from. */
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

    private fun source(act: Activity, s: Sheet, title: String, get: () -> String, set: (String) -> Unit, page: String, changed: () -> Unit) {
        val opts = Tracking.sourcesFor(page).let { if (get() in it) it else it + get() }
        s.card(title, null, Tracking.sourceLabel(get())) {
            s.dismiss()
            Sheet.menu(act, title, "Where this page comes from.", opts.map { id -> (Tracking.sourceLabel(id) + if (id == get()) "  ✓" else "") to { set(id); changed(); show(act, changed) } } + ("Back" to { show(act, changed) }))
        }
    }

    private fun account(act: Activity, svc: Tracking.Service, changed: () -> Unit) {
        val who = Tracking.username(svc).ifEmpty { "your account" }
        val s = Sheet(act, svc.label, "Connected as $who. What you watch here is sent to ${svc.label}.")
        s.card("Disconnect", "This box forgets the account. Nothing in ${svc.label} changes.") {
            s.dismiss()
            Sheet.confirm(act, "Disconnect ${svc.label}?", "Watching here will no longer be sent to ${svc.label}.", "Disconnect", "Keep connected") {
                Tracking.disconnect(svc)
                for (p in listOf("library", "progress", "related")) if (when (p) { "library" -> Tracking.librarySource; "progress" -> Tracking.progressSource; else -> Tracking.relatedSource } == svc.id) when (p) { "library" -> Tracking.librarySource = "local"; "progress" -> Tracking.progressSource = "local"; else -> Tracking.relatedSource = "local" }
                changed(); show(act, changed)
            }
        }
        s.card("Back", highlighted = true) { s.dismiss(); show(act, changed) }
        s.show(); s.focusAt(1)
    }

    private fun connect(act: Activity, svc: Tracking.Service, changed: () -> Unit) {
        if (!Tracking.configured(svc)) { Sheet.message(act, svc.label, "This build has no ${svc.label} app id yet.", Sheet.Act("OK", true) { show(act, changed) }); return }
        Pop.toast(act, "Getting a code from ${svc.label}…")
        Tracking.start(svc) { session, err ->
            if (session == null) { Sheet.message(act, "Could not start", err ?: "Try again", Sheet.Act("Try again", true) { connect(act, svc, changed) }, Sheet.Act("Cancel") { show(act, changed) }); return@start }
            val s = Sheet(act, "Connect ${svc.label}", "On your phone or computer open ${session.url.removePrefix("https://")} and enter this code. Or scan the picture.")
            s.image(Qr.bitmap(session.urlWithCode, Ui.dp(act, 190)), session.url.removePrefix("https://"))
            s.text(session.userCode)
            var open = true
            s.card("Cancel") { s.dismiss() }
            s.onDismiss { open = false }
            s.show(); s.focusAt(0)
            fun loop(wait: Long): Unit = Http.postDelayed(wait) {
                if (!open) return@postDelayed
                Http.background {
                    val r = Tracking.poll(session)
                    Http.post {
                        if (!open) return@post
                        when (r) {
                            is Tracking.Poll.Pending -> loop(session.intervalMs)
                            is Tracking.Poll.Slow -> loop(r.intervalMs)
                            is Tracking.Poll.Done -> { open = false; s.dismiss(); Pop.toast(act, "${svc.label} connected"); changed(); show(act, changed) }
                            is Tracking.Poll.Expired -> { open = false; s.dismiss(); Sheet.message(act, "Code expired", "Ask for a new one.", Sheet.Act("New code", true) { connect(act, svc, changed) }, Sheet.Act("Cancel") { show(act, changed) }) }
                            is Tracking.Poll.Denied -> { open = false; s.dismiss(); Sheet.message(act, "Not allowed", "${svc.label} said no.", Sheet.Act("OK", true) { show(act, changed) }) }
                            is Tracking.Poll.Failed -> { open = false; s.dismiss(); Sheet.message(act, "Could not connect", r.why, Sheet.Act("Try again", true) { connect(act, svc, changed) }, Sheet.Act("Cancel") { show(act, changed) }) }
                        }
                    }
                }
            }
            loop(session.intervalMs)
        }
    }
}
