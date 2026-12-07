package tv.myliststv.launcher.ui

import android.app.Activity
import android.widget.EditText
import tv.myliststv.launcher.data.LiveTv
import tv.myliststv.launcher.data.Prefs
import tv.myliststv.launcher.data.SetupSync

/**
 * The Live TV settings: any number of playlists (M3U links) and programme guides (XMLTV links), an Xtream login that adds one of each, refreshing, and
 * removing everything. Links are shown by their host only, because many providers put a private key in them. [done] runs after anything changed.
 */
object LiveSetup {
    fun show(act: Activity, done: () -> Unit) {
        val pl = LiveTv.playlists(); val ep = LiveTv.epgs()
        Sheet.menu(act, "Live TV", if (pl.isEmpty()) "Nothing is set up yet." else "${pl.size} playlist${if (pl.size == 1) "" else "s"}, ${ep.size} guide${if (ep.size == 1) "" else "s"} added.", listOf(
            "Playlists (${pl.size})" to { playlists(act, done) },
            "Program guides (${ep.size})" to { guides(act, done) },
            "Xtream login" to { xtream(act, done) },
            "Categories (${Prefs.liveHiddenGroups.size} hidden)" to { categories(act, done) },
            "Refresh playlists and guides" to { LiveTv.reset(); done() },
            "Remove everything" to {
                Sheet.confirm(act, "Remove all playlists and guides?", "Live TV goes back to empty. Your favorites stay.", "Remove", "Keep") { LiveTv.clear(); done() }.back { show(act, done) }
            }))
    }

    // ---- Categories: hide the group buttons (Broadcast, News, ...) that are not wanted; their channels stay in All channels

    private fun categories(act: Activity, done: () -> Unit) {
        val groups = LiveTv.groups()
        val s = Sheet(act, "Categories", if (groups.isEmpty()) "The playlist has no categories yet." else "Choose the categories to show above the channels. Hidden ones stay in All channels.")
        // The sheet stays open while categories are switched: it is redrawn in place, the focus kept where it was.
        fun fill() {
            val at = s.focusIndex(); s.clear()
            val hidden = Prefs.liveHiddenGroups
            groups.forEach { g -> s.card(g, trailing = if (g in hidden) "Hidden" else "Shown", selected = g !in hidden) { Prefs.liveHiddenGroups = if (g in hidden) hidden - g else hidden + g; SetupSync.changed(); done(); fill() } }
            if (hidden.isNotEmpty()) s.card("Show all categories") { Prefs.liveHiddenGroups = emptyList(); SetupSync.changed(); done(); fill() }
            s.card("Back") { s.dismiss(); show(act, done) }
            s.focusAt(at)
        }
        s.back { show(act, done) }
        fill(); s.show(); s.focusAt(0)
    }

    // ---- Playlists

    private fun playlists(act: Activity, done: () -> Unit) {
        val list = LiveTv.playlists()
        val s = Sheet(act, "Playlists", "Every playlist's channels are put together on the Live TV page. A playlist that names its own guide gets that guide automatically.")
        val first = list.map { src -> s.card(src.name.ifEmpty { LiveTv.hostOf(src.url) }, LiveTv.hostOf(src.url).takeIf { it != src.name }) { s.dismiss(); edit(act, src, done) } }.firstOrNull()
        val add = s.card("Add a playlist", highlighted = true) { s.dismiss(); form(act, null, done) }
        s.card("Back") { s.dismiss(); show(act, done) }
        s.back { show(act, done) }
        s.show(); (first ?: add).requestFocus()
    }

    private fun edit(act: Activity, src: LiveTv.Source, done: () -> Unit) {
        Sheet.menu(act, src.name.ifEmpty { LiveTv.hostOf(src.url) }, LiveTv.hostOf(src.url), listOf(
            "Change name or link" to { form(act, src, done) },
            "Remove this playlist" to { LiveTv.savePlaylists(LiveTv.playlists().filter { it.url != src.url }); done() },
            "Back" to { playlists(act, done) })).back { playlists(act, done) }
    }

