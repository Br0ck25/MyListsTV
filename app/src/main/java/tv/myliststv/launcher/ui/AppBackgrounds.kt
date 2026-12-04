package tv.myliststv.launcher.ui

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import tv.myliststv.launcher.App
import tv.myliststv.launcher.data.Prefs

/**
 * The colour behind one app's card in the Apps row, chosen by pressing and holding the app (Change background). An app without a choice keeps the usual card colour.
 * Kept in the settings file so a backup carries it.
 */
object AppBackgrounds {
    val CHOICES get() = Ui.APP_BACKGROUNDS
    private const val KEY = "appBgs"
    private fun sp() = App.instance.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** "package<TAB>colour" lines to a map. */
    internal fun parse(s: String): Map<String, Int> = s.split('\n').mapNotNull { l -> l.split('\t').takeIf { it.size == 2 }?.let { p -> p[1].toIntOrNull()?.let { p[0] to it } } }.toMap()
    internal fun format(m: Map<String, Int>) = m.entries.joinToString("\n") { "${it.key}\t${it.value}" }

    fun of(pkg: String): Int? = parse(sp().getString(KEY, "") ?: "")[pkg]

    /** The picture behind one app, when the owner gave it one (it wins over a colour). */
    fun file(c: Context, pkg: String) = File(File(c.filesDir, "appbg"), "$pkg.jpg")

    private val pictures = object : LruCache<String, Bitmap>(12) {}

    /** The picture for [pkg] or null; a picture that was replaced is read again. */
    fun picture(c: Context, pkg: String): Bitmap? {
        val f = file(c, pkg); if (!f.exists()) return null
        val k = "${f.path}:${f.lastModified()}"
        return pictures.get(k) ?: BitmapFactory.decodeFile(f.path)?.also { pictures.put(k, it) }
    }

    /** Saves [color] for [pkg] (dropping its picture), or the usual card again when null. */
    fun set(pkg: String, color: Int?) {
        file(App.instance, pkg).delete()
        val m = parse(sp().getString(KEY, "") ?: "").toMutableMap()
        if (color == null) m.remove(pkg) else m[pkg] = color
        sp().edit().putString(KEY, format(m)).apply(); Prefs.bump()
    }

    /** The long-press choice list: [pictures] first (ways to give the app a picture), then the colours; [redraw] runs after a change. */
    fun menu(act: Activity, label: String, pkg: String, pictures: List<Pair<String, () -> Unit>>, redraw: () -> Unit) {
        val items = ArrayList<Pair<String, () -> Unit>>(pictures)
        CHOICES.forEach { c -> items += c.name to { set(pkg, c.color); redraw() } }
        if (of(pkg) != null || file(act, pkg).exists()) items += "Back to the usual card" to { set(pkg, null); redraw() }
        Sheet.menu(act, "Background for $label", "A picture of your own or a colour, behind this app on Home.", items)
    }
}
