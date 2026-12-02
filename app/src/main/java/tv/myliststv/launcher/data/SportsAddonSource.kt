package tv.myliststv.launcher.data

/**
 * Games from the sports addons the viewer already has installed. Nothing to switch on: every enabled addon is looked at, and one counts as a sports addon when it has
 * catalogs of live events (a type that is not movie or series, such as "tv" or "sport") that need no search word. A game on the Sports page is found in those lists by
 * both team names, and the addon's streams for it are fetched only when the viewer opens one.
 */
object SportsAddonSource {
    class Found(val addon: Addon, val meta: Meta)

    private val LIVE_TYPES = setOf("tv", "sport", "sports", "event", "events", "channel", "live")
    private const val MAX_CATALOGS = 3
    private const val MAX_PER_ADDON = 3

    private fun norm(s: String) = SportsNetworks.norm(s)

    /** The words that name a team in a listing: its whole name, or its first or last word when that is long enough ("Kentucky Wildcats" is "kentucky" or "wildcats"). */
    private fun words(t: SportsTeam): List<String> = listOf(norm(t.name), norm(t.name).substringAfterLast(' ').takeIf { it.length >= 4 }, norm(t.name).substringBefore(' ').takeIf { it.length >= 4 }).filterNotNull().distinct()

    /** Does [text] (a listing's name and description) name this game: both teams, or for an event with no teams every word of its title of four letters or more. */
    fun matches(g: SportsGame, text: String): Boolean {
        val t = " " + norm(text) + " "
        fun has(w: String) = t.contains(" $w ")
        val home = g.home; val away = g.away
        if (home != null && away != null) return words(home).any(::has) && words(away).any(::has)
        val title = norm(g.title).split(' ').filter { it.length >= 4 }
        return title.size >= 2 && title.all(::has)
    }

    fun liveCatalogs(a: Addon): List<CatalogDef> = a.manifest.catalogs.filter { it.type.lowercase() in LIVE_TYPES && !it.searchRequired }.take(MAX_CATALOGS)

    /** Every addon at once; [done] gets what is found, on the main thread. Games that are finished have nothing here. */
    fun find(g: SportsGame, addons: List<Addon> = Catalogs.enabled(), done: (List<Found>) -> Unit) {
        if (g.state == GameState.FINAL || g.state == GameState.OTHER) { Http.post { done(emptyList()) }; return }
        val sports = addons.map { it to liveCatalogs(it) }.filter { it.second.isNotEmpty() }
        if (sports.isEmpty()) { Http.post { done(emptyList()) }; return }
        val out = ArrayList<Found>(); var pending = sports.sumOf { it.second.size }
        for ((a, cats) in sports) for (c in cats) Catalogs.load(a, c) { metas, _ ->
            val list = synchronized(out) {
                metas?.filter { matches(g, it.name + " " + it.description.orEmpty()) }?.take(MAX_PER_ADDON)?.forEach { m -> if (out.none { it.addon === a && it.meta.id == m.id }) out += Found(a, m) }
                if (--pending == 0) ArrayList(out) else null
            }
            if (list != null) Http.post { done(list) }
        }
    }
}
