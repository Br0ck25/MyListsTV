package tv.myliststv.launcher.data

/**
 * Score Delay: a stream runs behind the live feed, so a goal could show in the app before it happens on the screen. Every change to a game (score, clock, period,
 * "Final") is kept with the time it arrived, and the app shows the version from [delayMs] ago. Everything else about the game (channels, times) is always the newest.
 */
object SportsDelay {
    /** Choices in Sports settings, in seconds. */
    val CHOICES = listOf(0, 15, 30, 60, 120, 180, 300)
    fun label(seconds: Int): String = when { seconds <= 0 -> "Off"; seconds < 60 -> "$seconds seconds"; seconds == 60 -> "1 minute"; else -> "${seconds / 60} minutes" }

    private class Snap(val at: Long, val g: SportsGame)
    private val history = HashMap<String, ArrayDeque<Snap>>()

    private fun same(a: SportsGame, b: SportsGame) = a.state == b.state && a.status == b.status && a.home?.score == b.home?.score && a.away?.score == b.away?.score

    /** Games live now, about to start, or finished in the last few hours; the others never change, so nothing is held back. */
    private fun tracked(g: SportsGame, now: Long) = when (g.state) {
        GameState.LIVE -> true
        GameState.UPCOMING -> g.start <= now + 30 * 60_000L
        GameState.FINAL -> g.start >= now - 12 * 3600_000L
        GameState.OTHER -> false
    }

    /** Records [raw] (the newest data) and returns what to show [delayMs] later. Off (0): [raw] as it is and the history is dropped. */
    @Synchronized fun apply(raw: List<SportsGame>, delayMs: Long, now: Long = System.currentTimeMillis()): List<SportsGame> {
        if (delayMs <= 0) { history.clear(); return raw }
        val seen = HashSet<String>()
        val out = ArrayList<SportsGame>(raw.size)
        for (g in raw) {
            if (!tracked(g, now)) { out += g; continue }
            seen += g.id
            val list = history.getOrPut(g.id) { ArrayDeque() }
            val last = list.lastOrNull()
            if (last == null || !same(last.g, g)) list.addLast(Snap(now, g))
            val cutoff = now - delayMs
            while (list.size > 1 && list[1].at <= cutoff) list.removeFirst()
            val pick = list.first().g
            out += if (same(pick, g)) g else g.copy(state = pick.state, status = pick.status, home = pick.home, away = pick.away)
        }
        history.keys.retainAll(seen)
        return out
    }

    fun delayMs() = Prefs.sportsDelay.coerceAtLeast(0) * 1000L
}
