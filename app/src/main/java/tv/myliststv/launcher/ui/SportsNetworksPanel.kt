package tv.myliststv.launcher.ui

import android.app.Activity
import android.content.Intent
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import tv.myliststv.launcher.data.*

/**
 * League Networks, on the Sports page: the channels that belong to a league or a sport (NFL Network, NBA TV, Golf Channel...), found among the viewer's own channels
 * by name, each as a tile with what is on it now. OK plays it; holding OK chooses another copy of the channel (HD, 4K, another playlist) and remembers the choice.
 */
class SportsNetworksPanel(private val act: Activity) {
    private val tiles = Ui.vbox(act)
    private val cols = if (Phone.portrait(act)) 2 else 4

    /** The page: a scrolling list of tiles, filled now and again when the channels have loaded. */
    fun view(): View {
        val side = Ui.dp(act, Phone.edge(act, 48))
        val scroll = ScrollView(act).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; setPadding(side, Ui.dp(act, 4), side, Ui.dp(act, 40)); addView(tiles) }
        if (!LiveTv.configured) tiles.addView(Ui.text(act, "Add a playlist in Live TV settings to see your league networks.", 15f, Ui.TEXT2), Ui.matchWrap())
        else if (LiveTv.channels.isEmpty()) LiveTv.load(act, false, {}) { _, _ -> Http.post { if (!act.isFinishing) draw() } } else draw()
        return scroll
    }

    private fun draw() {
        val c = act
        tiles.removeAllViews()
        val chans = LiveTv.channels
        val all = SportsNetworks.tiles(SportsNetworks.find(chans), chans.associateBy { it.key })
        val now = System.currentTimeMillis()
        var firstFocus: View? = null
        all.groupBy { it.network.sport }.forEach { (sport, list) ->
            tiles.addView(Ui.text(c, sport.uppercase(), 13f, Ui.DIM, true), Ui.matchWrap().apply { topMargin = Ui.dp(c, 14); bottomMargin = Ui.dp(c, 6); leftMargin = Ui.dp(c, 4) })
            list.chunked(cols).forEach { rowTiles ->
                val row = Ui.hbox(c, 10)
                rowTiles.forEach { t -> val v = tile(t, now); row.addView(v, LinearLayout.LayoutParams(0, -2, 1f)); if (firstFocus == null && t.lead != null) firstFocus = v }
                repeat(cols - rowTiles.size) { row.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f)) }
                tiles.addView(row, Ui.matchWrap().apply { topMargin = Ui.dp(c, 8) })
            }
        }
        if (all.none { it.lead != null }) tiles.addView(Ui.text(c, "None of your channels are a league network. They are found by name (NFL Network, NBA TV, Golf Channel...).", 14f, Ui.DIM), Ui.matchWrap().apply { topMargin = Ui.dp(c, 12) })
        firstFocus?.requestFocus()
    }

    private fun tile(t: NetworkTile, now: Long): View {
        val c = act
        val box = Ui.vbox(c).apply { isFocusable = true; isClickable = true; Ui.rowStyle(c, this, Ui.R_PANEL, Ui.CARD) }
        val band = Ui.vbox(c).apply { gravity = Gravity.CENTER; background = if (t.lead != null) Ui.teamBand(c, t.network.color, Ui.R_CARD) else Ui.rounded(c, Ui.FILL, Ui.R_CARD) }
        band.addView(Ui.text(c, t.network.mark, 24f, if (t.lead != null) Ui.TEXT else Ui.DIM, true, 1))
        box.addView(band, LinearLayout.LayoutParams(-1, Ui.dp(c, 64)))
        val info = Ui.vbox(c).apply { setPadding(Ui.dp(c, 12), Ui.dp(c, 8), Ui.dp(c, 12), Ui.dp(c, 10)) }
        info.addView(Ui.text(c, t.network.name, 15f, if (t.lead != null) Ui.TEXT else Ui.DIM, true, 1))
        val now1 = t.lead?.let { ch -> LiveTv.programmes(ch).firstOrNull { it.start <= now && now < it.stop }?.title }
        val line = when { t.lead == null -> "Not in your channels"; now1 != null -> "On now: $now1"; else -> t.lead.name }
        info.addView(Ui.text(c, line, 13f, if (now1 != null) Ui.TEXT2 else Ui.DIM, false, 2), Ui.matchWrap().apply { topMargin = Ui.dp(c, 2) })
        if (t.others.isNotEmpty()) info.addView(Ui.text(c, "+${t.others.size} more cop${if (t.others.size == 1) "y" else "ies"}", 12f, Ui.DIM, false, 1), Ui.matchWrap().apply { topMargin = Ui.dp(c, 2) })
        box.addView(info, Ui.matchWrap())
        box.setOnClickListener { if (t.lead != null) play(t.lead) else Pop.toast(c, "${t.network.name} is not in your channels") }
        box.setOnLongClickListener {
            val all = listOfNotNull(t.lead) + t.others
            if (all.size > 1) Sheet.menu(c, t.network.name, "Use this copy", all.map { ch -> (ch.number.toString() + "  " + ch.name) to { SportsNetworks.pick(t.network.id, ch.key); Pop.toast(c, "Remembered"); draw() } })
            true
        }
        return box
    }

    private fun play(ch: LiveTv.Channel) {
        LiveTv.queue = listOf(ch)
        act.startActivity(Intent(act, tv.myliststv.launcher.screens.LivePlayerActivity::class.java).putExtra("key", ch.key))
    }
}
