package tv.myliststv.launcher.data

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * The words on a game card: when it starts (in the viewer's time zone), where it is, and a score only when scores are not hidden. Pure functions, so the
 * rules (a spoiler-free card has no score anywhere) can be tested. [time] writes a clock time the way the box is set to (12 or 24 hour).
 */
object SportsFormat {
    /** Days from [now]'s day to [ms]'s day in [tz]: 0 today, 1 tomorrow, -1 yesterday. */
    fun dayOffset(ms: Long, now: Long, tz: TimeZone): Int {
        fun day(t: Long) = Math.floorDiv(t + tz.getOffset(t), 86_400_000L)
        return (day(ms) - day(now)).toInt()
    }

    /** "Today", "Tomorrow", "Yesterday", a weekday within a week ("Tue"), or a date ("Dec 12"). */
    fun dayName(ms: Long, now: Long, tz: TimeZone, locale: Locale = Locale.getDefault()): String = when (val d = dayOffset(ms, now, tz)) {
        0 -> "Today"; 1 -> "Tomorrow"; -1 -> "Yesterday"
        else -> SimpleDateFormat(if (d in -6..6) "EEE" else "MMM d", locale).also { it.timeZone = tz }.format(ms)
    }

    /** When a game starts: "Today 7:00 PM", or just the day ("Tue, Dec 8") when the feed has no time of day. */
    fun whenText(g: SportsGame, now: Long, tz: TimeZone, time: (Long) -> String, locale: Locale = Locale.getDefault()): String {
        val day = dayName(g.start, now, tz, locale)
        return if (g.hasTime) "$day ${time(g.start)}" else SimpleDateFormat("EEE, MMM d", locale).also { it.timeZone = tz }.format(g.start)
    }

    /** The state line of a card: the start time before it, the clock or period during it, "Final" after it. No score is ever in it. */
    fun stateText(g: SportsGame, now: Long, tz: TimeZone, time: (Long) -> String): String = when (g.state) {
        GameState.UPCOMING -> whenText(g, now, tz, time)
        GameState.LIVE -> if (g.status.isBlank() || g.status.equals("live", true)) "LIVE" else "LIVE · ${g.status}"
        GameState.FINAL -> g.status.ifBlank { "Final" }
        GameState.OTHER -> g.status.ifBlank { "Not played" }
    }

    /**
     * The feed's copy can be old (a game it still calls live or not started hours after it began). A game "live" for over 8 hours is over, and one
     * "not started" over 4 hours after its start is over (the page asks ESPN for the truth on games that could be live, see SportsScreen).
     * Games with only a date (wrestling, boxing) are left as they are.
     */
    fun fresh(g: SportsGame, now: Long): SportsGame {
        if (!g.hasTime) return g
        val age = now - g.start
        return when {
            g.state == GameState.LIVE && age > LIVE_MAX_MS -> g.copy(state = GameState.FINAL, status = "Final")
            g.state == GameState.UPCOMING && age > 4 * 3600_000L -> g.copy(state = GameState.FINAL, status = "Final")
            else -> g
        }
    }
    const val LIVE_MAX_MS = 8 * 3600_000L
    const val STARTED_GRACE_MS = 20 * 60_000L

    /** Is the game worth a place in "On now and next": live now, or starting within 8 days (never one that began hours ago)? */
    fun onNowOrNext(g: SportsGame, now: Long): Boolean = when (g.state) {
        GameState.LIVE -> !g.hasTime || now - g.start <= LIVE_MAX_MS
        GameState.UPCOMING -> g.start <= now + 8 * 86_400_000L && (!g.hasTime || g.start >= now - STARTED_GRACE_MS) && (g.hasTime || dayOffset(g.start, now, java.util.TimeZone.getDefault()) >= 0)
        else -> false
    }

    /**
     * How far through a live game is (0 to 1), from the clock text the feed gives ("4th 3:42", "1st Half 17:06", "Top 5th", "67'", "Halftime") and what the
     * league's game is made of. Null when it cannot be told.
     */
    fun progress(g: SportsGame): Float? {
        if (g.state != GameState.LIVE) return null
        val t = g.status.lowercase()
        if (t.contains("halftime") || t == "half") return 0.5f
        if (Regex("""\bot\b|overtime|shootout""").containsMatchIn(t)) return 1f
        val sport = SportsLeagues.sportOf(g.league)
        val clock = Regex("""(\d{1,2}):(\d{2})""").find(t)?.let { it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }
        val period = Regex("""(\d)(?:st|nd|rd|th)""").find(t)?.groupValues?.get(1)?.toInt()
        fun by(periods: Int, minutes: Int): Float? {
            if (period == null) return null
            val whole = periods * minutes * 60f; val len = minutes * 60
            return (((period - 1) * len + (len - (clock ?: len))) / whole).coerceIn(0f, 1f)
        }
        return when (sport) {
            "American Football" -> by(4, 15)
            "Hockey" -> by(3, 20)
            "Basketball" -> when (g.league) {
                "basketball/nba" -> by(4, 12); "basketball/wnba", "basketball/nbl", "basketball/womens-college-basketball" -> by(4, 10)
                else -> if (t.contains("half")) by(2, 20) else by(4, 10)
            }
            "Baseball" -> period?.let { ((it - 1) + (if (t.contains("bot") || t.contains("end")) 0.5f else 0f)) / 9f }?.coerceIn(0f, 1f)
            "Football" -> Regex("""(\d{1,3})(?:\+\d+)?'""").find(t)?.groupValues?.get(1)?.toInt()?.let { (it / 90f).coerceIn(0f, 1f) }
            else -> null
        }
    }

    /** A team's score for display: nothing before the game, or when scores are hidden. */
    fun score(t: SportsTeam?, g: SportsGame, hide: Boolean): String = if (hide || g.state == GameState.UPCOMING) "" else t?.score.orEmpty()

    /** "ESPN, ABC" or empty. */
    fun networks(g: SportsGame) = g.networks.take(3).joinToString(", ")

    /** The line under the teams: the day a finished game was played (when not today) and where it is shown, else where it is played. */
    fun footer(g: SportsGame, now: Long, tz: TimeZone): String {
        val parts = ArrayList<String>()
        if ((g.state == GameState.FINAL || g.state == GameState.OTHER) && dayOffset(g.start, now, tz) != 0) parts += dayName(g.start, now, tz)
        networks(g).takeIf { it.isNotEmpty() }?.let { parts += it }
        return parts.joinToString(" · ").ifEmpty { g.venue.orEmpty() }
    }

    private fun lum(c: Int): Double {
        fun ch(v: Int) = (v / 255.0).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
        return 0.2126 * ch(c shr 16 and 0xFF) + 0.7152 * ch(c shr 8 and 0xFF) + 0.0722 * ch(c and 0xFF)
    }

    /** A team's feed colour to tint a card edge with, or 0 (use the theme's colour) when it is missing or too dark to show against [bg]. */
    fun tint(color: Int, bg: Int): Int {
        if (color == 0) return 0
        val a = lum(color) + 0.05; val b = lum(bg) + 0.05
        return if (maxOf(a, b) / minOf(a, b) >= 3.0) color else 0
    }

    /** "Updated 3 min ago" for the page's status line. */
    fun updated(at: Long, now: Long): String {
        if (at <= 0) return ""
        val min = ((now - at) / 60_000L).coerceAtLeast(0)
        return when { min < 1 -> "Updated just now"; min < 60 -> "Updated $min min ago"; min < 1440 -> "Updated ${min / 60} h ago"; else -> "Updated ${min / 1440} days ago" }
    }
}
