package tv.myliststv.launcher.data

import org.json.JSONObject

/**
 * "Sync now" in Settings, Account: reads what the account holds (addons, shares, Library), sets this box in step with it as a launch would, and says in plain words what
 * each side has, so a list that did not arrive can be told apart from one the account never received.
 */
object SyncNow {
    private const val ORIGIN = "https://mylistsaddon.com/api/nuvio-tv"

    private fun ask(path: String): Triple<Int, JSONObject?, String> {
        val body = JSONObject().put("action", "get").put("targetId", Pairing.targetOf(Prefs.accountLink)).toString()
        val (code, text) = Http.send("POST", "$ORIGIN/$path", body)
        return Triple(code, try { JSONObject(text) } catch (_: Exception) { null }, text)
    }

    internal fun said(what: String, code: Int, o: JSONObject?): String {
        if (code in 200..299 && o != null) return ""
        val why = o?.optString("error").orEmpty()
        return if (code == 404 || code == 401) "$what: the account does not know this sign-in any more. Sign out and in again." else "$what: ${why.ifEmpty { "no answer (HTTP $code)" }}"
    }

    /** [done] gets the report on the main thread. */
    fun run(done: (String) -> Unit) {
        if (Prefs.accountLink.isEmpty()) { done("Not signed in."); return }
        Http.background {
            val lines = ArrayList<String>()
            try {
                val (sc, so, _) = ask("setup"); val (hc, ho, _) = ask("shares"); val (lc, lo, _) = ask("library")
                listOf(said("Addons", sc, so), said("Shares", hc, ho), said("Library", lc, lo)).filter { it.isNotEmpty() }.let { lines += it }
                if (lines.isEmpty()) {
                    // Bring this box in step first, then count both sides.
                    ShareSync.joinAgain()   // a list that came up short (or was cut down by an older version) is joined again from this box's copy
                    SetupSync.pull { AddonStore.needsRefresh = true }; Library.pull { }
                    Thread.sleep(2_500)
                    val accAddons = so?.optJSONArray("addons")?.length() ?: 0; val accShares = ho?.optJSONArray("shares")?.length() ?: 0; val accLib = lo?.optJSONArray("items")?.length() ?: 0
                    lines += "Account: $accAddons addons, $accShares shares, $accLib in Library."
                    lines += "This box: ${AddonStore.saved().size} addons, ${SmbShares.all().size} shares, ${Library.all().size} in Library."
                    if (accShares == 0 && SmbShares.all().isNotEmpty()) lines += "The account has no shares: this box's will be sent now."
                    if (accShares == 0 && SmbShares.all().isEmpty()) lines += "No share is saved on the account yet. Add one on the box that has them (Settings, Downloads & Storage)."
                }
            } catch (e: Exception) { lines += "Could not reach My Lists: ${e.message ?: "no connection"}" }
            Http.post { done(lines.joinToString("\n")) }
        }
    }
}
