package tv.myliststv.launcher.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import tv.myliststv.launcher.App

/**
 * The add-on list kept in step, both ways, with a signed-in Stremio or Nuvio account, the way their own apps do: an add-on added, removed, moved (or, on Nuvio,
 * turned off) on one side is done on the other. What the two last agreed on is remembered per service and profile, so a difference is known to be a change on
 * one side (see [plan]). The default My Lists add-on and the profile's sign-in link are this app's own and never go up. Nothing is sent that would leave the
 * account with no add-ons.
 */
object AddonLink {
    /** One add-on: its address without "/manifest.json" ([key]) and whether it is on. */
    data class Item(val key: String, val enabled: Boolean)

    /** What both sides should hold afterwards, and whether the account has to be sent it. */
    class Plan(val result: List<Item>, val pushRemote: Boolean)

    /** What a service's caller gets to push: [url] is the account's own spelling when it has the add-on, else this box's. */
    class Entry(val key: String, val url: String, val enabled: Boolean)
    class Outcome(val entries: List<Entry>, val added: Int)

    @Volatile private var applying = false
    private var seq = 0

    /** The same add-on whatever the spelling: no stremio:// scheme, no trailing slash, no "/manifest.json". */
    fun key(url: String): String {
        var u = url.trim()
        if (u.startsWith("stremio://")) u = "https://" + u.removePrefix("stremio://")
        u = u.trimEnd('/')
        if (u.endsWith("/manifest.json", true)) u = u.dropLast("/manifest.json".length).trimEnd('/')
        return u
    }

    // ------------------------------------------------------------------ the merge (pure)

    /** The order of the joined list, from the three lists of keys. [synced] null is a first join: the account's, then what only this box has. */
    internal fun mergeOrder(synced: List<String>?, remote: List<String>, local: List<String>): List<String> {
        if (synced == null) return remote + local.filter { it !in remote }
        val ss = synced.toSet(); val ls = local.toSet(); val rs = remote.toSet()
        val localRemoved = ss.filter { it !in ls }.toSet()
        val list = remote.filter { it !in localRemoved } + local.filter { it !in ss && it !in rs }
        val remoteMoved = remote.filter { it in ss } != synced.filter { it in rs }
        val localMoved = local.filter { it in ss } != synced.filter { it in ls }
        if (!remoteMoved && localMoved) { val inList = list.toSet(); val byLocal = local.filter { it in inList }; val b = byLocal.toSet(); return byLocal + list.filter { it !in b } }
        return list
    }

    /** What an add-on's switch becomes: the side that changed it since [synced] wins (the account if both did); a service with no switch keeps this box's. */
    internal fun plan(synced: List<Item>?, remote: List<Item>, local: List<Item>, enabledToo: Boolean): Plan {
        val order = mergeOrder(synced?.map { it.key }, remote.map { it.key }, local.map { it.key })
        val r = remote.associateBy { it.key }; val l = local.associateBy { it.key }; val s = synced?.associateBy { it.key }
        val result = order.map { k ->
            val rv = r[k]?.enabled; val lv = l[k]?.enabled; val sv = s?.get(k)?.enabled
            Item(k, if (!enabledToo) (lv ?: true) else when {
                rv != null && sv != null && rv != sv -> rv
                lv != null && sv != null && lv != sv -> lv
                rv != null -> rv
                else -> lv ?: true
            })
        }
        val same = if (enabledToo) result == remote else result.map { it.key } == remote.map { it.key }
        return Plan(result, !same)
    }

    // ------------------------------------------------------------------ remembered state

    private fun sp() = App.instance.getSharedPreferences("addonlink", Context.MODE_PRIVATE)
    private fun mark(service: String) = Profiles.key("synced_$service")

    private fun loadSynced(service: String): List<Item>? = try {
        sp().getString(mark(service), null)?.let { s -> JSONArray(s).let { a -> (0 until a.length()).map { a.getJSONObject(it) }.map { Item(it.getString("k"), it.optBoolean("on", true)) } } }
    } catch (_: Exception) { null }

    private fun remember(service: String, list: List<Item>) {
        sp().edit().putString(mark(service), JSONArray().also { a -> list.forEach { a.put(JSONObject().put("k", it.key).put("on", it.enabled)) } }.toString()).apply()
    }

    /** Forgets what was agreed (a sign-out), so the next sync is a first join again. */
    fun forget(service: String) { sp().edit().remove(mark(service)).apply() }

    // ------------------------------------------------------------------ applying

    /**
     * Joins [remote] (the account's add-ons, in its order) with this box's, puts the result on this box, and, when the account lacks it, calls [push] with the
     * list to send; the agreement is remembered once that has worked. [legacySeen] is what an older version recorded as already brought in. Null: nothing was done
     * (this profile shares another's add-ons).
     */
    fun reconcile(service: String, enabledToo: Boolean, remote: List<Pair<String, Boolean>>, legacySeen: Set<String>?, push: (Outcome) -> Unit): Outcome? {
        if (AddonStore.locked()) return null   // the list here cannot be opened: it would read as removals and empty the other app's list
        if (AddonStore.sharing()) return null
        val saved = AddonStore.saved()
        val base = saved.filter { AddonStore.isBase(it.url) }
        val own = saved.filter { !AddonStore.isBase(it.url) }
        val remoteItems = remote.map { Item(key(it.first), it.second) }.distinctBy { it.key }
        val localItems = own.map { Item(key(it.url), it.enabled) }.distinctBy { it.key }
        val remoteUrl = remote.associate { key(it.first) to it.first }
        val localUrl = own.associate { key(it.url) to it.url }
        val synced = loadSynced(service) ?: legacySeen?.map { Item(key(it), true) }
        val p = plan(synced, remoteItems, localItems, enabledToo)
        val newLocal = p.result.mapNotNull { i -> (localUrl[i.key] ?: remoteUrl[i.key]?.let { AddonStore.normalize(it) })?.let { AddonStore.Saved(it, i.enabled) } }
        val added = p.result.count { it.key !in localUrl }
        if (newLocal != own) {
            applying = true
            try { AddonStore.restore(base + newLocal) } finally { applying = false }
            AddonStore.needsRefresh = true
        }
        val out = Outcome(p.result.map { Entry(it.key, remoteUrl[it.key] ?: localUrl[it.key] ?: it.key, it.enabled) }, added)
        if (p.pushRemote && p.result.isNotEmpty()) push(out)
        remember(service, p.result)
        return out
    }

    /** The add-on list changed by the viewer's own doing: after a moment, every signed-in service is brought in step. */
    fun changed() {
        if (applying) return
        val mine = ++seq
        Http.postDelayed(2_500) { if (mine == seq) { if (NuvioApi.signedIn()) NuvioSync.syncAddons(); if (StremioApi.signedIn()) StremioSync.syncAddons() } }
    }
}
