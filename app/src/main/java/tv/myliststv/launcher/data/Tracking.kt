package tv.myliststv.launcher.data

import android.content.Context
import org.json.JSONObject
import tv.myliststv.launcher.App
import tv.myliststv.launcher.BuildConfig

/**
 * Tracking accounts like Nuvio's Settings > Tracking: Trakt, Simkl and MDBList, each connected by a code the viewer types on another device (no password here).
 * Only public app ids are used (see app/build.gradle.kts): Trakt takes the id alone, Simkl and MDBList too. Tokens are kept encrypted ([Secure]) per profile.
 * This file is the accounts; what is synced and scrobbled through them is built on top.
 */
object Tracking {
    enum class Service(val label: String, val id: String) { TRAKT("Trakt", "trakt"), SIMKL("Simkl", "simkl"), MDBLIST("MDBList", "mdblist") }

    /** A code to type on another device while this box waits. */
    class Session(val service: Service, val userCode: String, val url: String, val urlWithCode: String, val expiresAt: Long, val intervalMs: Long, internal val deviceCode: String)

    sealed interface Poll { object Pending : Poll; object Expired : Poll; object Denied : Poll; class Slow(val intervalMs: Long) : Poll; class Done(val user: String?) : Poll; class Failed(val why: String) : Poll }

    private const val TRAKT = "https://api.trakt.tv"
    private const val SIMKL = "https://api.simkl.com"
    private const val MDB = "https://api.mdblist.com"
    private const val FORM = "application/x-www-form-urlencoded"
    private const val DEVICE = "urn:ietf:params:oauth:grant-type:device_code"
    /** Told by [start] when MDBList does not take this build's id: the viewer can paste their own API key instead ([saveKey]). */
    const val NEED_KEY = "need-key"
    private fun why(t: String) = try { JSONObject(t).let { it.optString("error_description").ifEmpty { it.optString("message") }.ifEmpty { it.optString("error") } } } catch (_: Exception) { "" }

    private fun sp() = App.instance.getSharedPreferences("tracking", Context.MODE_PRIVATE)
    private fun k(s: Service, f: String) = Profiles.key("${s.id}_$f")

    fun clientId(s: Service): String = when (s) { Service.TRAKT -> BuildConfig.TRAKT_CLIENT_ID; Service.SIMKL -> BuildConfig.SIMKL_CLIENT_ID; Service.MDBLIST -> BuildConfig.MDBLIST_CLIENT_ID }
    fun configured(s: Service) = clientId(s).isNotEmpty()
    fun connected(s: Service) = !sp().getString(k(s, "access"), null).isNullOrEmpty()
    fun username(s: Service): String = sp().getString(k(s, "user"), "") ?: ""
    fun connectedAny() = Service.values().any { connected(it) }

    private fun save(s: Service, access: String, refresh: String?, expiresAt: Long, user: String?) {
        sp().edit().putString(k(s, "access"), Secure.wrap(access)).apply {
            if (refresh != null) putString(k(s, "refresh"), Secure.wrap(refresh))
            putLong(k(s, "expires"), expiresAt)
            if (user != null) putString(k(s, "user"), user)
        }.apply()
    }

    /** True when the account was connected with a pasted API key (MDBList) rather than a code. */
    fun usesKey(s: Service) = sp().getBoolean(k(s, "key"), false)

    /** Connects MDBList with the viewer's own API key (mdblist.com, Preferences). [done] gets null on success, else why not, on the main thread. */
    fun saveKey(key: String, done: (String?) -> Unit) = Http.background {
        val k0 = key.trim()
        val err = try {
            val (c, t) = Http.send("GET", "$MDB/user?apikey=" + java.net.URLEncoder.encode(k0, "UTF-8"), null)
            if (c in 200..299) { save(Service.MDBLIST, k0, null, 0L, JSONObject(t).optString("username").ifEmpty { null }); sp().edit().putBoolean(k(Service.MDBLIST, "key"), true).apply(); null }
            else if (c == 401 || c == 403 || c == 400) "MDBList does not know that key" else "MDBList answered HTTP $c"
        } catch (e: Exception) { e.message ?: "No connection" }
        Http.post { done(err) }
    }

    fun disconnect(s: Service) {
        val tok = sp().getString(k(s, "access"), null)?.let { Secure.unwrap(it) }
        sp().edit().remove(k(s, "access")).remove(k(s, "refresh")).remove(k(s, "expires")).remove(k(s, "user")).remove(k(s, "key")).apply(); TrackingSync.forget(s)
        if (tok != null && s == Service.TRAKT) Http.background { try { Http.send("POST", "$TRAKT/oauth/revoke", JSONObject().put("token", tok).put("client_id", clientId(s)).toString(), "application/json") } catch (_: Exception) {} }
    }

