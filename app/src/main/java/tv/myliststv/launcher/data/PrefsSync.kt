package tv.myliststv.launcher.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import tv.myliststv.launcher.App

/**
 * The Sports and Live TV settings of a signed-in profile, kept on its account with the addon and playlist lists ([SetupSync]) so another device that signs in
 * gets them. Which leagues, teams, names, networks and delay, the score and reminder switches, the Live TV favorites and the hidden categories are sent; what is
 * only about one device is not (the reminders set for single games, the channel last watched). A change is sent a moment after it is made (several quick
 * ones go as one), and only when the settings really differ from what was last sent or received.
 */
object PrefsSync {
    private val strings = listOf("sportsLeagues", "sportsTeams", "sportsWords", "sportsPicks", "sportsOrder", "sportsShown", "sportsHidden", "sportsNetworks", "sportsGroups", "sportsRegion", "liveFavs", "liveHiddenGroups")
    private val flags = listOf("sportsChosen", "sportsAlerts", "sportsRemindTeams", "sportsSwitch", "hideScores", "sportsHideWatched")
    private val numbers = listOf("sportsRemindMin", "sportsDelay", "sportsCardDelay")
    private const val DEBOUNCE_MS = 2_000L

    private fun sp(): SharedPreferences = App.instance.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private fun all() = strings + flags + numbers
    private val handler = Handler(Looper.getMainLooper())
    private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    @Volatile private var last = ""

    /** The settings as they are now: only the ones that have been set on this profile. */
    fun toJson(): JSONObject {
        val p = sp(); val o = JSONObject()
        for (n in strings) p.getString(Profiles.key(n), null)?.let { o.put(n, it) }
        for (n in flags) if (p.contains(Profiles.key(n))) o.put(n, p.getBoolean(Profiles.key(n), false))
        for (n in numbers) if (p.contains(Profiles.key(n))) o.put(n, p.getInt(Profiles.key(n), 0))
        return o
    }

    fun hasAny() = toJson().length() > 0

    /** Whether [o] (the account's prefs, which also hold the look and choices of [SettingsSync]) has any of the Sports and Live TV settings. */
    fun has(o: JSONObject) = all().any { o.has(it) }

    /** Writes the account's settings over this profile's. A setting the account does not have goes back to its default. */
    fun apply(o: JSONObject) {
        val e = sp().edit()
        for (n in strings) if (o.has(n)) e.putString(Profiles.key(n), o.optString(n)) else e.remove(Profiles.key(n))
        for (n in flags) if (o.has(n)) e.putBoolean(Profiles.key(n), o.optBoolean(n)) else e.remove(Profiles.key(n))
        for (n in numbers) if (o.has(n)) e.putInt(Profiles.key(n), o.optInt(n)) else e.remove(Profiles.key(n))
        e.apply()
        last = toJson().toString()
        Prefs.bump()
    }

    /** Looks for changes made by the viewer and sends them (see the class note). Call once at start-up. */
    fun install() {
        last = try { toJson().toString() } catch (_: Exception) { "" }
        val l = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || all().none { key == Profiles.key(it) }) return@OnSharedPreferenceChangeListener
            handler.removeCallbacks(send); handler.postDelayed(send, DEBOUNCE_MS)
        }
        listener = l; sp().registerOnSharedPreferenceChangeListener(l)
    }

    private val send = Runnable {
        val now = toJson().toString()
        if (now != last) { last = now; SetupSync.push() }
    }
}
