package tv.myliststv.launcher.data

import org.json.JSONArray
import org.json.JSONObject
import tv.myliststv.launcher.App

/**
 * Talks to a Nuvio account the way the Nuvio apps do: sign in with email and password (Nuvio's backend is a Supabase project), then read and write the
 * profile's library, watched items, watch progress and add-ons through its sync functions. The password is sent once and never kept; the session
 * (renewed automatically) is wrapped by [Secure]. Each profile of this app has its own sign-in and picks one of the account's Nuvio profiles.
 * Calls block: run them on a background thread.
 */
object NuvioApi {
    private const val BASE = "https://api.nuvio.tv"
    /** Nuvio's public (publishable) key, the one its own apps ship with. */
    private const val KEY = "sb_publishable_1Clq8rlTVACkdcZuqr6_AD__xUUC_EN"

    class Failure(message: String, val signInAgain: Boolean = false) : Exception(message)

    private fun sp() = App.instance.getSharedPreferences("nuvio", android.content.Context.MODE_PRIVATE)
    private fun key(base: String) = Profiles.key(base)

    private fun auth(): JSONObject? = try { sp().getString(key("auth"), null)?.let { Secure.unwrap(it) }?.let { JSONObject(it) } } catch (_: Exception) { null }
    private fun saveAuth(o: JSONObject) { sp().edit().putString(key("auth"), Secure.wrap(o.toString())).apply() }

    fun signedIn() = auth()?.optString("refresh").orEmpty().isNotEmpty()
    fun email(): String = auth()?.optString("email").orEmpty()
    /** The Nuvio profile (1 to 6) this app profile follows; 0 until one is chosen. */
    fun profile(): Int = auth()?.optInt("profile") ?: 0
    fun setProfile(i: Int) { auth()?.let { saveAuth(it.put("profile", i)) } }

    /** Forget what the last sync left (when another Nuvio profile is chosen). */
    fun resetSync() { AddonLink.forget("nuvio"); NuvioLink.forget(); sp().edit().remove(key("synced")).remove(key("syncedOnce")).remove(key("wsynced")).remove(key("pseen")).apply() }

    fun signOut() { AddonLink.forget("nuvio"); NuvioLink.forget(); sp().edit().remove(key("auth")).remove(key("syncedOnce")).remove(key("synced")).remove(key("addonsSeen")).remove(key("wsynced")).remove(key("pseen")).apply() }

    private fun grant(grant: String, body: JSONObject): JSONObject {
        val (code, text) = Http.send("POST", "$BASE/auth/v1/token?grant_type=$grant", body.toString(), "application/json", mapOf("apikey" to KEY))
        if (code == 400 || code == 401 || code == 403 || code == 422)
            throw Failure(if (grant == "password") "Nuvio did not accept that email and password." else "Nuvio refused to renew this sign-in.", signInAgain = true)
        if (code !in 200..299) throw Failure("Nuvio did not answer properly (HTTP $code)")
        val d = try { JSONObject(text) } catch (_: Exception) { throw Failure("Nuvio sent a reply that could not be read") }
        if (d.optString("access_token").isEmpty() || d.optString("refresh_token").isEmpty()) throw Failure("Nuvio sent a reply that could not be read")
        return d
    }

    private fun store(d: JSONObject, email: String, profile: Int) {
        val exp = d.optLong("expires_in").takeIf { it > 0 }?.let { System.currentTimeMillis() + it * 1000 } ?: 0L
        saveAuth(JSONObject().put("access", d.getString("access_token")).put("refresh", d.getString("refresh_token")).put("expires", exp)
            .put("email", d.optJSONObject("user")?.optString("email")?.ifEmpty { null } ?: email).put("profile", profile))
    }

    fun signIn(email: String, password: String) { store(grant("password", JSONObject().put("email", email.trim()).put("password", password)), email.trim(), 0) }