    /** A token that is good now (refreshed when it is about to end), or null when not connected. For a background thread. */
    fun token(s: Service): String? {
        val access = sp().getString(k(s, "access"), null)?.let { Secure.unwrap(it) } ?: return null
        val exp = sp().getLong(k(s, "expires"), 0L)
        if (exp == 0L || System.currentTimeMillis() < exp - 60_000L) return access
        val refresh = sp().getString(k(s, "refresh"), null)?.let { Secure.unwrap(it) } ?: return access
        return try {
            val (code, text) = when (s) {
                Service.TRAKT -> Http.send("POST", "$TRAKT/oauth/token", JSONObject().put("refresh_token", refresh).put("client_id", clientId(s)).put("grant_type", "refresh_token").toString(), "application/json", traktHeaders())
                Service.MDBLIST -> Http.send("POST", "$MDB/oauth/token/", form("grant_type" to "refresh_token", "refresh_token" to refresh, "client_id" to clientId(s)), FORM)
                Service.SIMKL -> Http.send("POST", "$SIMKL/oauth2/token", form("grant_type" to "refresh_token", "refresh_token" to refresh, "client_id" to clientId(s)), FORM)
            }
            if (code in 200..299) parseTokens(s, JSONObject(text), refresh).also { (a, r, e) -> save(s, a, r, e, null) }.first
            else { if (code == 400 || code == 401) disconnect(s); null }
        } catch (_: Exception) { access }
    }

    internal fun traktHeaders() = mapOf("trakt-api-version" to "2", "trakt-api-key" to clientId(Service.TRAKT))
    private fun form(vararg p: Pair<String, String>) = p.joinToString("&") { java.net.URLEncoder.encode(it.first, "UTF-8") + "=" + java.net.URLEncoder.encode(it.second, "UTF-8") }

    internal fun parseTokens(s: Service, o: JSONObject, oldRefresh: String? = null): Triple<String, String?, Long> {
        val access = o.optString("access_token")
        val refresh = o.optString("refresh_token").ifEmpty { oldRefresh }
        val now = System.currentTimeMillis()
        val ends = if (!o.has("expires_in")) 0L else now + o.optLong("expires_in") * 1000L
        return Triple(access, refresh, ends)
    }

    /** Asks the service for a code to show. [done] gets the session or the reason, on the main thread. */
    fun start(s: Service, done: (Session?, String?) -> Unit) = Http.background {
        var session: Session? = null; var err: String? = null
        try {
            if (!configured(s)) err = "${s.label} is not set up in this build"
            else session = when (s) {
                Service.TRAKT -> {
                    val (c, t) = Http.send("POST", "$TRAKT/oauth/device/code", JSONObject().put("client_id", clientId(s)).toString(), "application/json", traktHeaders())
                    if (c !in 200..299) throw IllegalStateException(if (c == 429) "Trakt says too many tries; wait a minute" else "Trakt answered HTTP $c")
                    val o = JSONObject(t); val url = o.optString("verification_url").ifEmpty { "https://trakt.tv/activate" }; val code = o.optString("user_code")
                    Session(s, code, url, "$url/$code", System.currentTimeMillis() + o.optLong("expires_in", 600) * 1000L, o.optLong("interval", 5).coerceAtLeast(1) * 1000L, o.optString("device_code"))
                }
                Service.SIMKL -> {
                    val (c, t) = Http.send("POST", "$SIMKL/oauth2/device", form("client_id" to clientId(s), "scope" to "media:read media:write"), FORM)
                    if (c !in 200..299) throw IllegalStateException("Simkl answered HTTP $c: ${why(t)}")
                    val o = JSONObject(t); val code = o.optString("user_code"); val url = o.optString("verification_uri").ifEmpty { "https://simkl.com/pin" }
                    if (code.isEmpty()) throw IllegalStateException("Simkl gave no code")
                    Session(s, code, url, o.optString("verification_uri_complete").ifEmpty { "$url?user_code=$code" }, System.currentTimeMillis() + o.optLong("expires_in", 900) * 1000L, o.optLong("interval", 5).coerceAtLeast(1) * 1000L, o.optString("device_code"))
                }
                Service.MDBLIST -> {
                    val (c, t) = Http.send("POST", "$MDB/oauth/device-authorization/", form("client_id" to clientId(s), "scope" to "write"), FORM)
                    if (c == 400 && t.contains("client_id")) throw IllegalStateException(NEED_KEY)   // this build's id is not an OAuth app: the viewer can paste their API key instead
                    if (c !in 200..299) throw IllegalStateException("MDBList answered HTTP $c: ${why(t)}")
                    val o = JSONObject(t); val url = o.optString("verification_uri").ifEmpty { "https://mdblist.com/oauth/device" }
                    Session(s, o.optString("user_code"), url, o.optString("verification_uri_complete").ifEmpty { url }, System.currentTimeMillis() + o.optLong("expires_in", 600) * 1000L, o.optLong("interval", 5).coerceAtLeast(1) * 1000L, o.optString("device_code"))
                }
            }
        } catch (e: Exception) { err = e.message ?: "No connection" }
        Http.post { done(session, err) }
    }

