package tv.myliststv.launcher.ui

import android.app.Activity
import android.view.inputmethod.InputMethodManager
import tv.myliststv.launcher.data.*

/** Settings for the Nuvio account: sign in with its email and password (sent once, never kept), pick which of its profiles this profile follows, then keep it in step. */
object NuvioSettings {
    fun show(act: Activity, changed: () -> Unit) { if (NuvioApi.signedIn()) account(act, changed) else signIn(act, changed) }

    private fun signIn(act: Activity, changed: () -> Unit) {
        val s = Sheet(act, "Sign in to Nuvio", "Use your Nuvio email and password. Your add-ons, library and what you have watched come here, and what you save or watch here goes back. My Lists is not needed.")
        lateinit var pass: android.widget.EditText; lateinit var go: android.view.View
        val email = s.field("Email") { pass.requestFocus() }
        pass = s.field("Password", password = true) {
            (act.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(pass.windowToken, 0); go.requestFocus()
        }
        go = s.card("Sign in", highlighted = true) {
            val e = email.text.toString().trim(); val p = pass.text.toString()
            if (e.isEmpty() || p.isEmpty()) { Pop.toast(act, "Both the email and the password are needed", true); return@card }
            s.dismiss(); Pop.toast(act, "Signing in to Nuvio…")
            NuvioSync.signIn(e, p) { err, profiles ->
                if (err != null) Sheet.message(act, "Could not sign in", err, Sheet.Act("Try again", true) { signIn(act, changed) }, Sheet.Act("Cancel"))
                else if (profiles.size <= 1) start(act, profiles.firstOrNull()?.first ?: 1, changed)
                else Sheet.menu(act, "Which Nuvio profile?", "This profile will follow the one you pick.", profiles.map { (i, name) -> name to { start(act, i, changed) } })
            }
        }
        s.card("Cancel") { s.dismiss() }
        s.show(); email.requestFocus()
    }

    private fun start(act: Activity, profile: Int, changed: () -> Unit) {
        Pop.toast(act, "Bringing your Nuvio account in…")
        NuvioSync.choose(profile) { summary -> Http.post { Pop.toast(act, "Nuvio: $summary"); changed() } }
        changed()
    }

    private fun account(act: Activity, changed: () -> Unit) {
        val s = Sheet(act, "Nuvio", "Signed in as ${NuvioApi.email()} (profile ${NuvioApi.profile()}). Titles you save, mark watched or stop part way here go to your Nuvio account, and the other way round.")
        s.card("Sync now", "Add-ons, library, watched and Continue Watching") {
            s.dismiss(); Pop.toast(act, "Syncing with Nuvio…")
            NuvioSync.pull { summary -> Http.post { Pop.toast(act, "Nuvio: $summary"); changed() } }
        }
        s.card("Sign out", "This box forgets the account. Nothing in your Nuvio account changes.") {
            s.dismiss()
            Sheet.menu(act, "Sign out of Nuvio?", "Stopping the sync does not change your Nuvio account.", listOf(
                "Sign out and clear what came from it" to { ProviderCleanup.nuvio(); changed() },
                "Sign out, keep everything here" to { NuvioSync.signOut(); changed() },
                "Cancel" to { },
            ))
        }
        s.card("Done", highlighted = true) { s.dismiss() }
        s.show(); s.focusAt(0)
    }
}