    /** A session that is good for at least another minute (renewed when not). */
    private fun token(): String {
        val a = auth() ?: throw Failure("Not signed in to Nuvio", signInAgain = true)
        if (a.optLong("expires") == 0L || a.optLong("expires") - 60_000 > System.currentTimeMillis()) return a.getString("access")
        val d = grant("refresh_token", JSONObject().put("refresh_token", a.getString("refresh")))
        store(d, a.optString("email"), a.optInt("profile"))
        return d.getString("access_token")
    }

    private fun request(method: String, path: String, body: JSONObject?, range: String? = null): Any? {
        val h = HashMap<String, String>(); h["apikey"] = KEY; h["Authorization"] = "Bearer " + token()
        if (range != null) { h["Range-Unit"] = "items"; h["Range"] = range }
        var attempt = 0
        while (true) {
            val (code, text) = Http.send(method, BASE + path, body?.toString(), "application/json", h)
            if (code == 429 && attempt++ < 2) { Thread.sleep(1500L * attempt); continue }
            if (code == 401 || code == 403) throw Failure("Nuvio refused this sign-in. Sign in again.", signInAgain = true)
            if (code == 416) return JSONArray()   // asked for rows past the end
            if (code !in 200..299) throw Failure("Nuvio did not accept that (HTTP $code)")
            if (text.isBlank()) return null
            return try { if (text.trimStart().startsWith("[")) JSONArray(text) else JSONObject(text) } catch (_: Exception) { text.trim().toLongOrNull() ?: throw Failure("Nuvio sent a reply that could not be read") }
        }
    }

    fun rpc(fn: String, params: JSONObject, range: String? = null): Any? = request("POST", "/rest/v1/rpc/$fn", params, range)

