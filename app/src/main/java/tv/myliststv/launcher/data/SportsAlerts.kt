package tv.myliststv.launcher.data

/**
 * What the Sports page tells the viewer wherever they are in the app: a card when a team they follow scores or its game ends, and a notice shortly before a game starts
 * (one they asked to be reminded of, or one of a followed team when that is on). [check] compares the games ESPN has now with the last look; the first look of a game
 * only remembers it, so nothing is announced for a score that was already there.
 */
object SportsAlerts {
    /** A score card: [team] scored (null for a finished game), under [headline]. */
    class Alert(val game: SportsGame, val team: SportsTeam?, val headline: String)
    /** A game about to start: [game] is null when the reminder's game is no longer in a feed (the title is all that is left). */
    class Due(val gameId: String, val game: SportsGame?, val title: String, val start: Long)
    class Result(val alerts: List<Alert>, val due: List<Due>)

    private val seen = HashMap<String, SportsGame>()
    private val announced = HashSet<String>()
    fun reset() { seen.clear(); announced.clear() }

    fun mine(g: SportsGame) = SportsFollow.involves(g) || SportsFollow.involvesWord(g) || SportsFollow.leagues().any { SportsFollow.inLeague(g, it) }

    /** The leagues to look at: where teams and leagues are followed (at most 12). */
    fun leagues(): List<String> = (SportsFollow.teams().map { it.league } + SportsFollow.leagues()).distinct().filter { SportsLeagues.isEspn(it) }.take(12)

    /** Scores that went up and games that ended since [seen], for the games [mine]. */
    fun diff(seen: Map<String, SportsGame>, fresh: List<SportsGame>, mine: (SportsGame) -> Boolean): List<Alert> {
        val out = ArrayList<Alert>()
        for (g in fresh) {
            val old = seen[g.id] ?: continue
            if (!mine(g)) continue
            if (g.state == GameState.FINAL && old.state == GameState.LIVE) { out += Alert(g, null, "FINAL"); continue }
            if (g.state != GameState.LIVE) continue
            for ((o, n) in listOf(old.home to g.home, old.away to g.away)) {
                val a = o?.score?.toIntOrNull(); val b = n?.score?.toIntOrNull()
                if (a != null && b != null && b > a && n != null) out += Alert(g, n, n.name.uppercase() + " SCORES")
            }
        }
        return out
    }

    /** One look: [fetch] gives a league's games (null when it cannot be read). Blocks (the network), so call it off the main thread. */
    @Synchronized fun check(now: Long, fetch: (String) -> List<SportsGame>?): Result {
        val all = ArrayList<SportsGame>()
        if (Prefs.sportsAlerts || Prefs.sportsRemindTeams) leagues().forEach { l -> fetch(l)?.let { all += it } }
        val shown = SportsDelay.apply(all, SportsDelay.delayMs(), now)   // with Score Delay on, a card waits for the stream too
        val alerts = if (Prefs.sportsAlerts && !Prefs.hideScores) diff(seen, shown, ::mine) else emptyList()
        shown.forEach { seen[it.id] = it }
        val lead = SportsFollow.leadMs()
        val due = ArrayList<Due>()
        SportsFollow.dueReminders(now).forEach { r -> if (announced.add(r.gameId)) due += Due(r.gameId, all.firstOrNull { it.id == r.gameId }, r.title, r.start) }
        if (Prefs.sportsRemindTeams) all.filter { it.state == GameState.UPCOMING && it.hasTime && mine(it) && it.id !in announced && now >= it.start - lead && now < it.start + 10 * 60_000L }
            .forEach { g -> announced += g.id; due += Due(g.id, g, title(g), g.start) }
        return Result(alerts, due)
    }

    /** A game's name the way the pop-up and the page call it. */
    fun title(g: SportsGame): String = if (g.home != null && g.away != null) (if (g.league.startsWith(SportsLeagues.DB)) "${g.home.name} v ${g.away.name}" else "${g.away.name} at ${g.home.name}") else g.title
}
