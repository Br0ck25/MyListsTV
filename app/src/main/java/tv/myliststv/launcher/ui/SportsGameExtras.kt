package tv.myliststv.launcher.ui

import android.app.Activity
import android.content.Intent
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import tv.myliststv.launcher.data.*
import tv.myliststv.launcher.screens.ClipActivity
import tv.myliststv.launcher.screens.LivePlayerActivity

/**
 * What is added under a game's details once they are open: where to watch it on the viewer's own channels (and a way to pick the right channel),
 * and, for the leagues ESPN covers, the score by period, the scoring plays, the highlight clips and where the two teams stand. The channels come first
 * and cost nothing; the rest is read from ESPN when the sheet is open ([SportsEspn]) and never when scores are hidden (they would show the score).
 */
object SportsGameExtras {
    /** The game as an installed addon lists it: a card for each, and OK finds its streams and plays the first. Silent when no addon has the game. */
    fun addons(act: Activity, s: Out, g: SportsGame) {
        if (Catalogs.enabled().isEmpty()) return
        SportsAddonSource.find(g) { found ->
            if (act.isFinishing || found.isEmpty()) return@find
            s.label("FROM YOUR ADDONS")
            found.forEach { f ->
                s.card(f.meta.name, "From ${f.addon.name}", null, false) { playAddon(act, f) }
                if (g.state == GameState.LIVE) s.card("Record this", "From ${f.addon.name}, starts now and is saved in Media", null, false) { recordAddon(act, f, g) }
                else if (g.state == GameState.UPCOMING) s.card("Record this", "From ${f.addon.name}, finds the stream when the game starts", null, false) { scheduleAddon(act, f, g) }
            }
        }
    }

    /** Records the addon's stream of a game that is on now, the way a channel is recorded: for the sport's usual length, saved with the other recordings. */
    private fun recordAddon(act: Activity, f: SportsAddonSource.Found, g: SportsGame) {
        Pop.toast(act, "Looking for a stream to record…")
        StreamResolver.resolve(f.meta.type, f.meta.id, StreamResolver.DEFAULT_TIMEOUT_MS, StreamResolver.Session({ _, _ -> }, { items, _ ->
            if (act.isFinishing) return@Session
            val pick = items.firstOrNull { Downloads.saveable(it) }
            if (pick == null) { Pop.toast(act, "${f.addon.name} has no stream that can be recorded yet", true); return@Session }
            val now = System.currentTimeMillis(); val len = RecordSheet.usualMinutes(g)
            val r = Rec(Recs.newId("r"), "rec", SportsGameSheet.titleOf(g), f.addon.name, null, source = pick.url, headers = pick.headers, target = RecStorage.resolve(act, Recs.recTarget).id,
                startMs = now, stopMs = now + (len + maxOf(Recs.sportsPostMin, Recs.postMin)) * 60_000L, progStartMs = g.start, progStopMs = g.start + len * 60_000L, state = Rec.SCHEDULED)
            tv.myliststv.launcher.services.RecService.schedule(act, r)
            Pop.toast(act, "Recording " + SportsGameSheet.titleOf(g), true)
        }))
    }

    /** A game that has not started: the stream may not exist yet, so the recording keeps the addon's address and looks for the stream when it starts. */
    private fun scheduleAddon(act: Activity, f: SportsAddonSource.Found, g: SportsGame) {
        val now = System.currentTimeMillis(); val len = RecordSheet.usualMinutes(g)
        val from = maxOf(g.start - maxOf(Recs.sportsPreMin, Recs.preMin) * 60_000L, now)
        val r = Rec(Recs.newId("r"), "rec", SportsGameSheet.titleOf(g), f.addon.name, null, source = AddonChannels.addressOf(f.meta.type, f.meta.id), target = RecStorage.resolve(act, Recs.recTarget).id,
            startMs = from, stopMs = g.start + (len + maxOf(Recs.sportsPostMin, Recs.postMin)) * 60_000L, progStartMs = g.start, progStopMs = g.start + len * 60_000L, state = Rec.SCHEDULED)
        tv.myliststv.launcher.services.RecService.schedule(act, r)
        Pop.toast(act, "Scheduled " + SportsGameSheet.titleOf(g), true)
    }

