package tv.myliststv.launcher.ui

import android.app.Activity
import android.view.inputmethod.InputMethodManager
import tv.myliststv.launcher.data.*

/** Settings for the Stremio account: sign in with the email and password of a Stremio account (the password is sent once, never kept), then keep it in step. */
object StremioSettings {
    fun show(act: Activity, changed: () -> Unit) { if (StremioApi.signedIn()) account(act, changed) else signIn(act, changed) }

    private fun signIn(act: Activity, changed: () -> Unit) {
        val s = Sheet(act, "Sign in to Stremio", "Use your Stremio email and password. Your add-ons, your library and what you have watched come here, and what you save or watch here goes back. My Lists is not needed.")
        lateinit var pass: android.widget.EditText; lateinit var go: android.view.View
        val email = s.field("Email") { pass.requestFocus() }
        pass = s.field("Password", password = true) {
            (act.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(pass.windowToken, 0); go.requestFocus()
        }
        go = s.card("Sign in", highlighted = true) {
            val e = email.text.toString().trim(); val p = pass.text.toString()
            if (e.isEmpty() || p.isEmpty()) { Pop.toast(act, "Both the email and the password are needed", true); return@card }
            s.dismiss(); Pop.toast(act, "Signing in to Stremio…")
            StremioSync.signIn(e, p) { err ->
                if (err == null) { Pop.toast(act, "Signed in. Bringing your Stremio account in…"); changed(); reloadNote(act) }
                else Sheet.message(act, "Could not sign in", err, Sheet.Act("Try again", true) { signIn(act, changed) }, Sheet.Act("Cancel"))
            }
        }
        s.card("Cancel") { s.dismiss() }
        s.show(); email.requestFocus()
    }

    private fun reloadNote(act: Activity) { Pop.toast(act, "Add-ons and your library will appear in a moment") }

    private fun account(act: Activity, changed: () -> Unit) {
        val s = Sheet(act, "Stremio", "Signed in as ${StremioApi.email()}. Titles you save, mark watched or stop part way here go to your Stremio account, and the other way round.")
        s.card("Sync now", "Add-ons, library, watched and Continue Watching") {
            s.dismiss(); Pop.toast(act, "Syncing with Stremio…")
            StremioSync.pull(true) { summary -> Http.post { Pop.toast(act, "Stremio: $summary"); changed() } }
        }
        s.card("Sign out", "This box forgets the account. Nothing in your Stremio account changes.") {
            s.dismiss()
            Sheet.menu(act, "Sign out of Stremio?", "Stopping the sync does not change your Stremio account.", listOf(
                "Sign out and clear what came from it" to { ProviderCleanup.stremio(); changed() },
                "Sign out, keep everything here" to { StremioSync.signOut(); changed() },
                "Cancel" to { },
            ))
        }
        s.card("Done", highlighted = true) { s.dismiss() }
        s.show(); s.focusAt(0)
    }
}
