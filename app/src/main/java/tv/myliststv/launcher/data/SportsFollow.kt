package tv.myliststv.launcher.data

/**
 * What a profile follows on the Sports page: the leagues that are on, and teams (a team is followed inside one league). Kept per profile in
 * [Prefs], so it goes with the backup. Nothing here is secret.
 */
object SportsFollow {
    class Team(val league: String, val id: String, val name: String)

    fun leagues(): List<String> = Prefs.sportsLeagues
    fun isOn(league: String) = league in Prefs.sportsLeagues
    fun setOn(league: String, on: Boolean) { Prefs.sportsLeagues = Prefs.sportsLeagues.filter { it != league } + (if (on) listOf(league) else emptyList()) }

    fun teams(): List<Team> = Prefs.sportsTeams.mapNotNull { l -> l.split('\t').takeIf { it.size == 3 }?.let { Team(it[0], it[1], it[2]) } }
    fun isTeam(league: String, id: String) = id.isNotEmpty() && teams().any { it.league == league && it.id == id }

    /** Follows the team, or stops following it. Returns true when it is followed now. */
    fun toggleTeam(league: String, id: String, name: String): Boolean {
        if (id.isEmpty()) return false
        val on = !isTeam(league, id)
        Prefs.sportsTeams = Prefs.sportsTeams.filter { !it.startsWith("$league\t$id\t") } + (if (on) listOf("$league\t$id\t$name") else emptyList())
        return on
    }

    /** Does this game have a team the profile follows? */
    fun involves(g: SportsGame): Boolean = teams().let { t -> t.any { f -> f.league == g.league && (f.id == g.home?.id || f.id == g.away?.id) } }

    /** The league files to look at: the leagues that are on and the leagues of followed teams, at most [SportsData.MAX_LEAGUES] (the football extras and wrestling count too). */
    fun toLoad(): List<String> = (leagues() + teams().map { it.league }).distinct().take(SportsData.MAX_LEAGUES)

    /** Games to show for the profile's leagues and teams. */
    fun mine(all: Collection<SportsGame>): List<SportsGame> = all.filter { it.league in leagues() || involves(it) }

    // ---- Reminders ("Remind me" on a game that has not started): looked at when the launcher opens, with no service and no new permission

    class Reminder(val gameId: String, val start: Long, val title: String)

    fun reminders(): List<Reminder> = Prefs.sportsRemind.mapNotNull { l -> l.split('\t').takeIf { it.size == 3 }?.let { p -> p[1].toLongOrNull()?.let { Reminder(p[0], it, p[2]) } } }
    fun hasReminder(gameId: String) = reminders().any { it.gameId == gameId }
    fun toggleReminder(g: SportsGame, title: String): Boolean {
        val on = !hasReminder(g.id)
        Prefs.sportsRemind = Prefs.sportsRemind.filter { !it.startsWith(g.id + "\t") } + (if (on) listOf("${g.id}\t${g.start}\t$title") else emptyList())
        return on
    }
}