    private fun playAddon(act: Activity, f: SportsAddonSource.Found) {
        Pop.toast(act, "Looking for streams…")
        StreamResolver.resolve(f.meta.type, f.meta.id, StreamResolver.DEFAULT_TIMEOUT_MS, StreamResolver.Session({ _, _ -> }, { items, _ ->
            if (act.isFinishing) return@Session
            if (items.isEmpty()) { Pop.toast(act, "${f.addon.name} has no stream for this yet"); return@Session }
            PlaySession.apply {
                meta = f.meta; videoId = f.meta.id; season = -1; episode = -1; episodeTitle = null
                ranked = items; current = items.first(); autoSelected = false; resolving = false; resumeMs = 0L; noStreams = null
            }
            act.startActivity(Intent(act, tv.myliststv.launcher.screens.PlayerActivity::class.java))
        }))
    }

    /** Where the extras are written: a [Sheet] (the pop-up) or the game page. */
    interface Out {
        fun label(t: String)
        fun text(msg: CharSequence)
        fun card(title: String, sub: String?, trailing: String?, highlighted: Boolean = false, onClick: () -> Unit)
        fun box(v: View)
        /** Clears what the channels drew, before they are drawn again. */
        fun reset() {}
        /** Whether [reset] can clear just the channels (the page can; the pop-up cannot). */
        val canReset: Boolean get() = false
        /** Closes the pop-up; on the page the channels are drawn again. */
        fun dismiss()
    }

    private class OnSheet(val s: Sheet) : Out {
        override fun label(t: String) = s.label(t)
        override fun text(msg: CharSequence) { s.text(msg) }
        override fun card(title: String, sub: String?, trailing: String?, highlighted: Boolean, onClick: () -> Unit) { s.card(title, sub, trailing, highlighted = highlighted, onClick = onClick) }
        override fun box(v: View) { s.box(v) }
        override fun dismiss() = s.dismiss()
    }

    fun attach(act: Activity, sheet: Sheet, g: SportsGame) {
        val s = OnSheet(sheet)
        watch(act, s, g)
        addons(act, s, g)
        if (!SportsLeagues.isEspn(g.league)) return
        val hide = Prefs.hideScores
        Http.background {
            val sum = if (hide || g.state == GameState.UPCOMING) null else try { SportsEspn.summary(g.league, g.id, g.state == GameState.LIVE) } catch (_: Exception) { null }
            val stand = if (SportsEspn.hasStandings(g.league)) try { SportsEspn.standings(g.league) } catch (_: Exception) { null } else null
            Http.post { if (!act.isFinishing) { sum?.let { summary(act, s, g, it) }; stand?.let { standing(s, g, it) } } }
        }
    }

    // ---- Where to watch

    fun watch(act: Activity, s: Out, g: SportsGame) {
        if (!LiveTv.configured) return
        var all = false
        fun show() {
            Http.background {
                val picks = SportsWatch.picksFor(g)
                val now = System.currentTimeMillis()
                val found = SportsWatch.find(g, LiveTv.channels, { LiveTv.programmes(it) }, picks, now, all)
                val more = if (all || Prefs.sportsRegion.isBlank() || !s.canReset) 0 else (SportsWatch.find(g, LiveTv.channels, { LiveTv.programmes(it) }, picks, now, true).size - found.size).coerceAtLeast(0)
                Http.post { if (!act.isFinishing) draw(act, s, g, found, picks.isNotEmpty(), more) { all = true; s.reset(); show() } }
            }
        }
        if (LiveTv.channels.isEmpty()) LiveTv.load(act, false, {}) { _, _ -> Http.post { show() } } else show()
    }

