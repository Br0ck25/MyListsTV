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

    // ---- Names: a player, driver, fighter or team followed by name; a game counts when its title or a team name has the word

    fun words(): List<String> = Prefs.sportsWords
    fun isWord(w: String) = words().any { it.equals(w.trim(), true) }
    /** Follows the name, or stops following it. Returns true when it is followed now. */
    fun toggleWord(w: String): Boolean {
        val x = w.trim(); if (x.length < 2) return false
        val on = !isWord(x)
        Prefs.sportsWords = Prefs.sportsWords.filter { !it.equals(x, true) } + (if (on) listOf(x) else emptyList())
        return on
    }
    fun matchesWord(g: SportsGame, w: String) = g.title.contains(w, true) || g.home?.name?.contains(w, true) == true || g.away?.name?.contains(w, true) == true
    fun involvesWord(g: SportsGame) = words().any { matchesWord(g, it) }

    /** Does this game have a team the profile follows? */
    fun involves(g: SportsGame): Boolean = teams().let { t -> t.any { f -> f.league == g.league && (f.id == g.home?.id || f.id == g.away?.id) } }

    /** The league files to look at: the leagues that are on and the leagues of followed teams, at most [SportsData.MAX_LEAGUES] (the football extras and wrestling count too). */
    fun toLoad(): List<String> = scope().take(SportsData.MAX_LEAGUES)

    /**
     * What All events looks at: the leagues of followed teams, the followed leagues, then the usual leagues of the viewer's country, so the page is never
     * empty because little is followed (and unfollowing a league never empties it). Followed things come first, so they load first.
     */
    fun scope(): List<String> = (teams().map { it.league } + leagues() + Prefs.sportsShown + SportsLeagues.defaults(java.util.Locale.getDefault().country).filter { it !in Prefs.sportsHidden }).distinct()

    /** Is the league on All events (the "Choose leagues" ticks and "Showing N leagues" both come from [scope])? */
    fun shows(league: String) = league in scope()

    /**
     * Turns a league on or off for All events. A league of a followed team stays on (returns false: nothing changed). Turning one off also stops following
     * it as a league; turning one on that is not a usual league of the country adds it to the viewer's own list.
     */
    fun setShown(league: String, on: Boolean): Boolean {
        if (!on && teams().any { it.league == league }) return false
        val usual = SportsLeagues.defaults(java.util.Locale.getDefault().country)
        if (on) {
            Prefs.sportsHidden = Prefs.sportsHidden.filter { it != league }
            if (league !in scope()) Prefs.sportsShown = Prefs.sportsShown + league
        } else {
            Prefs.sportsShown = Prefs.sportsShown.filter { it != league }; setOn(league, false)
            if (league in usual && league !in Prefs.sportsHidden) Prefs.sportsHidden = Prefs.sportsHidden + league
        }
        return true
    }

    /** Every game of the leagues in [scope] (All events). */
    fun everything(all: Collection<SportsGame>): List<SportsGame> { val s = scope(); return all.filter { g -> s.any { inLeague(g, it) } } }
    fun any(): Boolean = leagues().isNotEmpty() || teams().isNotEmpty() || words().isNotEmpty()

    /** Games to show for the profile's leagues and teams. */
    fun mine(all: Collection<SportsGame>): List<SportsGame> = all.filter { g -> leagues().any { inLeague(g, it) } || involves(g) || involvesWord(g) }

    /** Is the game in the followed league [key]? Wrestling and boxing are one switch for several feed leagues (WWE, AEW, TNA, boxing). */
    fun inLeague(g: SportsGame, key: String) = g.league == key || (key == SportsLeagues.WRESTLING && g.league.startsWith("w:"))

    // ---- Reminders ("Remind me" on a game that has not started): looked at when the launcher opens, with no service and no new permission

    class Reminder(val gameId: String, val start: Long, val title: String)

    fun reminders(): List<Reminder> = Prefs.sportsRemind.mapNotNull { l -> l.split('\t').takeIf { it.size == 3 }?.let { p -> p[1].toLongOrNull()?.let { Reminder(p[0], it, p[2]) } } }
    /** A reminder is due [Prefs.sportsRemindMin] minutes (30 unless changed) before the start and goes stale 3 hours after it. */
    fun leadMs() = Prefs.sportsRemindMin.coerceIn(1, 180) * 60_000L
    private const val STALE_AFTER_MS = 3 * 3600_000L

    /** The reminders that are due now. Each is taken off the list as it is returned (so it shows once), and ones long past are dropped quietly. */
    fun dueReminders(now: Long = System.currentTimeMillis()): List<Reminder> {
        val all = reminders()
        val lead = leadMs(); val due = all.filter { it.start - now <= lead && now - it.start <= STALE_AFTER_MS }
        val gone = all.filter { it.start - now <= lead }.map { it.gameId }.toSet()
        if (gone.isNotEmpty()) Prefs.sportsRemind = Prefs.sportsRemind.filter { l -> gone.none { l.startsWith("$it\t") } }
        return due
    }

    /** Puts the due reminders in the bell. Called when the launcher opens (no service, no permission). True when any was added. */
    fun fireReminders(now: Long = System.currentTimeMillis()): Boolean {
        val due = dueReminders(now); val fmt = java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault())
        due.forEach { Alerts.add(Alerts.Item("sports:${it.gameId}", it.gameId, "sports", it.title, if (it.start > now) "Starts at ${fmt.format(it.start)}" else "Has started")) }
        return due.isNotEmpty()
    }

    fun hasReminder(gameId: String) = reminders().any { it.gameId == gameId }
    fun toggleReminder(g: SportsGame, title: String): Boolean {
        val on = !hasReminder(g.id)
        Prefs.sportsRemind = Prefs.sportsRemind.filter { !it.startsWith(g.id + "\t") } + (if (on) listOf("${g.id}\t${g.start}\t$title") else emptyList())
        try { tv.myliststv.launcher.services.SportsReminderNotifier.arm(tv.myliststv.launcher.App.instance) } catch (_: Exception) { }   // a phone: the alarm for the notification
        return on
    }
}