    private fun rows(any: Any?): List<JSONObject> = (any as? JSONArray)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } } ?: emptyList()

    /** The account's profiles: (index 1 to 6, name). */
    fun profiles(): List<Pair<Int, String>> = rows(rpc("sync_pull_profiles", JSONObject())).mapNotNull { r ->
        val i = r.optInt("profile_index", r.optInt("profileIndex", 0)); if (i in 1..6) i to r.optString("name").ifEmpty { "Profile $i" } else null
    }.ifEmpty { listOf(1 to "Profile 1") }

    fun library(p: Int): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        var offset = 0
        while (offset < 50_000) {
            val page = rows(rpc("sync_pull_library", JSONObject().put("p_profile_id", p).put("p_limit", 500).put("p_offset", offset)))
            out += page; if (page.size < 500) break; offset += 500
        }
        return out
    }

    fun watched(p: Int): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        for (page in 1..200) {
            val r = rows(rpc("sync_pull_watched_items", JSONObject().put("p_profile_id", p).put("p_page", page).put("p_page_size", 500)))
            out += r; if (r.size < 500) break
        }
        return out
    }

    fun progress(p: Int): List<JSONObject> {
        val out = ArrayList<JSONObject>(); val seen = HashSet<String>()
        var offset = 0
        while (offset < 100_000) {
            val page = rows(rpc("sync_pull_watch_progress", JSONObject().put("p_profile_id", p), "$offset-${offset + 499}"))
            if (page.isEmpty()) break
            val first = page.first().let { it.optString("progress_key") + it.optString("content_id") }
            if (!seen.add(first)) break   // the server ignored the range and sent the same rows again
            out += page; if (page.size < 500) break; offset += page.size
        }
        return out
    }

    /** The add-on links of the profile, in order. */
    fun addons(p: Int): List<String> = rows(request("GET", "/rest/v1/addons?profile_id=eq.$p&select=*", null)).sortedBy { it.optInt("sort_order") }.mapNotNull { it.optString("url").ifEmpty { null } }

    /** The profile's add-ons as the account holds them: address, on or off, the name the viewer gave it, in the account's order. */
    fun addonRows(p: Int): List<JSONObject> = rows(request("GET", "/rest/v1/addons?profile_id=eq.$p&select=*", null)).sortedBy { it.optInt("sort_order") }.filter { it.optString("url").isNotEmpty() }

    /** Replaces the profile's add-ons with [list] (Nuvio's own call, which takes the whole list): address, order, on or off, and the viewer's name for it when it has one. */
    fun pushAddons(p: Int, list: List<JSONObject>) { rpc("sync_push_addons", JSONObject().put("p_addons", JSONArray(list)).put("p_profile_id", p)) }

    /** The profile's Home rows record (its "items" and whatever else Nuvio keeps there), or null when the account has none. */
    fun homeSettings(p: Int): JSONObject? = rows(rpc("sync_pull_home_catalog_settings", JSONObject().put("p_profile_id", p).put("p_platform", "home_catalog_shared"))).firstOrNull()?.optJSONObject("settings_json")
    fun pushHome(p: Int, settings: JSONObject) { rpc("sync_push_home_catalog_settings", JSONObject().put("p_profile_id", p).put("p_settings_json", settings).put("p_platform", "home_catalog_shared")) }

    /** The profile's player and other settings record as the Nuvio TV app keeps it ({version, features}), or null. */
    fun profileSettings(p: Int): JSONObject? = rows(rpc("sync_pull_profile_settings_blob", JSONObject().put("p_profile_id", p).put("p_platform", "tv"))).firstOrNull()?.optJSONObject("settings_json")
    fun pushProfileSettings(p: Int, settings: JSONObject) { rpc("sync_push_profile_settings_blob", JSONObject().put("p_profile_id", p).put("p_settings_json", settings).put("p_platform", "tv")) }

    /** The profile's collections, in Nuvio's own format, or null when the account has none. */
    fun collectionsJson(p: Int): JSONArray? = rows(rpc("sync_pull_collections", JSONObject().put("p_profile_id", p))).firstOrNull()?.optJSONArray("collections_json")

    fun pushLibrary(p: Int, items: List<JSONObject>) { items.chunked(50).forEach { rpc("sync_push_library_items", JSONObject().put("p_items", JSONArray(it)).put("p_profile_id", p)) } }
    fun deleteLibrary(p: Int, keys: List<JSONObject>) { keys.chunked(50).forEach { rpc("sync_delete_library_items", JSONObject().put("p_keys", JSONArray(it)).put("p_profile_id", p)) } }
    fun pushWatched(p: Int, items: List<JSONObject>) { items.chunked(100).forEach { rpc("sync_push_watched_items", JSONObject().put("p_profile_id", p).put("p_items", JSONArray(it))) } }
    fun deleteWatched(p: Int, keys: List<JSONObject>) { keys.chunked(100).forEach { rpc("sync_delete_watched_items", JSONObject().put("p_profile_id", p).put("p_keys", JSONArray(it))) } }
    fun pushProgress(p: Int, entries: List<JSONObject>) { entries.chunked(50).forEach { rpc("sync_push_watch_progress", JSONObject().put("p_entries", JSONArray(it)).put("p_profile_id", p)) } }
    fun deleteProgress(p: Int, keys: List<String>) { keys.chunked(100).forEach { rpc("sync_delete_watch_progress", JSONObject().put("p_profile_id", p).put("p_keys", JSONArray(it))) } }

    // ---- small per-profile memory the sync keeps ----
    fun getSet(name: String): Set<String>? = sp().getString(key(name), null)?.let { s -> try { JSONArray(s).let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } } catch (_: Exception) { null } }
    fun putSet(name: String, v: Set<String>) { sp().edit().putString(key(name), JSONArray(v.toList()).toString()).apply() }
    fun getMap(name: String): Map<String, String> = try { JSONObject(sp().getString(key(name), "{}")!!).let { o -> o.keys().asSequence().associateWith { o.getString(it) } } } catch (_: Exception) { emptyMap() }
    fun putMap(name: String, v: Map<String, String>) { sp().edit().putString(key(name), JSONObject(v).toString()).apply() }
}
