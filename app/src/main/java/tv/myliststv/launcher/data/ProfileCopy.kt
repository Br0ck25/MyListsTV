package tv.myliststv.launcher.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import tv.myliststv.launcher.App

/**
 * Starting a new profile from another one. Each part that is kept apart per profile (its addons, Live TV, Sports and Library) can be copied when the profile is
 * made, and each copy can be kept in step: when the profile it was copied from changes that part, the same change lands in the copy. The copy follows one way;
 * what is changed in the copy alone stays until the next change in the source. Nothing is copied or followed unless it is switched on. The pages that are not kept
 * per profile (Home layout, Apps, Media, Search) are the same for every profile already.
 */
object ProfileCopy {
    enum class Part(val label: String) { ADDONS("Addons"), LIVE("Live TV"), SPORTS("Sports"), LIBRARY("Library") }

    /** What a copy follows: [from] is the profile it was made from. */
    class Link(val from: String, val parts: Set<Part>)

    private val liveKeys = listOf("livePlaylist", "livePlaylists", "liveEpg", "liveEpgs", "liveFavs", "liveHiddenGroups")
    private val sportsKeys = listOf("sportsChosen", "sportsLeagues", "sportsTeams", "sportsWords", "sportsPicks", "sportsOrder", "sportsShown", "sportsHidden", "sportsNetworks", "sportsGroups",
        "sportsRegion", "sportsRemind", "sportsRemindTeams", "sportsRemindMin", "sportsAlerts", "sportsSwitch", "sportsDelay", "sportsCardDelay", "sportsHideWatched", "hideScores")
    private fun keys(p: Part) = when (p) { Part.LIVE -> liveKeys; Part.SPORTS -> sportsKeys; else -> emptyList() }

    private fun sp() = App.instance.getSharedPreferences("profiles", Context.MODE_PRIVATE)
    private fun settings() = App.instance.getSharedPreferences("settings", Context.MODE_PRIVATE)
    @Volatile private var applying = false

    // ------------------------------------------------------------------ the links

    internal fun format(l: Link) = l.from + "|" + l.parts.joinToString(",") { it.name }
    internal fun parse(s: String?): Link? {
        val p = s?.split('|') ?: return null; if (p.size != 2 || p[0].isEmpty()) return null
        val parts = p[1].split(',').mapNotNull { n -> Part.values().firstOrNull { it.name == n } }.toSet()
        return if (parts.isEmpty()) null else Link(p[0], parts)
    }

    /** What the profile [id] follows, or null. */
    fun link(id: String): Link? = parse(sp().getString("copy_$id", null))?.takeIf { l -> Profiles.all().any { it.id == l.from } && l.from != id }

    /** Forgets what [id] follows and what follows it (the profile was removed). */
    fun forget(id: String) {
        val e = sp().edit(); e.remove("copy_$id")
        sp().all.keys.filter { it.startsWith("copy_") && parse(sp().getString(it, null))?.from == id }.forEach { e.remove(it) }
        e.apply()
    }

    // ------------------------------------------------------------------ copying

    /** Copies [parts] of [from] onto [to] now, and when [follow] keeps them in step. */
    fun start(from: String, to: String, parts: Set<Part>, follow: Boolean) {
        if (parts.isEmpty() || from == to) return
        parts.forEach { copy(from, to, it) }
        if (follow) sp().edit().putString("copy_$to", format(Link(from, parts))).apply()
    }

    /** Makes [to]'s [part] the same as [from]'s. */
    fun copy(from: String, to: String, part: Part) {
        applying = true
        try {
            when (part) {
                Part.ADDONS -> AddonStore.setFor(to, AddonStore.savedOf(from))
                Part.LIBRARY -> Library.copy(from, to)
                else -> copyKeys(from, to, keys(part))
            }
        } finally { applying = false }
    }

    private fun copyKeys(from: String, to: String, bases: List<String>) {
        val s = settings(); val all = s.all; val e = s.edit()
        for (b in bases) {
            val fk = Profiles.key(b, from); val tk = Profiles.key(b, to)
            when (val v = all[fk]) {
                null -> e.remove(tk)
                is String -> e.putString(tk, v); is Boolean -> e.putBoolean(tk, v); is Int -> e.putInt(tk, v); is Long -> e.putLong(tk, v); is Float -> e.putFloat(tk, v)
                else -> {}
            }
        }
        e.apply()
    }

    // ------------------------------------------------------------------ following

    /** The profile in use changed [part]: every profile that follows it for that part gets the change. */
    fun changed(part: Part) {
        if (applying) return
        val me = Profiles.activeId
        for (p in Profiles.all()) { if (p.id == me) continue
            if (link(p.id)?.let { it.from == me && part in it.parts } == true) copy(me, p.id, part) }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val pending = HashSet<Part>()
    private val flush = Runnable { val l = synchronized(pending) { pending.toList().also { pending.clear() } }; l.forEach { changed(it) } }
    private val keep = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || applying) return@OnSharedPreferenceChangeListener
        for (p in listOf(Part.LIVE, Part.SPORTS)) if (keys(p).any { Profiles.key(it) == key }) { synchronized(pending) { pending += p }; handler.removeCallbacks(flush); handler.postDelayed(flush, 1_500) }
    }

    /** Looks for changes to the Live TV and Sports settings of the profile in use. Call once at start-up. */
    fun install() { settings().registerOnSharedPreferenceChangeListener(keep) }
}
