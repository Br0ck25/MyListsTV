package tv.myliststv.launcher.data

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences

/** All user settings in one place. Defaults follow docs/PLAN.md. */
object Prefs {
    private lateinit var sp: SharedPreferences
    private lateinit var appContext: Context

    /** Goes up whenever a setting that changes what Home shows is changed, so the screen behind Settings rebuilds when you come back. */
    @Volatile var epoch = 0
        private set

    /** Tells Home to rebuild when it is next shown, for a change that is not a saved setting (a picked wallpaper or icon). */
    fun bump() { epoch++ }

    fun init(c: Context) {
        appContext = c.applicationContext; sp = c.getSharedPreferences("settings", Context.MODE_PRIVATE)
        sp.getString("backupCode", null)?.let { if (Secure.needsWrap(it)) sp.edit().putString("backupCode", Secure.wrap(it)).apply() }    // wraps a code saved before the Keystore was used
        val plain = sp.all.filter { (k, v) -> isLink(k) && v is String && Secure.needsWrap(v) }   // Live TV links saved before they were wrapped
        if (plain.isNotEmpty()) sp.edit().apply { plain.forEach { (k, v) -> putString(k, Secure.wrap(v as String)) } }.apply()
    }

    var liteMode: String                 // "Auto", "On", "Off"
        get() = sp.getString("lite", "Auto") ?: "Auto"
        set(v) { sp.edit().putString("lite", v).apply(); epoch++ }

    /** 0 = Auto (device decides), otherwise 2160, 1080 or 720. */
    var maxResolution: Int
        get() = sp.getInt("maxRes", 0)
        set(v) = sp.edit().putInt("maxRes", v).apply()

    var autoPick: Boolean
        get() = sp.getBoolean("autoPick", true)
        set(v) = sp.edit().putBoolean("autoPick", v).apply()

    var fallbackOn: Boolean
        get() = sp.getBoolean("fallbackOn", true)
        set(v) = sp.edit().putBoolean("fallbackOn", v).apply()

    var fallbackTries: Int
        get() = sp.getInt("fallbackTries", 2)
        set(v) = sp.edit().putInt("fallbackTries", v).apply()

    var startupTimeoutSec: Int
        get() = sp.getInt("startupTimeout", 10)
        set(v) = sp.edit().putInt("startupTimeout", v).apply()

    /** Which releases Settings, About offers: "production" (releases promoted by the owner) or "beta" (every build from main, newest first). */
    var updateChannel: String
        get() = sp.getString("updateChannel", "production") ?: "production"
        set(v) = sp.edit().putString("updateChannel", v).apply()

    var subtitleLang: String             // "off" or a two-letter code
        get() = sp.getString("subLang", "en") ?: "en"
        set(v) = sp.edit().putString("subLang", v).apply()

    var skipIntro: Boolean
        get() = sp.getBoolean("skipIntro", true)
        set(v) = sp.edit().putBoolean("skipIntro", v).apply()

    /** Ask Cinemeta (the standard Stremio metadata addon) for logos, country, awards and episodes the catalog addon lacks. */
    var extraDetails: Boolean
        get() = sp.getBoolean("extraDetails", true)
        set(v) { sp.edit().putBoolean("extraDetails", v).apply(); epoch++ }

    var autoplayNext: Boolean
        get() = sp.getBoolean("autoNext", true)
        set(v) = sp.edit().putBoolean("autoNext", v).apply()

    /** Collections from My Lists as rows on Home. */
    var showCollections: Boolean
        get() = sp.getBoolean("collections", true)
        set(v) { sp.edit().putBoolean("collections", v).apply(); epoch++ }

    var showAppsRow: Boolean
        get() = sp.getBoolean("appsRow", true)
        set(v) { sp.edit().putBoolean("appsRow", v).apply(); epoch++ }

    /** Catalog items as wide backdrop pictures (true) or tall posters (false). */
    var horizontalPosters: Boolean
        get() = sp.getBoolean("horizontalPosters", false)
        set(v) { sp.edit().putBoolean("horizontalPosters", v).apply(); epoch++ }

