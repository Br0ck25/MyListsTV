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
    fun find(g: SportsGame, channels: List<LiveTv.Channel>, guide: (LiveTv.Channel) -> List<LiveTv.Programme>, picks: Set<String>, now: Long): List<Match> {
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
        return out.values.sortedWith(compareBy({ it.why.ordinal }, { !it.onNow }, { it.channel.number })).take(MAX)
    }

    // ---- Channels the viewer picked: "game:<id>\t<channelKey>" for one game, "league:<league>\t<channelKey>" for every game of a league

    fun picksFor(g: SportsGame): Set<String> = Prefs.sportsPicks.mapNotNull { l -> l.split('\t').takeIf { it.size == 2 } }
        .filter { it[0] == "game:${g.id}" || it[0] == "league:${g.league}" }.map { it[1] }.toSet()

    fun pick(g: SportsGame, channelKey: String, everyGame: Boolean) {
        val k = if (everyGame) "league:${g.league}" else "game:${g.id}"
        Prefs.sportsPicks = (Prefs.sportsPicks.filter { it != "$k\t$channelKey" } + "$k\t$channelKey").takeLast(60)
    }

    /** Takes the viewer's pick off (for this game and for its league). */
    fun unpick(g: SportsGame, channelKey: String) { Prefs.sportsPicks = Prefs.sportsPicks.filter { it != "game:${g.id}\t$channelKey" && it != "league:${g.league}\t$channelKey" } }
}
