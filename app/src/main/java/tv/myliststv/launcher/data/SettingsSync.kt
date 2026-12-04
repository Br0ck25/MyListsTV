package tv.myliststv.launcher.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import tv.myliststv.launcher.App

/**
 * The look and the choices a viewer makes once and expects on every box that is signed in to the account: Home row order and hidden rows, the order of the pages,
 * colour, card size and tall or wide posters, what Home shows, how playback and subtitles behave, and how early recordings start and how late they end. They travel
 * with the addon list and the Sports and Live TV settings ([SetupSync], [PrefsSync]), so the account is the one place they are kept.
 *
 * Only the names in [items] are ever sent or taken from the account. What is about one box (its screen, sound and decoder choices, the remote's buttons, where the
 * pages are listed, which apps it has and what they are called), a secret, or a flag set by first-run does not travel. A setting the account does not have is left as
 * it is here, and one only this box has is sent, so an older account record cannot reset a box and nothing is lost when a box joins.
 */
object SettingsSync {
    /** [wire] is the name on the account; [store] the preference file the box keeps it in; [kind] 's' text, 'b' on or off, 'n' whole number. */
    class Item(val wire: String, val store: String, val key: String, val kind: Char)

    private fun s(k: String) = Item(k, "settings", k, 's'); private fun b(k: String) = Item(k, "settings", k, 'b'); private fun n(k: String) = Item(k, "settings", k, 'n')

    val items: List<Item> = listOf(
        s("homeOrder"), s("homeHidden"), s("homeHiddenAddons"), s("pageOrder"), s("pageHidden"), s("pageShown"), s("subLang"),
        b("autoPick"), b("fallbackOn"), b("skipIntro"), b("autoNext"), b("showAiring"), b("showCw"), b("hideUpcomingContinue"), b("collections"), b("extraDetails"), b("horizontalPosters"), b("appsRow"),
        n("accent"), n("cardSize"), n("fallbackTries"), n("startupTimeout"),
        Item("playerSubBg", "player", "subBg", 's'), Item("playerAskResume", "player", "askResume", 'b'), Item("playerSubSize", "player", "subSize", 'n'),
        Item("recPre", "recs", "recPre", 'n'), Item("recPost", "recs", "recPost", 'n'), Item("recSportsPre", "recs", "recSportsPre", 'n'), Item("recSportsPost", "recs", "recSportsPost", 'n'),
    )

    private const val DEBOUNCE_MS = 2_000L
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var last = ""

    private fun sp(store: String): SharedPreferences = App.instance.getSharedPreferences(store, Context.MODE_PRIVATE)

    /** The settings as they are now: only the ones that have been set on this box. */
    fun toJson(): JSONObject {
        val o = JSONObject()
        for (i in items) { val p = sp(i.store); if (!p.contains(i.key)) continue
            try { when (i.kind) { 's' -> o.put(i.wire, p.getString(i.key, "")); 'b' -> o.put(i.wire, p.getBoolean(i.key, false)); else -> o.put(i.wire, p.getInt(i.key, 0)) } } catch (_: ClassCastException) { } }
        return o
    }

    fun hasAny() = toJson().length() > 0

    private fun same(i: Item, v: Any?): Boolean { val p = sp(i.store); return try { when (i.kind) { 's' -> p.getString(i.key, "") == v; 'b' -> p.getBoolean(i.key, false) == v; else -> v is Number && p.getInt(i.key, 0) == v.toInt() } } catch (_: ClassCastException) { false } }

    /**
     * Takes the account's values for the settings it has and a box can use ([o] may be the whole prefs object; names not in [items] and values of the wrong kind are
     * ignored). Returns true when this box has a setting the account does not, which then has to be sent. With [keepMine] (this box is joining the account, as after
     * signing in again) a setting this box already has is kept and sent up instead: the layout a viewer set up here is theirs, and a box with nothing set takes the account's.
     */
    fun apply(o: JSONObject, keepMine: Boolean = false): Boolean {
        val edits = HashMap<String, SharedPreferences.Editor>()
        fun ed(store: String) = edits.getOrPut(store) { sp(store).edit() }
        var onlyHere = false
        for (i in items) {
            if (!o.has(i.wire)) { if (sp(i.store).contains(i.key)) onlyHere = true; continue }
            if (keepMine && sp(i.store).contains(i.key)) { if (!same(i, o.opt(i.wire))) onlyHere = true; continue }
            val v = o.opt(i.wire)
            when {
                i.kind == 's' && v is String -> ed(i.store).putString(i.key, v)
                i.kind == 'b' && v is Boolean -> ed(i.store).putBoolean(i.key, v)
                i.kind == 'n' && (v is Int || v is Long) -> ed(i.store).putInt(i.key, (v as Number).toInt())
            }
        }
        edits.values.forEach { it.apply() }
        last = toJson().toString()
        if (edits.isNotEmpty()) Prefs.bump()
        return onlyHere
    }

    /** Looks for changes made by the viewer and sends them a moment later, once for several quick ones. Call once at start-up. */
    fun install() {
        last = try { toJson().toString() } catch (_: Exception) { "" }
        for (store in items.map { it.store }.distinct()) {
            val names = items.filter { it.store == store }.map { it.key }.toSet()
            val l = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == null || key !in names) return@OnSharedPreferenceChangeListener
                handler.removeCallbacks(send); handler.postDelayed(send, DEBOUNCE_MS)
            }
            keep += l; sp(store).registerOnSharedPreferenceChangeListener(l)
        }
    }

    /** Held so the system, which keeps only a weak reference to a listener, does not drop them. */
    private val keep = ArrayList<SharedPreferences.OnSharedPreferenceChangeListener>()

    private val send = Runnable {
        val now = toJson().toString()
        if (now != last) { last = now; SetupSync.push() }
    }
}