    /** Size of posters, wide cards and app tiles together: 0 small, 1 medium, 2 large. */
    var cardSize: Int
        get() = sp.getInt("cardSize", 1)
        set(v) { sp.edit().putInt("cardSize", v).apply(); epoch++ }
    /** The card size setting: -1 extra small, 0 small, 1 medium (the default), 2 large, 3 extra large. */
    val cardScale get() = when (cardSize) { -1 -> 0.7f; 0 -> 0.85f; 1 -> 1f; 2 -> 1.2f; else -> 1.4f }

    private fun strings(k: String) = (sp.getString(k, "") ?: "").split('\n').filter { it.isNotEmpty() }
    private fun putStrings(k: String, v: List<String>) { sp.edit().putString(k, v.joinToString("\n")).apply(); epoch++ }
    /** Home rows (by title) and apps in the order the owner chose, and the ones hidden from Home. Unlisted ones go after, in their usual order. */
    /** The rows were renamed (Your apps, Continue watching, Airing next); what an older version saved still counts under the new names. */
    private fun renamed(l: List<String>) = l.map { when (it) { "Your apps" -> "Your Apps"; "Continue watching" -> "Continue Watching"; "Airing next" -> "Airing Next"; else -> it } }
    var homeOrder: List<String> get() = renamed(strings("homeOrder")); set(v) = putStrings("homeOrder", v)
    /** Addons whose rows stay off Home (their manifest links). */
    var homeHiddenAddons: List<String> get() = strings("homeHiddenAddons"); set(v) = putStrings("homeHiddenAddons", v)
    var homeHidden: List<String> get() = renamed(strings("homeHidden")); set(v) = putStrings("homeHidden", v)
    var appOrder: List<String> get() = strings("appOrder"); set(v) = putStrings("appOrder", v)
    /** The top-bar pages in the owner's order, and the ones hidden (see Pages). */
    var pageOrder: List<String> get() = strings("pageOrder").map { if (it == "Downloads") "Media" else it }; set(v) = putStrings("pageOrder", v)
    var pageHidden: List<String> get() = strings("pageHidden").map { if (it == "Downloads") "Media" else it }; set(v) = putStrings("pageHidden", v)
    /** The pages that start off ([Pages.offByDefault]) and the owner switched on. */
    var pageShown: List<String> get() = strings("pageShown"); set(v) = putStrings("pageShown", v)
    /** Every page the owner has hidden, counting the ones that start off and were never switched on. */
    fun pagesOff(): List<String> = pageHidden + Pages.offByDefault.filter { it !in pageShown && it !in pageHidden }
    /** Saves the Arrange pages screen: [hidden] is what it shows as off. */
    fun savePages(order: List<String>, hidden: List<String>) { pageOrder = order; pageHidden = hidden.filter { it !in Pages.offByDefault }; pageShown = Pages.offByDefault.filter { it !in hidden } }
    fun pages(): List<String> = Pages.visible(Pages.all, pageOrder, pagesOff())

    /** Apps the owner pinned to the navigation bar, by package: each is a tab at the end of it that opens the app. */
    var pinnedApps: List<String> get() = strings("pinnedApps"); set(v) = putStrings("pinnedApps", v)

    var appHidden: List<String> get() = strings("appHidden"); set(v) = putStrings("appHidden", v)

    /** The package of the icon pack in use, or empty for the apps' own icons. */
    var iconPack: String get() = sp.getString("iconPack", "") ?: ""; set(v) { sp.edit().putString("iconPack", v).apply(); epoch++ }