    private fun draw(act: Activity, s: Out, g: SportsGame, found: List<SportsWatch.Match>, hasPicks: Boolean, more: Int, showMore: () -> Unit) {
        s.label("WATCH ON YOUR CHANNELS")
        if (found.isEmpty()) s.text("None of your channels list this game. Know where it is on? Pick the channel and it is remembered.")
        val fmt = java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault())
        found.forEach { m ->
            val sub = when (m.why) {
                SportsWatch.Why.PICKED -> "Your pick" + (m.programme?.let { " · now: ${it.title}" } ?: "")
                SportsWatch.Why.GUIDE -> (if (m.onNow) "On now" else "At ${fmt.format(m.programme?.start ?: 0L)}") + (m.programme?.let { " · ${it.title}" } ?: "")
                SportsWatch.Why.NETWORK -> "The game's network" + (m.programme?.let { " · now: ${it.title}" } ?: "")
            }
            s.card("${m.channel.number}  ${m.channel.name}", sub, if (m.onNow && m.why != SportsWatch.Why.NETWORK) "LIVE" else null) {
                LiveTv.queue = found.map { it.channel }
                act.startActivity(Intent(act, LivePlayerActivity::class.java).putExtra("key", m.channel.key))
                s.dismiss()
            }
        }
        found.firstOrNull()?.let { m -> s.card("Add to Multiview", "Puts ${m.channel.name} in a pane next to your other channels", null) {
            val at = SportsMultiview.add(m.channel.key)
            if (at < 0) Pop.toast(act, "All four panes are taken") else act.startActivity(Intent(act, tv.myliststv.launcher.screens.MultiviewActivity::class.java))
        } }
        if (more > 0) s.card("Show $more more from other regions", "Channels from: " + SportsRegions.shortName(Prefs.sportsRegion), null) { showMore() }
        s.card("Pick a channel…", "Choose the channel this game is on", null) { pick(act, g) }
        if (hasPicks) s.card("Forget my picks for this game", null, null) { SportsWatch.picksFor(g).forEach { SportsWatch.unpick(g, it) }; Pop.toast(act, "Picks removed"); s.dismiss() }
    }

    /** Every channel, with a search box; the one chosen is remembered for this game or for every game of its league. */
    private fun pick(act: Activity, g: SportsGame) {
        val s = Sheet(act, "Pick the channel", "Type part of the channel's name.")
        var q = ""
        fun fill() {
            s.clearFrom(1)
            val all = LiveTv.channels.filter { q.isBlank() || it.name.contains(q.trim(), true) || it.number.toString() == q.trim() }.take(40)
            if (all.isEmpty()) s.text("No channel matches.")
            all.forEach { c -> s.card("${c.number}  ${c.name}", c.group.takeIf { it.isNotEmpty() }) {
                s.dismiss()
                Sheet.menu(act, c.name, "Use it for…", SportsWatch.scopes(g, SportsLeagues.find(g.league)?.name ?: g.leagueName).map { (label, scope) -> label to { SportsWatch.pick(g, c.key, scope); Pop.toast(act, "Remembered: " + label.replaceFirstChar { it.lowercase() }) } })
            } }
        }
        val field = s.field("Search channels", "") { v -> q = v; fill() }
        field.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
            override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
            override fun afterTextChanged(e: android.text.Editable?) { q = e?.toString().orEmpty(); fill() }
        })
        fill(); s.show()
    }

    // ---- Period scores, scoring plays, highlights

    fun summary(act: Activity, s: Out, g: SportsGame, sum: SportsEspn.Summary) {
        if (sum.periods.isNotEmpty() && sum.labels.isNotEmpty()) {
            val c = act
            val t = Ui.vbox(c).apply { setPadding(Ui.dp(c, 14), Ui.dp(c, 10), Ui.dp(c, 14), Ui.dp(c, 10)) }
            fun row(name: String, cells: List<String>, total: String, head: Boolean) {
                val r = Ui.hbox(c, 4).apply { gravity = Gravity.CENTER_VERTICAL }
                r.addView(Ui.text(c, name, 14f, if (head) Ui.DIM else Ui.TEXT, !head, 1), LinearLayout.LayoutParams(0, -2, 1f))
                (cells + total).forEachIndexed { i, x -> r.addView(Ui.text(c, x, 14f, if (head) Ui.DIM else if (i == cells.size) Ui.TEXT else Ui.TEXT2, i == cells.size && !head, 1).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(Ui.dp(c, 34), -2)) }
                t.addView(r, Ui.matchWrap().apply { topMargin = Ui.dp(c, 4) })
            }
            row("", sum.labels, "T", true)
            sum.periods.forEach { row(it.abbr, it.cells, it.total, false) }
            s.label("SCORE BY PERIOD"); s.box(t)
        }
        val plays = upTo(sum.plays, g)
        if (plays.isNotEmpty()) {
            s.label("SCORING")
            plays.take(16).forEach { p ->
                val who = listOfNotNull(g.home, g.away).firstOrNull { it.id == p.teamId }?.abbr
                val score = if (p.away.isNotEmpty() && p.home.isNotEmpty() && g.away != null && g.home != null) "${g.away.abbr} ${p.away}  ${g.home.abbr} ${p.home}" else null
                s.card(listOf(p.period, p.clock).filter { it.isNotEmpty() }.joinToString(" ") + (who?.let { "  ·  $it" } ?: ""), p.text.takeIf { it.isNotEmpty() }, score) { }
            }
        }
        if (sum.videos.isNotEmpty()) {
            s.label("HIGHLIGHTS")
            sum.videos.take(6).forEach { v ->
                s.card(v.title.ifEmpty { "Clip" }, null, if (v.seconds > 0) "${v.seconds / 60}:%02d".format(v.seconds % 60) else null) {
                    // The app's own player, like everything else; a clip is not a title, so it is never kept in Continue Watching.
                    val title = v.title.ifEmpty { "Clip" }
                    PlaySession.apply {
                        meta = Meta("clip:" + v.url.hashCode(), "sport", title); videoId = meta!!.id; season = -1; episode = -1; episodeTitle = null
                        val st = StreamItem("Clip", "", v.url, title, "", title, null, 0, 0L, false, false, null)
                        ranked = listOf(st); current = st; autoSelected = false; resolving = false; resumeMs = 0L; noStreams = null
                    }
                    act.startActivity(Intent(act, tv.myliststv.launcher.screens.PlayerActivity::class.java)); s.dismiss()
                }
            }
        }
    }

    /** Team statistics (as bars), leaders, earlier meetings and line-ups. Not drawn for a live game while Score Delay holds scores back (they would run ahead of the stream). */
    fun extras(act: Activity, s: Out, g: SportsGame, ex: GameExtras) {
        val spoils = g.state == GameState.LIVE && SportsDelay.delayMs() > 0
        val away = g.away; val home = g.home
        fun col(t: SportsTeam?) = t?.let { if (it.color != 0) it.color else SportsTeamBook.colorOf(g.league, it.id) } ?: 0
        if (ex.stats.isNotEmpty() && !spoils && away != null && home != null) {
            s.label("TEAM STATS")
            val c = act
            val box = Ui.vbox(c).apply { setPadding(Ui.dp(c, 14), Ui.dp(c, 8), Ui.dp(c, 14), Ui.dp(c, 12)) }
            val head = Ui.hbox(c, 4)
            head.addView(Ui.text(c, away.abbr, 13f, Ui.DIM, true, 1), LinearLayout.LayoutParams(0, -2, 1f)); head.addView(Ui.text(c, home.abbr, 13f, Ui.DIM, true, 1).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 1f))
            box.addView(head, Ui.matchWrap())
            ex.stats.forEach { st ->
                val line = Ui.hbox(c, 8)
                line.addView(Ui.text(c, st.away, 15f, Ui.TEXT, true, 1), LinearLayout.LayoutParams(Ui.dp(c, 64), -2))
                line.addView(Ui.text(c, st.label, 12f, Ui.DIM, true, 1).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, -2, 1f))
                line.addView(Ui.text(c, st.home, 15f, Ui.TEXT, true, 1).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(Ui.dp(c, 64), -2))
                box.addView(line, Ui.matchWrap().apply { topMargin = Ui.dp(c, 8) })
                val a = st.awayValue; val h = st.homeValue
                if (a != null && h != null && a + h > 0) {
                    val bar = Ui.hbox(c, 2)
                    bar.addView(View(c).apply { setBackgroundColor(col(away).let { if (it == 0) Ui.BRAND_FILL else it or Ui.BG }) }, LinearLayout.LayoutParams(0, Ui.dp(c, 5), a.toFloat().coerceAtLeast(0.01f)))
                    bar.addView(View(c).apply { setBackgroundColor(col(home).let { if (it == 0) Ui.FILL_STRONG else it or Ui.BG }) }, LinearLayout.LayoutParams(0, Ui.dp(c, 5), h.toFloat().coerceAtLeast(0.01f)))
                    box.addView(bar, Ui.matchWrap().apply { topMargin = Ui.dp(c, 4) })
                }
            }
            s.box(box)
        }
        if (ex.performers.isNotEmpty() && !spoils) {
            s.label("LEADERS")
            ex.performers.forEach { p -> s.card(p.name, p.line.ifEmpty { null }, p.category.ifEmpty { null }, false) { } }
        }
        if (ex.meetings.isNotEmpty()) {
            s.label("EARLIER MEETINGS")
            val fmt = java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault())
            ex.meetings.forEach { m -> s.card(m.text, null, m.dateMs?.let { fmt.format(java.util.Date(it)) }, false) { } }
        }
        if (ex.lineups.isNotEmpty()) {
            s.label("STARTING LINE-UPS")
            val c = act
            val cols = Ui.hbox(c, 12).apply { setPadding(Ui.dp(c, 14), Ui.dp(c, 10), Ui.dp(c, 14), Ui.dp(c, 12)); gravity = Gravity.TOP }
            ex.lineups.forEach { l ->
                val col = Ui.vbox(c)
                col.addView(Ui.text(c, l.team + (l.formation?.let { "  \u00B7  $it" } ?: ""), 13f, Ui.DIM, true, 1))
                l.players.forEach { p -> col.addView(Ui.text(c, p, 14f, Ui.TEXT2, false, 1), Ui.matchWrap().apply { topMargin = Ui.dp(c, 3) }) }
                cols.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            }
            s.box(cols)
        }
    }

    /** With Score Delay on, the scoring plays the shown score has not reached yet wait. */
    fun upTo(plays: List<SportsEspn.Play>, g: SportsGame): List<SportsEspn.Play> {
        if (SportsDelay.delayMs() <= 0) return plays
        val a = g.away?.score?.toDoubleOrNull(); val h = g.home?.score?.toDoubleOrNull() ?: return plays
        if (a == null) return plays
        return plays.filter { p -> (p.away.toDoubleOrNull() ?: 0.0) <= a && (p.home.toDoubleOrNull() ?: 0.0) <= h }
    }

    // ---- Where the teams stand

    private fun standing(s: Out, g: SportsGame, st: SportsEspn.Standings) {
        val ids = setOfNotNull(g.home?.id, g.away?.id)
        val grp = st.groups.firstOrNull { gr -> gr.rows.any { it.id in ids } } ?: return
        val i = grp.rows.indexOfFirst { it.id in ids }
        val near = grp.rows.drop((i - 2).coerceAtLeast(0)).take(6)
        val offset = (i - 2).coerceAtLeast(0)
        s.label(grp.name.ifEmpty { "Standings" })
        near.forEachIndexed { k, r ->
            s.card("${offset + k + 1}. ${r.name}", st.headers.zip(r.cells).filter { it.second.isNotEmpty() }.joinToString("  ") { "${it.first} ${it.second}" }, null, r.id in ids) { }
        }
    }
}
