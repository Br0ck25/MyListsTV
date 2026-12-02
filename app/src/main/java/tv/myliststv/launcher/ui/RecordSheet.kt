package tv.myliststv.launcher.ui

import android.app.Activity
import tv.myliststv.launcher.data.*
import tv.myliststv.launcher.services.RecService
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * "Record" for a Live TV show or a Sports game: the channel (for a game, the ones that are showing it), how many minutes to start before and to keep going after
 * (shows start late and run over, games go to overtime), where to save it (this device, a USB drive or a network share) and, when the guide has no end time,
 * how long. The panel stays open while a choice is changed. The recording starts by itself at its time, even with the app closed.
 */
object RecordSheet {
    private val PRE = listOf(0, 1, 2, 5, 10, 15)
    private val POST = listOf(0, 5, 10, 15, 30, 60)
    private val LENGTHS = listOf(30, 60, 90, 120, 150, 180, 210, 240, 300, 360)

    private fun clock(ms: Long): String = SimpleDateFormat("EEE h:mm a", Locale.getDefault()).format(ms)
    private fun label(min: Int) = if (min % 60 == 0) "${min / 60} h" else if (min > 60) "${min / 60} h ${min % 60} min" else "$min min"
    private fun next(list: List<Int>, v: Int) = list[(list.indexOf(v).let { if (it < 0) 0 else it } + 1) % list.size]

    /** A show in the guide, or "now" for a channel with no guide: [prog] null records from now for a length the viewer sets. */
    fun channel(act: Activity, ch: LiveTv.Channel, prog: LiveTv.Programme?) {
        val now = System.currentTimeMillis()
        val p = prog?.takeIf { it.stop > now }
        show(act, listOf(ch), p?.title ?: ch.name, p?.start ?: now, p?.stop ?: 0L, Recs.preMin, Recs.postMin, p?.desc?.takeIf { it.isNotBlank() })
    }

    /** A game: the channels that show it (best first) are offered, and it records from a few minutes before the start for the sport's usual length. */
    fun game(act: Activity, g: SportsGame) {
        val now = System.currentTimeMillis()
        if (g.state == GameState.FINAL) { Pop.toast(act, "This game is over"); return }
        if (!LiveTv.configured) { Pop.toast(act, "Add a playlist in Live TV settings to record games", true); return }
        val go = {
            val matches = SportsWatch.find(g, LiveTv.channels, { LiveTv.programmes(it) }, SportsWatch.picksFor(g), now)
            if (matches.isEmpty()) Pop.toast(act, "None of your channels is showing this game", true)
            else {
                val len = usualMinutes(g)
                show(act, matches.map { it.channel }, SportsGameSheet.titleOf(g), g.start, 0L, maxOf(Recs.sportsPreMin, Recs.preMin), maxOf(Recs.sportsPostMin, Recs.postMin), g.leagueName, lengthChoice = len)
            }
        }
        if (LiveTv.channels.isEmpty()) LiveTv.load(act, false, {}) { _, _ -> Http.post { go() } } else go()
    }

    /** About how long the game runs, by sport, so the recording does not stop before the end. */
    fun usualMinutes(g: SportsGame): Int = when (SportsLeagues.sportOf(g.league).lowercase(Locale.ROOT)) {
        "soccer" -> 120; "american football" -> 240; "basketball", "hockey" -> 180; "baseball" -> 210; else -> 180
    }

    private fun show(act: Activity, channels: List<LiveTv.Channel>, title: String, startMs: Long, stopMs: Long, pre0: Int, post0: Int, note: String?, lengthChoice: Int = 0) {
        var pre = pre0; var post = post0; var pick = 0
        var length = if (lengthChoice > 0) lengthChoice else if (stopMs > 0) 0 else 60
        var target = Recs.recTarget
        val now = System.currentTimeMillis()
        val s = Sheet(act, "Record", title)
        fun times(): Pair<Long, Long> {
            val progStop = if (length > 0) startMs + length * 60_000L else stopMs
            return maxOf(startMs - pre * 60_000L, now) to progStop + post * 60_000L
        }
        fun fill() {
            val at = s.focusIndex(); s.clear()
            val (from, to) = times()
            s.text((if (from <= now + 5_000L) "Starts right away" else "Starts " + clock(from)) + "  ·  ends " + clock(to))
            if (channels.size > 1) { s.label("CHANNEL"); channels.forEachIndexed { i, c -> s.card(c.name, c.group.ifEmpty { null }, selected = i == pick) { pick = i; fill() } } }
            else s.card("Channel", channels[0].name) { }
            if (length > 0 || stopMs == 0L) s.card("Length", "How long to record", label(length.coerceAtLeast(30))) { length = next(LENGTHS, length.coerceAtLeast(30)); fill() }
            s.card("Start early", "Before it begins", if (pre == 0) "On time" else "$pre min") { pre = next(PRE, pre); fill() }
            s.card("End late", "After it should end", if (post == 0) "On time" else "$post min") { post = next(POST, post); fill() }
            val places = RecStorage.choices(act)
            val here = places.firstOrNull { it.id == target } ?: places.first()
            s.card("Save to", null, here.label + (if (here.free > 0) " · " + VideoFiles.sizeText(here.free) + " free" else "")) { target = places[(places.indexOf(here) + 1) % places.size].id; Recs.recTarget = target; fill() }
            s.card("Record", "Saved in Downloads", highlighted = true) { s.dismiss(); save(act, channels[pick], title, startMs, if (length > 0) startMs + length * 60_000L else stopMs, from, to, target, note) }
            s.focusAt(at)
        }
        fill(); s.show(); s.focusAt(0)
    }

    private fun save(act: Activity, ch: LiveTv.Channel, title: String, progStart: Long, progStop: Long, from: Long, to: Long, target: String, note: String?) {
        val r = Rec(Recs.newId("r"), "rec", title, ch.name, ch.logo, source = ch.url, userAgent = ch.userAgent, target = RecStorage.resolve(act, target).id,
            startMs = from, stopMs = to, progStartMs = progStart, progStopMs = progStop, state = Rec.SCHEDULED)
        RecService.schedule(act, r)
        Pop.toast(act, if (from <= System.currentTimeMillis() + 5_000L) "Recording " + title else "Scheduled: " + title + " at " + clock(from), true)
    }
}
