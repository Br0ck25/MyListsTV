package tv.myliststv.launcher.data

/**
 * Where to watch a game, from the viewer's own Live TV playlists and guide (nothing is looked up elsewhere): a channel whose guide has the game on
 * (both team names in a programme that is on, or starts within the game's window), then a channel that is the game's network (the feed says "ESPN2";
 * a channel called "US: ESPN2 HD" is it). A channel the viewer picked for the game, or for every game of its league, comes first. Pure, so it is tested.
 */
object SportsWatch {
    /** [why]: PICKED, GUIDE (the guide shows this game) or NETWORK (the game's network, so it may be on it). */
    enum class Why { PICKED, GUIDE, NETWORK }
    class Match(val channel: LiveTv.Channel, val programme: LiveTv.Programme?, val why: Why, val onNow: Boolean)

    private const val BEFORE_MS = 20 * 60_000L
    private const val WINDOW_MS = 4 * 3600_000L
    const val MAX = 8

    /** Lower case letters and digits only, so "Tampa Bay" and "tampa-bay" are the same. */
    fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    private fun tokens(s: String) = s.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }

    /** Does the channel's name say it is [network]? Whole words, ignoring noise such as HD or a country: "US: ESPN2 HD" is "ESPN2", but "ESPN" is not "ESPN2" and "ABC" is not "ABC News". A "+" network is a streaming service, not a channel. */
    fun isNetwork(channelName: String, network: String): Boolean {
        if ('+' in network) return false
        val want = tokens(network).filter { it !in NOISE }; if (want.isEmpty()) return false
        return tokens(channelName).filter { it !in NOISE } == want
    }
    private val NOISE = setOf("hd", "fhd", "uhd", "sd", "4k", "us", "usa", "uk", "ca", "tv", "channel", "live", "east", "west", "network")

    /** Does the programme text have both teams? (Short names such as "Panthers", or the full ones the guide may use.) */
    fun showsGame(g: SportsGame, p: LiveTv.Programme): Boolean {
        val a = g.away?.name?.let(::norm).orEmpty(); val h = g.home?.name?.let(::norm).orEmpty()
        if (a.isEmpty() || h.isEmpty()) return g.title.isNotBlank() && norm(p.title).contains(norm(g.title)) && norm(g.title).length > 6
        val text = norm(p.title + " " + p.desc)
        return text.contains(a) && text.contains(h)
    }

    /**
     * The channels to offer for [g], best first (at most [MAX]). [picks] are channel keys the viewer chose for this game or its league;
     * [guide] gives a channel's programmes.
     */
    fun find(g: SportsGame, channels: List<LiveTv.Channel>, guide: (LiveTv.Channel) -> List<LiveTv.Programme>, picks: Set<String>, now: Long, allRegions: Boolean = false): List<Match> {
        val out = LinkedHashMap<String, Match>()
        channels.filter { it.key in picks }.forEach { c -> out[c.key] = Match(c, guide(c).firstOrNull { it.start <= now && now < it.stop }, Why.PICKED, true) }
        val from = g.start - BEFORE_MS; val to = g.start + WINDOW_MS
        for (c in channels) {
            if (c.key in out) continue
            val p = guide(c).firstOrNull { it.stop > from && it.start < to && (g.state != GameState.FINAL) && showsGame(g, it) } ?: continue
            out[c.key] = Match(c, p, Why.GUIDE, p.start <= now && now < p.stop)
        }
        if (g.networks.isNotEmpty()) for (c in channels) {
            if (c.key in out) continue
            if (g.networks.any { isNetwork(c.name, it) }) out[c.key] = Match(c, guide(c).firstOrNull { it.start <= now && now < it.stop }, Why.NETWORK, false)
        }
        val groups = Prefs.sportsGroups.map { it.lowercase().trim() }.toSet(); val region = Prefs.sportsRegion
        var list = out.values.toList()
        // The chosen region's channels only (the viewer's own picks stay), when that leaves something; the rest are one tap away
        if (region.isNotBlank() && !allRegions) list.filter { it.why == Why.PICKED || SportsRegions.includes(it.channel, region) }.takeIf { it.isNotEmpty() }?.let { list = it }
        return list.sortedWith(compareBy({ it.why.ordinal }, { -SportsRegions.rank(it.channel, groups, region) }, { !it.onNow }, { it.channel.number })).take(MAX)
    }

    // ---- Channels the viewer picked, kept as "<scope>\t<channelKey>": the scope is one game ("game:<id>"), one team ("team:<league>:<teamId>"), or, for an
    // event with no two teams, its league ("league:<league>")

    /** The scopes a channel can be picked for on [g]: this game, each team of it (so "Every Kentucky game"), or the league when there are no teams. */
    fun scopes(g: SportsGame, leagueName: String): List<Pair<String, String>> =
        listOf("Just this game" to "game:${g.id}") +
            (listOfNotNull(g.home, g.away).filter { it.id.isNotEmpty() }.map { "Every ${it.name} game" to "team:${g.league}:${it.id}" }.ifEmpty { listOf("Every $leagueName game" to "league:${g.league}") })

    private fun keysOf(g: SportsGame) = setOfNotNull("game:${g.id}", "league:${g.league}", g.home?.takeIf { it.id.isNotEmpty() }?.let { "team:${g.league}:${it.id}" }, g.away?.takeIf { it.id.isNotEmpty() }?.let { "team:${g.league}:${it.id}" })

    fun picksFor(g: SportsGame): Set<String> { val k = keysOf(g); return Prefs.sportsPicks.mapNotNull { l -> l.split('\t').takeIf { it.size == 2 } }.filter { it[0] in k }.map { it[1] }.toSet() }

    /** Remembers [channelKey] for [scope] (one of the keys from [scopes]). */
    fun pick(g: SportsGame, channelKey: String, scope: String) {
        Prefs.sportsPicks = (Prefs.sportsPicks.filter { it != "$scope\t$channelKey" } + "$scope\t$channelKey").takeLast(80)
    }

    /** Takes the viewer's pick off for this game and for its teams. */
    fun unpick(g: SportsGame, channelKey: String) { val k = keysOf(g); Prefs.sportsPicks = Prefs.sportsPicks.filter { l -> l.split('\t').let { it.size != 2 || it[1] != channelKey || it[0] !in k } } }
}
