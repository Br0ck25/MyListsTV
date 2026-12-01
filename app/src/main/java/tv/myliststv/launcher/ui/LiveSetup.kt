package tv.myliststv.launcher.ui

import android.app.Activity
import android.widget.EditText
import tv.myliststv.launcher.data.LiveTv
import tv.myliststv.launcher.data.Prefs

/** The Live TV playlist's settings: the playlist link (or an Xtream login), the programme guide link, refreshing and removing. [done] runs after anything changed. */
object LiveSetup {
    fun show(act: Activity, done: () -> Unit) {
        val set = LiveTv.configured
        Sheet.menu(act, "Live TV playlist", if (set) "A playlist is set." else "Nothing is set up yet.", listOf(
            "Playlist link (M3U)" to {
                Sheet.ask(act, "Playlist link", "https://example.com/playlist.m3u", "Save", "The link your IPTV provider gave you for its channel list (an M3U or M3U8 file).", initial = Prefs.livePlaylist) { v ->
                    Prefs.livePlaylist = v.trim(); LiveTv.reset(); done()
                }
            },
            "Xtream login" to { xtream(act, done) },
            "Program guide link (XMLTV)" to {
                Sheet.ask(act, "Program guide link", "https://example.com/epg.xml", "Save", "Optional: the XMLTV guide that goes with the playlist (a .xml or .xml.gz link). An Xtream login sets this by itself.", initial = Prefs.liveEpg) { v ->
                    Prefs.liveEpg = v.trim(); LiveTv.reset(); done()
                }
            },
            "Refresh playlist and guide" to { LiveTv.reset(); done() },
            "Remove playlist" to {
                Sheet.confirm(act, "Remove the playlist?", "Live TV goes back to empty. Your favorites stay.", "Remove", "Keep") { LiveTv.clear(); done() }
            }))
    }

    private fun xtream(act: Activity, done: () -> Unit) {
        val s = Sheet(act, "Xtream login", "Your provider gives you a server address, a username and a password.")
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
        s.card("Cancel") { s.dismiss() }
        s.show(); server.requestFocus()
    }
}
