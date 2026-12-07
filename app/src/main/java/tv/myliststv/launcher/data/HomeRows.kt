package tv.myliststv.launcher.data

/** The order of the rows on Home, for a page that moves one row at a time (an addon's page in Settings). Saves the whole order, as Reorder Home Catalogs did. */
object HomeRows {
    /** Every row on Home, in the order it shows. */
    fun order(): List<String> {
        val titles = listOf("Continue Watching", "Airing Next") + Catalogs.browseRows(null, 40).map { (_, c) -> Catalogs.rowTitle(c) } + (if (Prefs.showCollections) Collections.knownTitles else emptyList())
        return titles.distinct().sortedBy { Prefs.homeRank(it) }
    }

    /** Moves [title] one place among [mine] (the rows of its addon): it swaps places with the next one of them up or down. */
    fun move(title: String, mine: List<String>, delta: Int) {
        val all = order().toMutableList()
        val from = all.indexOf(title); if (from < 0) return
        val others = all.filter { it in mine && it != title }
        val target = (if (delta < 0) others.lastOrNull { all.indexOf(it) < from } else others.firstOrNull { all.indexOf(it) > from }) ?: return
        all.remove(title)
        val at = all.indexOf(target).let { if (delta < 0) it else it + 1 }
        all.add(at.coerceIn(0, all.size), title)
        Prefs.homeOrder = all
    }

    fun hide(title: String, hidden: Boolean) { Prefs.homeHidden = if (hidden) Prefs.homeHidden + title else Prefs.homeHidden - title }
}
