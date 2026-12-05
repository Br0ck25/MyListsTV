package tv.myliststv.launcher.data

import android.os.Handler
import android.os.Looper
import org.json.JSONObject

/**
 * Sign in with a code. Uses the pairing flow My Lists already runs for TV launchers: the TV asks for a code, the owner
 * opens the link page on a phone and signs in there, and the TV's poll then returns the owner's personal addon link.
 * Signing in swaps the default My Lists addon for that link, so Home shows the owner's own lists.
 */
object Pairing {
    private const val ORIGIN = "https://mylistsaddon.com"
    data class Start(val deviceCode: String, val userCode: String)

    fun parseStart(text: String): Start? = try {
        JSONObject(text).takeIf { it.optBoolean("ok") }?.let { Start(it.getString("deviceCode"), it.getString("userCode")) }
    } catch (_: Exception) { null }

    /** The personal addon link once the phone has approved, else null (still waiting). */
    fun parsePoll(text: String): String? = try {
        JSONObject(text).takeIf { it.optString("status") == "authenticated" }?.optString("manifestUrl")?.ifEmpty { null }
    } catch (_: Exception) { null }

    /** The account name in the poll answer, or empty. */
    fun parseUser(text: String): String = try { JSONObject(text).optString("username") } catch (_: Exception) { "" }

    /** The page to open on the phone, and the same as a full link (for the QR code). */
    fun linkUrl(s: Start) = "mylistsaddon.com/link?code=${s.userCode}"
    fun linkFull(s: Start) = "https://" + linkUrl(s)

    /** [cb] gets the code, or null and a short reason (no network, or My Lists answering with something else, such as a redirect). */
    fun start(cb: (Start?, String?) -> Unit) = Http.background {
        var why: String? = null
        val s = try {
            val (status, body) = Http.send("POST", "$ORIGIN/api/nuvio-tv/device/code", "")
            parseStart(body).also { if (it == null) why = reason(status) }
        } catch (_: Exception) { why = "Could not reach My Lists. Check your network."; null }
        Http.post { cb(s, why) }
    }

    /**
     * Signs in with the account's username and key (or password) instead of a phone: the same claim the website's Link page makes for [userCode].
     * [cb] gets null when it worked (the poll then returns the link), else a short reason. The key is sent once, to My Lists, and never kept.
     */
    fun claim(userCode: String, username: String, key: String, cb: (String?) -> Unit) = Http.background {
        val err = try {
            val body = JSONObject().put("userCode", userCode).put("creatorName", username.trim()).put("creatorKey", key).toString()
            val (status, text) = Http.send("POST", "$ORIGIN/api/nuvio-tv/device/claim", body)
            val o = try { JSONObject(text) } catch (_: Exception) { null }
            if (o?.optBoolean("ok") == true) null
            else o?.optString("error")?.ifEmpty { null } ?: reason(status)
        } catch (_: Exception) { "Could not reach My Lists. Check your network." }
        Http.post { cb(err) }
    }

    fun reason(status: Int) = if (status in 300..399) "mylistsaddon.com answered with a redirect (HTTP $status) instead of the sign-in service. The site's address may be set up wrongly; check its Cloudflare rules."
        else "My Lists answered with an error (HTTP $status). Try again in a moment."

    /** One sign-in wait, with its own off switch: a new wait or [cancel] turns the old one off. */
    internal class Waiting(val s: Start, val done: (String?, String) -> Unit) { val end = System.currentTimeMillis() + 10 * 60_000; @Volatile var off = false }
    @Volatile internal var waiting: Waiting? = null

    fun cancel() { waiting?.off = true; waiting = null }

    /** Checks every 3 seconds for up to 10 minutes. [done] gets the addon link and the account name, or a null link if the code expired. Nothing after [cancel]. */
    fun poll(s: Start, done: (String?, String) -> Unit) { cancel(); val w = Waiting(s, done); waiting = w; check(w) }

    /** One check; the next is a timer, not a thread kept asleep. */
    private fun check(w: Waiting): Unit = Http.background {
        if (w.off) return@background
        var link: String? = null; var user = ""; var gone = false
        try {
            val (status, body) = Http.send("GET", "$ORIGIN/api/nuvio-tv/device/poll?deviceCode=${w.s.deviceCode}", null)
            gone = status == 404
            link = parsePoll(body); if (link != null) user = parseUser(body)
        } catch (_: Exception) {}
        when {
            link != null || gone || System.currentTimeMillis() >= w.end -> Http.post { if (!w.off) { if (waiting === w) waiting = null; w.done(link, user) } }
            else -> Http.postDelayed(3000) { check(w) }
        }
    }

    private fun parts(manifestUrl: String) = manifestUrl.removePrefix("https://").removePrefix("http://").split('/')

    /** Who the link belongs to, for display: the user in /user/tv/manifest.json. A paired TV's link is /i/<secret>/tv/..., which names nobody and must never be shown. */
    fun userOf(manifestUrl: String): String = parts(manifestUrl).getOrNull(1)?.takeIf { it != "i" } ?: "your account"

    /** What My Lists wants as the TV's id: the secret in /i/<secret>/tv/... (a username is refused for history and progress). */
    fun targetOf(manifestUrl: String): String = parts(manifestUrl).let { p -> if (p.getOrNull(1) == "i") p.getOrNull(2) ?: "" else p.getOrNull(1) ?: "" }

    fun signIn(manifestUrl: String, name: String = "") {
        AddonStore.remove(AddonStore.DEFAULT_URL)
        AddonStore.add(manifestUrl)
        Prefs.accountLink = manifestUrl; Prefs.accountName = name
        Library.pull { }
        SetupSync.pull { AddonStore.needsRefresh = true }
        AddonStore.needsRefresh = true
        Backup.auto()
    }

    /** Back to the default My Lists catalogs. Other addons stay. */
    fun signOut() {
        AddonStore.remove(Prefs.accountLink)
        AddonStore.add(AddonStore.DEFAULT_URL)
        Prefs.accountLink = ""; Prefs.accountName = ""
        AddonStore.needsRefresh = true
        Backup.auto()
    }
}