    /** One look to see whether the code was approved. For a background thread. */
    fun poll(x: Session): Poll {
        val s = x.service
        if (System.currentTimeMillis() > x.expiresAt) return Poll.Expired
        return try {
            when (s) {
                Service.TRAKT -> {
                    val (c, t) = Http.send("POST", "$TRAKT/oauth/device/token", JSONObject().put("code", x.deviceCode).put("client_id", clientId(s)).toString(), "application/json", traktHeaders())
                    when (c) {
                        200 -> finish(s, JSONObject(t))
                        400 -> Poll.Pending
                        429 -> Poll.Slow(x.intervalMs + 2000)
                        410 -> Poll.Expired
                        418 -> Poll.Denied
                        404, 409 -> Poll.Failed("The code is no longer valid")
                        else -> Poll.Failed("Trakt answered HTTP $c")
                    }
                }
                Service.SIMKL, Service.MDBLIST -> {
                    val (c, t) = if (s == Service.SIMKL) Http.send("POST", "$SIMKL/oauth2/token", form("grant_type" to DEVICE, "client_id" to clientId(s), "device_code" to x.deviceCode), FORM)
                        else Http.send("POST", "$MDB/oauth/token/", form("grant_type" to DEVICE, "device_code" to x.deviceCode, "scope" to "write", "client_id" to clientId(s)), FORM)
                    val o = try { JSONObject(t) } catch (_: Exception) { JSONObject() }
                    if (c in 200..299) finish(s, o) else when (o.optString("error")) {
                        "authorization_pending" -> Poll.Pending
                        "" -> if (c == 400 || c == 428) Poll.Pending else Poll.Failed("MDBList answered HTTP $c")
                        "slow_down" -> Poll.Slow(x.intervalMs + 2000)
                        "access_denied" -> Poll.Denied
                        "expired_token" -> Poll.Expired
                        else -> Poll.Failed(o.optString("error_description").ifEmpty { "${s.label} answered HTTP $c" })
                    }
                }
            }
        } catch (e: Exception) { Poll.Pending }   // a dropped connection is not the end of the code; the next look tries again
    }

    private fun finish(s: Service, o: JSONObject): Poll {
        val (access, refresh, ends) = parseTokens(s, o)
        if (access.isEmpty()) return Poll.Failed("No token came back")
        save(s, access, refresh, ends, null)
        val name = try { fetchUser(s, access) } catch (_: Exception) { null }
        if (name != null) sp().edit().putString(k(s, "user"), name).apply()
        return Poll.Done(name)
    }

    private fun fetchUser(s: Service, access: String): String? {
        val bearer = mapOf("Authorization" to "Bearer $access")
        return when (s) {
            Service.TRAKT -> Http.send("GET", "$TRAKT/users/settings", null, headers = traktHeaders() + bearer).let { (c, t) -> if (c in 200..299) JSONObject(t).optJSONObject("user")?.optString("username")?.ifEmpty { null } else null }
            Service.SIMKL -> Http.send("POST", "$SIMKL/users/settings?client_id=${clientId(s)}", "{}", "application/json", bearer + ("simkl-api-key" to clientId(s))).let { (c, t) -> if (c in 200..299) JSONObject(t).optJSONObject("user")?.optString("name")?.ifEmpty { null } else null }
            Service.MDBLIST -> Http.send("GET", "$MDB/user", null, headers = bearer).let { (c, t) -> if (c in 200..299) JSONObject(t).optString("username").ifEmpty { null } else null }
        }
    }

    // ------------------------------------------------------------------ where each page takes its data from (as Nuvio's source pickers)

    /** "local" (this app's own) or a service id. */
    var librarySource: String get() = sp().getString(Profiles.key("src_library"), "local") ?: "local"; set(v) { sp().edit().putString(Profiles.key("src_library"), v).apply() }
    var progressSource: String get() = sp().getString(Profiles.key("src_progress"), "local") ?: "local"; set(v) { sp().edit().putString(Profiles.key("src_progress"), v).apply() }
    var relatedSource: String get() = sp().getString(Profiles.key("src_related"), "local") ?: "local"; set(v) { sp().edit().putString(Profiles.key("src_related"), v).apply() }

    /** The choices for a source: this app, plus every connected service the page can use. */
    fun sourcesFor(page: String): List<String> = listOf("local") + Service.values().filter { connected(it) && (page != "related" || it == Service.TRAKT) }.map { it.id }
    fun sourceLabel(id: String) = if (id == "local") "My Lists" else Service.values().firstOrNull { it.id == id }?.label ?: id
}
