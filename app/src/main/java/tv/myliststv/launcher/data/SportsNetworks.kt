package tv.myliststv.launcher.data

/**
 * A league's (or a sport's) own channel: NFL Network, NBA TV, Golf Channel. [words] are what its name says (lowercase, as [SportsNetworks.norm] writes them); a channel
 * with any of [not] in its name is another channel (RedZone is not NFL Network). Found among the viewer's own channels by name only, so it costs nothing.
 */
class LeagueNetwork(val id: String, val sport: String, val name: String, val mark: String, val colorHex: String, val words: List<String>, val not: List<String> = emptyList())

/** The colour of the network as a number. */
val LeagueNetwork.color: Int get() = SportsParse.color(colorHex)

/** A network on the page: the channel it plays on, and the other copies of it the viewer has. */
class NetworkTile(val network: LeagueNetwork, val lead: LiveTv.Channel?, val others: List<LiveTv.Channel>, val picked: Boolean)

object SportsNetworks {
    val all: List<LeagueNetwork> = listOf(
        LeagueNetwork("nfl", "Football", "NFL Network", "NFL", "1C4F9C", listOf("nfl network"), listOf("redzone", "red zone")),
        LeagueNetwork("redzone", "Football", "NFL RedZone", "RZ", "A8322D", listOf("redzone", "red zone")),
        LeagueNetwork("nbatv", "Basketball", "NBA TV", "NBA", "8A3B1F", listOf("nba tv"), listOf("canada")),
        LeagueNetwork("nbatvca", "Basketball", "NBA TV Canada", "NBA", "5A3A8F", listOf("nba tv canada")),
        LeagueNetwork("mlb", "Baseball", "MLB Network", "MLB", "1D6B5A", listOf("mlb network"), listOf("strike zone")),
        LeagueNetwork("strikezone", "Baseball", "MLB Strike Zone", "SZ", "4B5870", listOf("strike zone")),
        LeagueNetwork("nhl", "Hockey", "NHL Network", "NHL", "2F5D8A", listOf("nhl network")),
        LeagueNetwork("golf", "Golf", "Golf Channel", "GC", "2E7D4F", listOf("golf channel")),
        LeagueNetwork("tennis", "Tennis", "Tennis Channel", "TC", "7A8A22", listOf("tennis channel")),
        LeagueNetwork("laliga", "Soccer", "LaLiga TV", "LL", "B5372E", listOf("laliga tv", "la liga tv")),
        LeagueNetwork("ligue1", "Soccer", "Ligue 1+", "L1", "2A3F8F", listOf("ligue 1 plus")),
    )
    private val NOT_THE_CHANNEL = listOf("replay", "replays", "24 7", "classic", "vault", "encore", "highlights")

    /** Lowercase words only: "NBA-TV HD" is "nba tv hd", "Ligue 1+" is "ligue 1 plus". */
    fun norm(s: String) = s.replace("+", " plus ").lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
    private fun hasWord(name: String, words: String) = " $name ".contains(" $words ")

    /** Which of [channels] are each network (by id), by name. */
    fun find(channels: List<LiveTv.Channel>): Map<String, List<LiveTv.Channel>> {
        val out = LinkedHashMap<String, MutableList<LiveTv.Channel>>()
        for (ch in channels) {
            val n = norm(ch.name)
            for (net in all) {
                if (net.words.none { hasWord(n, it) }) continue
                if (net.not.any { hasWord(n, it) } || NOT_THE_CHANNEL.any { hasWord(n, it) }) continue
                out.getOrPut(net.id) { ArrayList() } += ch
            }
        }
        return out
    }

    private fun quality(ch: LiveTv.Channel): Int {
        val n = norm(ch.name)
        return when { hasWord(n, "4k") || hasWord(n, "uhd") -> 4; hasWord(n, "fhd") || hasWord(n, "1080") || hasWord(n, "1080p") -> 3; hasWord(n, "sd") || hasWord(n, "480") || hasWord(n, "576") -> 1; else -> 2 }
    }

    fun picks(): Map<String, String> = Prefs.sportsNetworks.mapNotNull { l -> l.split('\t').takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
    fun pick(id: String, key: String?) { Prefs.sportsNetworks = Prefs.sportsNetworks.filter { !it.startsWith("$id\t") } + (if (key != null) listOf("$id\t$key") else emptyList()) }

    /** Every network as a tile. The channel the viewer picked leads, else the best picture of what was found. */
    fun tiles(found: Map<String, List<LiveTv.Channel>>, byKey: Map<String, LiveTv.Channel>, picks: Map<String, String> = picks()): List<NetworkTile> = all.map { net ->
        val sorted = found[net.id].orEmpty().sortedByDescending { quality(it) }
        val pick = picks[net.id]?.let { byKey[it] }
        val lead = pick ?: sorted.firstOrNull()
        NetworkTile(net, lead, sorted.filter { it.key != lead?.key }, pick != null)
    }
}
