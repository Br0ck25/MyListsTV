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

    private fun active(r: Rec) = r.isRec && (r.state == Rec.RECORDING || r.state == Rec.SCHEDULED)

    /** The recording running or scheduled for this game (by its title and start), or null. */
    fun activeFor(g: SportsGame): Rec? = Recs.all().firstOrNull { active(it) && it.title == SportsGameSheet.titleOf(g) && Math.abs(it.progStartMs - g.start) <= 120_000L }

    /** A recording running (first) or scheduled on this channel, or null. */
    fun activeOn(ch: LiveTv.Channel): Rec? = Recs.all().filter { active(it) && it.source == ch.url }.let { l -> l.firstOrNull { it.state == Rec.RECORDING } ?: l.firstOrNull() }

    /** The recording of this show on this channel, or null. */
    fun activeAt(ch: LiveTv.Channel, p: LiveTv.Programme): Rec? = Recs.all().firstOrNull { active(it) && it.source == ch.url && Math.abs(it.progStartMs - p.start) <= 60_000L }

    /** Stops a recording that is running (what is saved is kept) or takes a scheduled one off the list. */
    fun cancel(act: Activity, r: Rec) {
        if (r.state == Rec.RECORDING) RecService.stop(act, r) else RecService.delete(act, r)
        Pop.toast(act, if (r.state == Rec.RECORDING) "Recording stopped" else "Recording cancelled")
    }

    /** [text] with a red dot before it. */
    fun dotted(text: CharSequence): CharSequence = android.text.SpannableString("\u25CF  $text").also { it.setSpan(android.text.style.ForegroundColorSpan(Ui.BAD), 0, 1, 0) }

    /** A show in the guide, or "now" for a channel with no guide: [prog] null records from now for a length the viewer sets. */
    fun channel(act: Activity, ch: LiveTv.Channel, prog: LiveTv.Programme?) {
        val now = System.currentTimeMillis()
        val p = prog?.takeIf { it.stop > now }
        show(act, listOf(ch), p?.title ?: ch.name, p?.start ?: now, p?.stop ?: 0L, Recs.preMin, Recs.postMin, p?.desc?.takeIf { it.isNotBlank() }, repeatOk = p != null)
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

    private val KEEP = listOf(0, 3, 5, 10)

    /** Where a recording goes: the whole path on a share (its address, folder and the folder for recordings), so the viewer sees the folder, not just the share's name. */
    internal fun whereText(p: RecStorage.Choice): String {
        val s = p.share ?: return p.label
        return listOf(s.host, s.share, s.startPath.trim('/', '\\'), Recs.recFolder(p.id)).filter { it.isNotEmpty() }.joinToString("/")
    }

    private fun show(act: Activity, channels: List<LiveTv.Channel>, title: String, startMs: Long, stopMs: Long, pre0: Int, post0: Int, note: String?, lengthChoice: Int = 0, repeatOk: Boolean = false) {
        var pre = pre0; var post = post0; var pick = 0
        val chans = ArrayList(channels)
        var length = if (lengthChoice > 0) lengthChoice else if (stopMs > 0) 0 else 60
        var target = Recs.recTarget
        var repeat = false; var keep = 0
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
            s.label("CHANNEL")
            chans.forEachIndexed { i, c -> s.card(c.name, c.group.ifEmpty { null }, selected = i == pick) { pick = i; fill() } }
            s.card("Another channel…", "Search all your channels") { anotherChannel(act) { c -> val i = chans.indexOfFirst { it.key == c.key }; if (i >= 0) pick = i else { chans += c; pick = chans.size - 1 }; fill() } }
            if (length > 0 || stopMs == 0L) s.card("Length", "How long to record", label(length.coerceAtLeast(30))) { length = next(LENGTHS, length.coerceAtLeast(30)); fill() }
            s.card("Start early", "Before it begins", if (pre == 0) "On time" else "$pre min") { pre = next(PRE, pre); fill() }
            s.card("End late", "After it should end", if (post == 0) "On time" else "$post min") { post = next(POST, post); fill() }
            if (repeatOk) {
                s.card("Repeat", "Every time this show is in the guide on this channel", if (repeat) "Every episode" else "Just this one", selected = repeat) { repeat = !repeat; fill() }
                if (repeat) s.card("Keep", "Older recordings are deleted", if (keep == 0) "Everything" else "The last $keep") { keep = next(KEEP, keep); fill() }
            }
            val places = RecStorage.choices(act)
            val here = places.firstOrNull { it.id == target } ?: places.first()
            s.card("Save to", null, (if (here.share != null) "Share · " + whereText(here) else here.label) + (if (here.free > 0) " · " + VideoFiles.sizeText(here.free) + " free" else "")) { target = places[(places.indexOf(here) + 1) % places.size].id; Recs.recTarget = target; fill() }
            s.card(if (repeat) "Record every episode" else "Record", "Saved to " + whereText(here), highlighted = true) {
                s.dismiss(); save(act, chans[pick], title, startMs, if (length > 0) startMs + length * 60_000L else stopMs, from, to, target, if (repeat) RecRule(Recs.newId("x"), title, chans[pick].key, chans[pick].name, RecStorage.resolve(act, target).id, pre, post, keep, chans[pick].logo) else null, game = note != null)
            }
            s.focusAt(at)
        }
        fill(); s.show(); s.focusAt(0)
    }

    /** Any of the viewer's channels, found by typing part of its name. */
    private fun anotherChannel(act: Activity, chosen: (LiveTv.Channel) -> Unit) {
        val p = Sheet(act, "Choose a channel", "Type part of its name")
        val all = LiveTv.channels
        val field = p.field("Search channels") { }
        fun results(q: String) {
            p.clearFrom(1)
            val words = q.lowercase().split(' ').filter { it.isNotBlank() }
            val hits = all.filter { c -> words.all { w -> c.name.lowercase().contains(w) || c.group.lowercase().contains(w) } }.take(40)
            if (hits.isEmpty()) p.text("No channel with that name") else hits.forEach { c -> p.card(c.number.toString() + "  " + c.name, c.group.ifEmpty { null }) { p.dismiss(); chosen(c) } }
        }
        field.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { results(s?.toString().orEmpty()) }
        })
        results(""); p.show()
    }

    /** [game]: a sports event. The channel's logo is no poster for it (often a see-through picture that shows as black), so its card is the plain tile with the teams and the channel. */
    private fun save(act: Activity, ch: LiveTv.Channel, title: String, progStart: Long, progStop: Long, from: Long, to: Long, target: String, rule: RecRule?, headers: Map<String, String> = emptyMap(), game: Boolean = false) {
        if (AddonChannels.isAddress(ch.url)) {   // a channel from an addon has its real link only once asked for
            Pop.toast(act, "Finding a stream…")
            AddonChannels.resolve(ch.url) { s -> if (s == null) Pop.toast(act, "This channel has no stream to record right now", true) else save(act, ch.copy(url = s.url), title, progStart, progStop, from, to, target, rule, s.headers, game) }
            return
        }
        val r = Rec(Recs.newId("r"), "rec", title, ch.name, if (game) null else ch.logo, source = ch.url, userAgent = ch.userAgent, headers = headers, target = RecStorage.resolve(act, target).id, seriesId = rule?.id ?: "",
            startMs = from, stopMs = to, progStartMs = progStart, progStopMs = progStop, state = Rec.SCHEDULED)
        val share = RecStorage.resolve(act, target).share
        if (rule == null && share != null && RecJobs.canSend()) { toShare(act, r, share, title, from); return }
        if (rule != null) { RecRules.add(rule); RecService.armRules(act) }
        RecService.schedule(act, r)
        if (rule != null) Http.background { RecRules.scan(act) }   // the other airings in the guide
        Pop.toast(act, (if (rule != null) "Recording every episode of " + title + ". " else "") + scheduledText(title, from), true)
    }

    private fun scheduledText(title: String, from: Long) = if (from <= System.currentTimeMillis() + 5_000L) "Recording " + title else "Scheduled: " + title + " at " + clock(from)

    /**
     * A recording onto a network share. A box that can reach the share (the TV, a phone at home) records it itself. One that cannot (a phone away from home)
     * leaves it on the viewer's account for the TV that can; if that does not work it is scheduled here, as it always was.
     */
    private fun toShare(act: Activity, r: Rec, share: SmbShare, title: String, from: Long) = Http.background {
        val here = ShareSync.reachable(share)
        Http.post {
            if (here) { RecService.schedule(act, r); Pop.toast(act, scheduledText(title, from), true) }
            else {
                fun go(tv: RecJobs.Tv?) = RecJobs.send(act, r, share, tv?.id.orEmpty()) { err ->
                    if (err == null) Pop.toast(act, "Cannot reach " + share.label + " from here, so " + title + " was sent to " + (tv?.name ?: "your TV") + " to record" + (if (from < System.currentTimeMillis() + 15 * 60_000L) ". It checks every few minutes, so it may start late" else ""), true)
                    else { RecService.schedule(act, r); Pop.toast(act, "Cannot reach " + share.label + " or your account ($err). Scheduled here instead", true) }
                }
                // More than one TV can record onto this share: the viewer says which. One (or none known) needs no question.
                RecJobs.tvsFor(share) { tvs ->
                    if (tvs.size < 2) go(null)
                    else Sheet.menu(act, "Which TV should record it?", "More than one of your TVs can reach " + share.label + ".", tvs.map { tv -> tv.name to { go(tv) } } + ("Any of them" to { go(null) }))
                }
            }
        }
    }
}
