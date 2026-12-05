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

    /** The pictures read so far, by app, with the file's time so a replaced one is read again. Counted in bytes: a 480 by 270 picture is about 260 KB. */
    internal class Pic(val stamp: Long, val bmp: Bitmap)
    internal val pictures = object : LruCache<String, Pic>(4 * 1024 * 1024) { override fun sizeOf(key: String, value: Pic) = value.bmp.byteCount }

    /** The picture behind [pkg] when the owner gave it one, from memory only: safe while drawing a card. [load] reads them first. */
    fun picture(pkg: String): Bitmap? = pictures.get(pkg)?.bmp

    /** Reads the pictures of [pkgs] that are new or were replaced. Not for the main thread. */
    fun load(c: Context, pkgs: List<String>) = pkgs.forEach { pkg ->
        val f = file(c, pkg); val stamp = f.lastModified()   // 0 when there is no file
        if (stamp == 0L) pictures.remove(pkg)
        else if (pictures.get(pkg)?.stamp != stamp) BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 })?.let { pictures.put(pkg, Pic(stamp, it)) }
    }

    /** Saves [color] for [pkg] (dropping its picture), or the usual card again when null. */
    fun set(pkg: String, color: Int?) {
        file(App.instance, pkg).delete(); pictures.remove(pkg)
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
