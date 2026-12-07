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

    private val SPLIT = Regex("\\s+(?:vs\\.?|v\\.?|@|at|-|\u2013|\u2014)\\s+", RegexOption.IGNORE_CASE)
    /** Words that make one school another ("Michigan" is not "Michigan State", "Ball State" is not "Michigan State"). */
    private val MODIFIERS = setOf("state", "st", "tech", "christian", "university", "college", "north", "south", "east", "west", "northern", "southern", "eastern", "western", "central", "womens", "mens", "a", "m", "am", "intl", "international", "oh")

    /** Two words are the same word when they are equal or one is a short form of the other: "E" is "Eastern", "St" is "State" or "Saint", "Chrs" is "Christian". */
    private fun sameWord(a: String, b: String): Boolean {
        val (s, l) = if (a.length <= b.length) a to b else b to a
        if (s == l || l.startsWith(s)) return true
        if (s.length < 3 || s[0] != l[0]) return false
        var i = 0
        for (ch in l) if (i < s.length && ch == s[i]) i++
        return i == s.length
    }

    /**
     * Is the listing's side [side] this team? They share a word that names a school (not "State" or "North"), and what is left over on either side is no word that makes
     * another school: a listing may leave off the nickname ("Clemson" for "Clemson Tigers") or carry a label ("NCAAB: Clemson"), but "Michigan State" is not "Michigan" or "E Michigan".
     */
    private fun sameTeam(team: String, side: String): Boolean {
        val t = norm(team).split(' ').filter { it.isNotEmpty() }; val x = norm(side).split(' ').filter { it.isNotEmpty() }
        if (t.isEmpty() || x.isEmpty()) return false
        val freeX = x.toMutableList(); val freeT = ArrayList<String>(); var named = false
        for (w in t) { val at = freeX.indexOfFirst { sameWord(w, it) }; if (at < 0) freeT += w else { if (w !in MODIFIERS && w.length >= 3) named = true; freeX.removeAt(at) } }
        return named && (freeT + freeX).none { it in MODIFIERS }
    }

    /**
     * Does the listing [name] (with its [desc]ription) name this game? A name such as "Pensacola Christian vs West Florida" or "LIVE: Monmouth vs Lehigh Dec 05 2:00PM ET" is
     * read as two sides, and each side must be one of the two teams (so "Michigan State vs Drake" is not "E Michigan vs Ball State", although both have "Michigan" and "State"). A listing
     * with no two sides falls back to the teams' words anywhere in the text; an event with no teams needs every word of its title of four letters or more.
     */
    fun matches(g: SportsGame, name: String, desc: String = ""): Boolean {
        val home = g.home; val away = g.away
        if (home != null && away != null) {
            val sides = name.split(SPLIT)
            if (sides.size >= 2) return (0 until sides.size - 1).any { i -> (sameTeam(home.name, sides[i]) && sameTeam(away.name, sides[i + 1])) || (sameTeam(away.name, sides[i]) && sameTeam(home.name, sides[i + 1])) }
        }
        val t = " " + norm("$name $desc") + " "
        fun has(w: String) = t.contains(" $w ")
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
                metas?.filter { matches(g, it.name, it.description.orEmpty()) }?.take(MAX_PER_ADDON)?.forEach { m -> if (out.none { it.addon === a && it.meta.id == m.id }) out += Found(a, m) }
                if (--pending == 0) ArrayList(out) else null
            }
            if (list != null) Http.post { done(list) }
        }
    }
}