    /** A name (optional) and a link. [old] is the playlist being changed, null for a new one. */
    private fun form(act: Activity, old: LiveTv.Source?, done: () -> Unit) {
        val s = Sheet(act, if (old == null) "Add a playlist" else "Change playlist", "The link your IPTV provider gave you for its channel list (an M3U or M3U8 file).")
        lateinit var name: EditText
        lateinit var link: EditText
        val save = {
            val u = link.text.toString().trim()
            if (!u.startsWith("http", true)) Pop.toast(act, "The link should start with http:// or https://", true)
            else {
                val n = name.text.toString().trim().ifEmpty { LiveTv.hostOf(u) }
                val kept = LiveTv.playlists().filter { it.url != old?.url }
                LiveTv.savePlaylists(kept + LiveTv.Source(n, u))
                s.dismiss(); done()
            }
        }
        link = s.field("https://example.com/playlist.m3u", old?.url.orEmpty()) { name.requestFocus() }
        name = s.field("Name (optional)", old?.name.orEmpty()) { save() }
        s.card("Save", highlighted = true) { save() }
        s.card("Cancel") { s.dismiss(); if (old == null) playlists(act, done) else edit(act, old, done) }
        s.back { if (old == null) playlists(act, done) else edit(act, old, done) }
        s.show(); link.requestFocus()
    }

    // ---- Programme guides

    private fun guides(act: Activity, done: () -> Unit) {
        val list = LiveTv.epgs()
        val s = Sheet(act, "Program guides", "XMLTV guides (a .xml or .xml.gz link) are merged. A playlist's own guide link is used without being listed here.")
        val first = list.map { url -> s.card(LiveTv.hostOf(url), url.substringAfter(LiveTv.hostOf(url)).substringBefore('?').ifEmpty { null }) { s.dismiss(); editGuide(act, url, done) } }.firstOrNull()
        val add = s.card("Add a guide", highlighted = true) { s.dismiss(); guideForm(act, null, done) }
        s.card("Back") { s.dismiss(); show(act, done) }
        s.back { show(act, done) }
        s.show(); (first ?: add).requestFocus()
    }

    private fun editGuide(act: Activity, url: String, done: () -> Unit) {
        Sheet.menu(act, LiveTv.hostOf(url), null, listOf(
            "Change link" to { guideForm(act, url, done) },
            "Remove this guide" to { LiveTv.saveEpgs(LiveTv.epgs().filter { it != url }); done() },
            "Back" to { guides(act, done) })).back { guides(act, done) }
    }

    private fun guideForm(act: Activity, old: String?, done: () -> Unit) {
        Sheet.ask(act, if (old == null) "Add a guide" else "Change guide", "https://example.com/epg.xml", "Save", "The XMLTV guide link that goes with your playlists.", initial = old.orEmpty()) { v ->
            val u = v.trim()
            if (!u.startsWith("http", true)) Pop.toast(act, "The link should start with http:// or https://", true)
            else { LiveTv.saveEpgs((LiveTv.epgs().filter { it != old } + u).distinct()); done() }
        }.back { if (old == null) guides(act, done) else editGuide(act, old, done) }
    }

    // ---- Xtream

    private fun xtream(act: Activity, done: () -> Unit) {
        val s = Sheet(act, "Xtream login", "Your provider gives you a server address, a username and a password. This adds its playlist and guide.")
        lateinit var server: EditText
        lateinit var user: EditText
        lateinit var pass: EditText
        val go = {
            if (server.text.isBlank() || user.text.isBlank() || pass.text.isEmpty()) Pop.toast(act, "Fill in all three.", true)
            else { LiveTv.xtream(server.text.toString(), user.text.toString(), pass.text.toString()); s.dismiss(); done() }
        }
        server = s.field("Server, for example http://host:8080") { user.requestFocus() }
        user = s.field("Username") { pass.requestFocus() }
        pass = s.field("Password", password = true) { go() }
        s.card("Save", highlighted = true) { go() }
        s.card("Cancel") { s.dismiss(); show(act, done) }
        s.back { show(act, done) }
        s.show(); server.requestFocus()
    }
}
