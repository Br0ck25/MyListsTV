package tv.myliststv.launcher.data

/**
 * What Multiview is showing: up to four panes (two on a low-memory box, see [most]), each a Live TV channel's key (kept in memory only, so a pane is empty again when the app is closed).
 * [count] is how many panes are on screen (2 or 4); channels in panes past it are kept for when the layout grows again.
 */
object SportsMultiview {
    const val MAX = 4
    var count = 2
    val keys = arrayOfNulls<String>(MAX)
    var audible = 0

    /** How many panes this box can play at once: two on a low-memory box (each pane is a video decoder and a buffer), else four. */
    fun most() = if (Prefs.isLowRamBox()) 2 else MAX

    /** Puts [key] in the first empty pane (growing to four when the two are full and the box can). The pane it went in, or -1 when all are taken. */
    fun add(key: String): Int {
        var at = (0 until count).firstOrNull { keys[it] == null }
        if (at == null && count < most()) { count = most(); at = (0 until count).firstOrNull { keys[it] == null } }
        if (at == null) return -1
        keys[at] = key
        return at
    }

    fun clear(i: Int) { keys.getOrNull(i)?.let { keys[i] = null } }
    fun set(i: Int, key: String?) { if (i in 0 until MAX) keys[i] = key }
    fun toggleLayout() { count = if (count == 2) most() else 2; if (audible >= count) audible = 0 }
    fun filled() = (0 until count).count { keys[it] != null }
    fun reset() { count = 2; audible = 0; for (i in 0 until MAX) keys[i] = null }
}