    /** The names the owner gave apps, by package. */
    val appNames: Map<String, String> get() = strings("appNames").mapNotNull { l -> l.split('\t', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
    /** Names an app; a blank name puts its own name back. */
    fun setAppName(pkg: String, name: String) {
        val n = name.replace(Regex("\\s+"), " ").trim()
        putStrings("appNames", appNames.filterKeys { it != pkg }.map { "${it.key}\t${it.value}" } + if (n.isEmpty()) emptyList() else listOf("$pkg\t$n"))
    }
    /** Sort key for a home row: its place in [homeOrder], else Your Apps first, then Continue Watching and Airing Next, then the catalogs. */
    fun homeRank(title: String): Int = homeOrder.indexOf(title).let { if (it >= 0) it else when (title) { "Your Apps" -> -3; "Continue Watching" -> -2; "Airing Next" -> -1; else -> 5000 } }

    /** An upright phone keeps its page bar out of the way until the little handle at the bottom is tapped. */
    var hideNav: Boolean
        get() = sp.getBoolean("hideNav", false)
        set(v) { sp.edit().putBoolean("hideNav", v).apply(); epoch++ }

    /** Where the pages (Home, Live TV...) are listed: 0 across the top, 1 side bar, 2 side bar that stays hidden until Left is pressed. */
    var navStyle: Int
        get() = sp.getInt("navStyle", 0)
        set(v) { sp.edit().putInt("navStyle", v).apply(); epoch++ }

    /** The highlight colour: a place in [tv.myliststv.launcher.ui.Ui.ACCENTS] (the focus ring, selections, toggles, primary buttons). 0 is blue. */
    var accent: Int
        get() = sp.getInt("accent", 0)
        set(v) { sp.edit().putInt("accent", v).apply(); epoch++ }

    /** Remote button rules, see ButtonMap. */
    var buttonMap: String
        get() = sp.getString("buttonMap", "") ?: ""
        set(v) = sp.edit().putString("buttonMap", v).apply()
    /** The Button Mapper's master switch, and the buttons switched off one by one (key codes). */
    var mapperOn: Boolean
        get() = sp.getBoolean("mapperOn", true)
        set(v) = sp.edit().putBoolean("mapperOn", v).apply()
    /** "Customize Home Button": when off, Home does its factory jobs (single press: Home, double press: profile switcher). */
    var homeCustom: Boolean
        get() = sp.getBoolean("homeCustom", false)
        set(v) = sp.edit().putBoolean("homeCustom", v).apply()
    var buttonMapOff: List<String>
        get() = strings("buttonMapOff")
        set(v) = putStrings("buttonMapOff", v)

    /** The audio and subtitle language the viewer last chose for a title, so the next episode starts the same way. Null when never chosen. */
    fun recallTracks(metaId: String?): Pair<String?, String?> =
        (sp.getString("tr_$metaId", "|") ?: "|").split('|').let { it.getOrNull(0)?.ifEmpty { null } to it.getOrNull(1)?.ifEmpty { null } }

    fun rememberTrack(metaId: String?, audio: Boolean, lang: String) {
        if (metaId == null) return
        val (a, s) = recallTracks(metaId)
        sp.edit().putString("tr_$metaId", (if (audio) lang else a.orEmpty()) + "|" + (if (audio) s.orEmpty() else lang)).apply()
    }

    /** The "Airing Next" row on Home: the next episode of shows the account follows, soonest first. */
    /** With Airing Next on: a next-up episode that Airing Next already lists is left out of Continue Watching. */
    var hideUpcomingContinue: Boolean
        get() = sp.getBoolean("hideUpcomingContinue", true)
        set(v) { sp.edit().putBoolean("hideUpcomingContinue", v).apply(); epoch++ }
    var showAiring: Boolean
        get() = sp.getBoolean("showAiring", true)
        set(v) { sp.edit().putBoolean("showAiring", v).apply(); epoch++ }

    /** The last Airing Next answer for the profile in use (JSON), so Home shows it at once. */
    var airingJson: String
        get() = sp.getString(Profiles.key("airing"), "") ?: ""
        set(v) = sp.edit().putString(Profiles.key("airing"), v).apply()

    var showContinue: Boolean
        get() = sp.getBoolean("showCw", true)
        set(v) { sp.edit().putBoolean("showCw", v).apply(); epoch++ }

    /** Recovery code for this box's online backup. Empty until the first backup. */
    var backupCode: String
        get() = Secure.unwrap(sp.getString(Profiles.key("backupCode"), "") ?: "").orEmpty()
        set(v) = sp.edit().putString(Profiles.key("backupCode"), Secure.wrap(v)).apply()

    /** The signed-in My Lists addon link, or empty when using the default catalogs. */
    var accountLink: String
        get() = Secure.unwrap(sp.getString(Profiles.key("accountLink"), "") ?: "").orEmpty()
        set(v) = sp.edit().putString(Profiles.key("accountLink"), Secure.wrap(v)).apply()

    /** The Live TV playlist and guide links (any profile's): they often carry the provider's login, so they are kept wrapped like an addon link (see [Secure]). */
    private fun isLink(key: String) = key.substringBefore('_') in setOf("livePlaylist", "liveEpg", "livePlaylists", "liveEpgs")

    // Live TV (per profile): the playlist link, the programme guide link, the starred channels (one key per line), the channel last watched and the group last shown.
    var livePlaylist: String
        get() = Secure.unwrap(sp.getString(Profiles.key("livePlaylist"), "") ?: "").orEmpty()
        set(v) = sp.edit().putString(Profiles.key("livePlaylist"), Secure.wrap(v)).apply()
    var liveEpg: String
        get() = Secure.unwrap(sp.getString(Profiles.key("liveEpg"), "") ?: "").orEmpty()
        set(v) = sp.edit().putString(Profiles.key("liveEpg"), Secure.wrap(v)).apply()
    /** The playlists (a JSON list of name and link) and the programme guide links (a JSON list) added for Live TV. */
    var livePlaylists: String
        get() = Secure.unwrap(sp.getString(Profiles.key("livePlaylists"), "") ?: "").orEmpty()
        set(v) = sp.edit().putString(Profiles.key("livePlaylists"), Secure.wrap(v)).apply()
    var liveEpgs: String
        get() = Secure.unwrap(sp.getString(Profiles.key("liveEpgs"), "") ?: "").orEmpty()
        set(v) = sp.edit().putString(Profiles.key("liveEpgs"), Secure.wrap(v)).apply()
    // Sports (per profile; nothing here is secret): the leagues that are on (the region's usual ones until the viewer chooses), followed teams
    // ("league TAB id TAB name"), spoiler-free mode, and reminders ("game id TAB start TAB title").
    var sportsLeagues: List<String>
        get() = if (sp.getBoolean(Profiles.key("sportsChosen"), false)) strings(Profiles.key("sportsLeagues")) else emptyList()
        set(v) { putStrings(Profiles.key("sportsLeagues"), v); sp.edit().putBoolean(Profiles.key("sportsChosen"), true).apply() }
    var sportsTeams: List<String> get() = strings(Profiles.key("sportsTeams")); set(v) = putStrings(Profiles.key("sportsTeams"), v)
    var sportsWords: List<String> get() = strings(Profiles.key("sportsWords")); set(v) = putStrings(Profiles.key("sportsWords"), v)
    var sportsPicks: List<String> get() = strings(Profiles.key("sportsPicks")); set(v) = putStrings(Profiles.key("sportsPicks"), v)
    var sportsOrder: List<String> get() = strings(Profiles.key("sportsOrder")); set(v) = putStrings(Profiles.key("sportsOrder"), v)
    /** Leagues the viewer added to All events without following them, and usual leagues of the country the viewer took off it. */
    var sportsShown: List<String> get() = strings(Profiles.key("sportsShown")); set(v) = putStrings(Profiles.key("sportsShown"), v)
    var sportsHidden: List<String> get() = strings(Profiles.key("sportsHidden")); set(v) = putStrings(Profiles.key("sportsHidden"), v)
    var sportsRemind: List<String> get() = strings(Profiles.key("sportsRemind")); set(v) = putStrings(Profiles.key("sportsRemind"), v)
    /** Sports: a card slides in from the right when a followed team scores, and a game of a followed team is announced shortly before it starts. */
    var sportsAlerts: Boolean get() = sp.getBoolean(Profiles.key("sportsAlerts"), true); set(v) { sp.edit().putBoolean(Profiles.key("sportsAlerts"), v).apply() }
    /** Seconds a score card waits after the score before it slides in (on top of Score Delay), and whether the card of the game being watched on the live player is left out. */
    var sportsCardDelay: Int get() = sp.getInt(Profiles.key("sportsCardDelay"), 0); set(v) { sp.edit().putInt(Profiles.key("sportsCardDelay"), v).apply() }
    var sportsHideWatched: Boolean get() = sp.getBoolean(Profiles.key("sportsHideWatched"), true); set(v) { sp.edit().putBoolean(Profiles.key("sportsHideWatched"), v).apply() }
    var sportsRemindTeams: Boolean get() = sp.getBoolean(Profiles.key("sportsRemindTeams"), false); set(v) { sp.edit().putBoolean(Profiles.key("sportsRemindTeams"), v).apply() }
    var sportsRemindMin: Int get() = sp.getInt(Profiles.key("sportsRemindMin"), 30); set(v) { sp.edit().putInt(Profiles.key("sportsRemindMin"), v).apply() }
    /** The channel picked for a league network ("network id TAB channel key"). */
    var sportsNetworks: List<String> get() = strings(Profiles.key("sportsNetworks")); set(v) = putStrings(Profiles.key("sportsNetworks"), v)
    /** Score Delay in seconds (0 = off), the region or language of the channels a game lists ("" = all), the channel groups to put first, and switching to a game by itself. */
    var sportsDelay: Int get() = sp.getInt(Profiles.key("sportsDelay"), 0); set(v) { sp.edit().putInt(Profiles.key("sportsDelay"), v).apply(); epoch++ }
    var sportsRegion: String get() = sp.getString(Profiles.key("sportsRegion"), "") ?: ""; set(v) { sp.edit().putString(Profiles.key("sportsRegion"), v).apply() }
    var sportsGroups: List<String> get() = strings(Profiles.key("sportsGroups")); set(v) = putStrings(Profiles.key("sportsGroups"), v)
    var sportsSwitch: Boolean get() = sp.getBoolean(Profiles.key("sportsSwitch"), false); set(v) { sp.edit().putBoolean(Profiles.key("sportsSwitch"), v).apply() }
    var hideScores: Boolean
        get() = sp.getBoolean(Profiles.key("hideScores"), false)
        set(v) { sp.edit().putBoolean(Profiles.key("hideScores"), v).apply(); epoch++ }

    /** Set once this profile's Live TV lists have been joined with the account's (or changed here), so a change such as removing the last playlist is sent too. */
    var liveTouched: Boolean
        get() = sp.getBoolean(Profiles.key("liveTouched"), false)
        set(v) = sp.edit().putBoolean(Profiles.key("liveTouched"), v).apply()
    /** Live TV: the groups of the playlist (Broadcast, News, ...) hidden from the row of group buttons. */
    var liveHiddenGroups: List<String> get() = strings(Profiles.key("liveHiddenGroups")); set(v) = putStrings(Profiles.key("liveHiddenGroups"), v)
    var liveFavs: String
        get() = sp.getString(Profiles.key("liveFavs"), "") ?: ""
        set(v) = sp.edit().putString(Profiles.key("liveFavs"), v).apply()
    var liveLast: String
        get() = sp.getString(Profiles.key("liveLast"), "") ?: ""
        set(v) = sp.edit().putString(Profiles.key("liveLast"), v).apply()
    var liveGroup: String
        get() = sp.getString(Profiles.key("liveGroup"), "") ?: ""
        set(v) = sp.edit().putString(Profiles.key("liveGroup"), v).apply()

    /** The My Lists account name of the profile in use, shown as "Signed in as ...". Empty until the account tells us. */
    var accountName: String
        get() = sp.getString(Profiles.key("accountName"), "") ?: ""
        set(v) = sp.edit().putString(Profiles.key("accountName"), v).apply()

    /** Another profile's account link (for the addons a profile shares from it). */
    fun accountLinkOf(id: String): String = Secure.unwrap(sp.getString(Profiles.key("accountLink", id), "") ?: "").orEmpty()

    /** Minutes away from the launcher after which it asks who is watching again (0: never). Only matters with more than one profile. */
    var profileTimeoutMin: Int get() = sp.getInt("profileTimeoutMin", 30); set(v) { sp.edit().putInt("profileTimeoutMin", v).apply() }
    var exactAlarmAsked: Boolean get() = sp.getBoolean("exactAlarmAsked", false); set(v) { sp.edit().putBoolean("exactAlarmAsked", v).apply() }
    var profileLeftAt: Long get() = sp.getLong("profileLeftAt", 0L); set(v) { sp.edit().putLong("profileLeftAt", v).apply() }
    var lastBackup: Long
        get() = sp.getLong(Profiles.key("lastBackup"), 0L)
        set(v) = sp.edit().putLong(Profiles.key("lastBackup"), v).apply()

    /** Forgets what a removed profile kept here. */
    fun forget(id: String) { sp.edit().remove(Profiles.key("accountName", id)).remove(Profiles.key("accountLink", id)).remove(Profiles.key("backupCode", id)).remove(Profiles.key("lastBackup", id)).apply() }

    /**
     * Settings as JSON for a backup. The recovery code, last-backup time and first-run flag stay on the box. Live TV links go in readable: the backup is
     * encrypted with the recovery code, and this box's Keystore key cannot open them on another box ([import] wraps them again there).
     */
    /** What a backup carries: every setting but the sign-in, the backup's own code and marks, and this box's own state. */
    private fun backedUp(k: String) = !k.startsWith("tr_") && !k.startsWith("accountLink") && !k.startsWith("airing") && !k.startsWith("backupCode") && !k.startsWith("lastBackup") && k != "setupDone"

    fun export(): org.json.JSONObject = org.json.JSONObject(sp.all.filterKeys(::backedUp)
        .mapValues { (k, v) -> if (isLink(k) && v is String) Secure.unwrap(v) else v }.filterValues { it != null })

    /** Restores what [export] made. Only names a backup carries are taken; a number keeps the type this box stores it as (a backup's JSON does not say). */
    fun import(o: org.json.JSONObject) {
        val e = sp.edit(); val have = sp.all
        o.keys().forEach { k ->
            if (!backedUp(k) || !Regex("[A-Za-z0-9_.-]+").matches(k)) return@forEach
            when (val v = o.get(k)) {
                is Boolean -> e.putBoolean(k, v)
                is String -> e.putString(k, if (isLink(k)) Secure.wrap(v) else v)
                is Number -> when (have[k]) {
                    is Long -> e.putLong(k, v.toLong()); is Float -> e.putFloat(k, v.toFloat()); is Int -> e.putInt(k, v.toInt())
                    else -> if (v is Double || v is Float) e.putFloat(k, v.toFloat()) else if (v.toLong() in Int.MIN_VALUE..Int.MAX_VALUE) e.putInt(k, v.toInt()) else e.putLong(k, v.toLong())
                }
            }
        }
        e.apply()
    }

    /** A phone posts a notification for each new episode of a show in the Library (or one followed with the bell button). */
    var episodeNotes: Boolean
        get() = sp.getBoolean("episodeNotes", true)
        set(v) = sp.edit().putBoolean("episodeNotes", v).apply()
    var askedNotes: Boolean
        get() = sp.getBoolean("askedNotes", false)
        set(v) = sp.edit().putBoolean("askedNotes", v).apply()

    var setupDone: Boolean
        get() = sp.getBoolean("setupDone", false)
        set(v) = sp.edit().putBoolean("setupDone", v).apply()

    var advanced: Boolean
        get() = sp.getBoolean("advanced", false)
        set(v) = sp.edit().putBoolean("advanced", v).apply()

    fun isLowRamBox(): Boolean {
        val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return am.isLowRamDevice || am.memoryClass <= 128
    }

    fun lite(): Boolean = when (liteMode) { "On" -> true; "Off" -> false; else -> isLowRamBox() }

    /** The highest resolution to prefer. Auto keeps weak boxes at 1080p so 4K streams are not picked for them. */
    fun effectiveMaxResolution(): Int = if (maxResolution > 0) maxResolution else if (isLowRamBox()) 1080 else 2160

    fun memoryCacheBytes(): Int = if (lite()) 5 * 1024 * 1024 else 10 * 1024 * 1024
}
