package tv.myliststv.launcher.ui

import android.app.Activity
import android.content.Intent
import tv.myliststv.launcher.data.*
import tv.myliststv.launcher.screens.SportsPickActivity

/** Sports settings in one pop-up: score cards, reminders, Score Delay, which channels a game lists, hidden scores, and the way to Follow. Each row flips or asks, and the sheet stays open. */
object SportsSettingsSheet {
    private val EARLY = listOf(5, 10, 15, 30, 60)
    private val CARD_DELAYS = listOf(0, 5, 10, 15, 20, 30, 45, 60, 90)

    fun show(act: Activity, changed: () -> Unit) {
        val s = Sheet(act, "Sports settings", "Scores, reminders and channels")
        fun again() { s.dismiss(); show(act, changed) }
        fun fill() {
            val at = s.focusIndex(); s.clear()
            fun onOff(v: Boolean) = if (v) "On" else "Off"
            s.label("Cards and reminders")
            s.card("Score cards", "A card slides in from the right when a team you follow scores or its game ends", onOff(Prefs.sportsAlerts)) { Prefs.sportsAlerts = !Prefs.sportsAlerts; fill() }
            s.card("Score card delay", "Wait this long after a score before the card slides in, on top of Score Delay", if (Prefs.sportsCardDelay == 0) "None" else "${Prefs.sportsCardDelay} s") {
                Sheet.menu(act, "Score card delay", "Show the card after", CARD_DELAYS.map { sec -> (if (sec == 0) "No wait" else "$sec seconds") to { Prefs.sportsCardDelay = sec; show(act, changed) } }); s.dismiss()
            }
            s.card("Not for the game I am watching", "No score card for the game that is on in the live player; other games still show", onOff(Prefs.sportsHideWatched)) { Prefs.sportsHideWatched = !Prefs.sportsHideWatched; fill() }
            s.card("Remind me about my teams", "A panel before every game of a team you follow, not only the ones you asked for", onOff(Prefs.sportsRemindTeams)) { Prefs.sportsRemindTeams = !Prefs.sportsRemindTeams; fill() }
            s.card("How early", "When a reminder comes up before the start", "${Prefs.sportsRemindMin} min") {
                Sheet.menu(act, "How early", null, EARLY.map { m -> "$m minutes" to { Prefs.sportsRemindMin = m; show(act, changed) } }); s.dismiss()
            }
            s.card("Switch to the game by itself", "A minute before the start, with ten seconds to cancel, when a channel is sure to have it", onOff(Prefs.sportsSwitch)) { Prefs.sportsSwitch = !Prefs.sportsSwitch; fill() }
            s.label("Watching")
            s.card("Score Delay", "Streams run behind the live game. Scores, clocks, results and score cards wait this long so they do not show before you see it", SportsDelay.label(Prefs.sportsDelay)) {
                Sheet.menu(act, "Score Delay", "Hold scores back by", SportsDelay.CHOICES.map { sec -> SportsDelay.label(sec) to { Prefs.sportsDelay = sec; changed(); show(act, changed) } }); s.dismiss()
            }
            s.card("Channels from", "A game lists only this region's or language's channels, with the others one tap away", SportsRegions.shortName(Prefs.sportsRegion)) {
                Sheet.menu(act, "Channels from", null, SportsRegions.all.map { (code, name) -> name to { Prefs.sportsRegion = code; show(act, changed) } }); s.dismiss()
            }
            s.card("Preferred channel groups", "Channels in these groups go to the top of every game's list", if (Prefs.sportsGroups.isEmpty()) "None" else "${Prefs.sportsGroups.size}") { groups(act) { again() }; s.dismiss() }
            s.card("Forget my channel picks", "The channels you picked for a game, a team or a league network") {
                Prefs.sportsPicks = emptyList(); Prefs.sportsNetworks = emptyList(); Pop.toast(act, "Picks removed")
            }
            s.label("Spoilers")
            s.card("Hide scores", "No score on a card, in a game or in a card sliding in", onOff(Prefs.hideScores)) { Prefs.hideScores = !Prefs.hideScores; changed(); fill() }
            s.label("Your teams")
            s.card("Teams and leagues I follow", "Pick, search, follow a name") { s.dismiss(); act.startActivity(Intent(act, SportsPickActivity::class.java)) }
            s.focusAt(at)
        }
        fill(); s.show(); s.focusAt(0)
    }

    /** The groups of the viewer's channels, to tick the ones to put first. */
    private fun groups(act: Activity, back: () -> Unit) {
        val all = LiveTv.channels.map { it.group.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
        val s = Sheet(act, "Preferred channel groups", "Channels in a ticked group come first in every game's list")
        s.onDismiss { back() }
        fun fill() {
            s.clear()
            if (all.isEmpty()) s.text("No channel groups yet. Add a playlist in Live TV settings.")
            all.forEach { g ->
                val on = Prefs.sportsGroups.any { it.equals(g, true) }
                s.card(g, null, null, selected = on) { Prefs.sportsGroups = if (on) Prefs.sportsGroups.filter { !it.equals(g, true) } else Prefs.sportsGroups + g; fill() }
            }
        }
        fill(); s.show()
    }
}
