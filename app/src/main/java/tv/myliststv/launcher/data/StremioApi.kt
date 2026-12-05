package tv.myliststv.launcher.data

import org.json.JSONArray
import org.json.JSONObject
import tv.myliststv.launcher.App

/**
 * Talks to a Stremio account the way the Stremio apps do (api.strem.io): sign in with email and password, read and write the add-on list and the library.
 * The password is sent once and never kept; only the session key Stremio answers with is, wrapped by [Secure]. Each profile has its own sign-in.
 * Calls block: run them on a background thread.
 */
object StremioApi {
    private const val BASE = "https://api.strem.io/api/"

    class Failure(message: String) : Exception(message)

    private fun sp() = App.instance.getSharedPreferences("stremio", android.content.Context.MODE_PRIVATE)
    private fun key(base: String) = Profiles.key(base)

    private fun auth(): JSONObject? = try { sp().getString(key("auth"), null)?.let { Secure.unwrap(it) }?.let { JSONObject(it) } } catch (_: Exception) { null }

    fun signedIn() = auth()?.optString("authKey").orEmpty().isNotEmpty()
    fun email(): String = auth()?.optString("email").orEmpty()
    private fun authKey(): String = auth()?.optString("authKey").orEmpty()

    fun signOut() { AddonLink.forget("stremio"); sp().edit().remove(key("auth")).remove(key("synced")).remove(key("addonsSeen")).remove(key("seen")).remove(key("wsynced")).apply() }

    /** The request body for one call, in the shape the Stremio apps send. */
    internal fun body(vararg pairs: Pair<String, Any?>): JSONObject = JSONObject().also { o -> pairs.forEach { (k, v) -> o.put(k, v ?: JSONObject.NULL) } }

    /** The answer's "result", or a [Failure] with Stremio's own words. */
    fun call(method: String, body: JSONObject): Any {
        val (code, text) = Http.send("POST", BASE + method, body.toString(), "application/json")
        val o = try { JSONObject(text) } catch (_: Exception) { throw Failure("Stremio did not answer properly (HTTP $code)") }
        o.optJSONObject("error")?.let { throw Failure(it.optString("message").ifEmpty { "Stremio refused (HTTP $code)" }) }
        return o.opt("result") ?: throw Failure("Stremio sent nothing back (HTTP $code)")
    }

    /** Signs in. Throws [Failure] when Stremio says no (wrong email or password). */
    fun signIn(email: String, password: String) {
        val r = call("login", body("type" to "Login", "email" to email.trim(), "password" to password, "facebook" to false)) as? JSONObject ?: throw Failure("Stremio sent nothing back")
        val k = r.optString("authKey")
        if (k.isEmpty()) throw Failure("Stremio did not give a sign-in key")
        sp().edit().putString(key("auth"), Secure.wrap(JSONObject().put("authKey", k).put("email", email.trim()).toString())).apply()
    }

    /** The add-on links of the account, in its order. */
    fun addons(): List<String> {
        val r = call("addonCollectionGet", body("type" to "AddonCollectionGet", "authKey" to authKey(), "update" to true)) as? JSONObject ?: return emptyList()
        val a = r.optJSONArray("addons") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("transportUrl") }.filter { it.isNotEmpty() }
    }

    /** The add-ons as the account holds them (each with its manifest), in its order. */
    fun addonDescriptors(): List<JSONObject> {
        val r = call("addonCollectionGet", body("type" to "AddonCollectionGet", "authKey" to authKey(), "update" to true)) as? JSONObject ?: return emptyList()
        val a = r.optJSONArray("addons") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optString("transportUrl").isNotEmpty() }
    }

    /** Replaces the account's add-ons with [list] (Stremio's own call takes the whole collection). */
    fun setAddons(list: List<JSONObject>) { call("addonCollectionSet", body("type" to "AddonCollectionSet", "authKey" to authKey(), "addons" to JSONArray(list))) }

    /** Every library record of the account (saved titles and the history of what was watched). */
    fun library(): List<JSONObject> {
        val r = call("datastoreGet", body("authKey" to authKey(), "collection" to "libraryItem", "ids" to JSONArray(), "all" to true)) as? JSONArray ?: return emptyList()
        return (0 until r.length()).mapNotNull { r.optJSONObject(it) }
    }

    /** One record, or null when the account has none for [id]. */
    fun item(id: String): JSONObject? {
        val r = call("datastoreGet", body("authKey" to authKey(), "collection" to "libraryItem", "ids" to JSONArray().put(id), "all" to false)) as? JSONArray ?: return null
        return r.optJSONObject(0)
    }

    /** Writes the records (whole records: they replace the account's). */
    fun put(changes: List<JSONObject>) {
        if (changes.isEmpty()) return
        call("datastorePut", body("authKey" to authKey(), "collection" to "libraryItem", "changes" to JSONArray().also { a -> changes.forEach { a.put(it) } }))
    }

    // ---- small per-profile memory the sync keeps ----
    fun getSet(name: String): Set<String>? = sp().getString(key(name), null)?.let { s -> try { JSONArray(s).let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } } catch (_: Exception) { null } }
    fun putSet(name: String, v: Set<String>) { sp().edit().putString(key(name), JSONArray(v.toList()).toString()).apply() }
    fun getMap(name: String): Map<String, String> = try { JSONObject(sp().getString(key(name), "{}")!!).let { o -> o.keys().asSequence().associateWith { o.getString(it) } } } catch (_: Exception) { emptyMap() }
    fun putMap(name: String, v: Map<String, String>) { sp().edit().putString(key(name), JSONObject(v).toString()).apply() }
}
