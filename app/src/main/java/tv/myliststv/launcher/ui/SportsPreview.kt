package tv.myliststv.launcher.ui

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import tv.myliststv.launcher.data.*

/**
 * The window at the side of the Sports page (a TV): hold OK on a game and it plays here while the list is browsed. The channel is the first one that shows the game
 * ([SportsWatch], the viewer's own picks first), else the first stream an installed addon has for it. Nothing plays until a game is chosen, and it stops when the page is left.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class SportsPreview(private val act: Activity) {
    val view = Ui.vbox(act)
    private val box = AspectRatioFrameLayout(act).apply { setAspectRatio(16f / 9f); resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH; clipToOutline = true; background = Ui.rounded(act, Ui.BG, Ui.R_PANEL) }
    private val video = PlayerView(act).apply { useController = false; resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT; setShutterBackgroundColor(Ui.BG) }
    private val note = Ui.text(act, "", 14f, Ui.TEXT, true).apply { gravity = Gravity.CENTER }
    private val sub = Ui.text(act, "", 12f, Ui.DIM, false).apply { gravity = Gravity.CENTER }
    private var player: ExoPlayer? = null
    private var asked = 0
    private lateinit var msgBox: View

    init {
        val c = act
        box.addView(video, FrameLayout.LayoutParams(-1, -1))
        val msg = Ui.vbox(c).apply { gravity = Gravity.CENTER; setPadding(Ui.dp(c, 12), 0, Ui.dp(c, 12), 0); addView(Ui.text(c, "▶", 26f, Ui.DIM, false).apply { gravity = Gravity.CENTER }); addView(note); addView(sub) }
        box.addView(msg, FrameLayout.LayoutParams(-1, -1))
        msgBox = msg
        view.addView(box, Ui.matchWrap())
        view.addView(Ui.text(c, "Hold OK on a game to watch it here while you browse. OK opens the game info.", 13f, Ui.TEXT2).apply { setLineSpacing(0f, 1.1f); setPadding(Ui.dp(c, 14), Ui.dp(c, 12), Ui.dp(c, 14), Ui.dp(c, 12)); background = Ui.rounded(c, Ui.FILL, Ui.R_CARD) }, Ui.matchWrap().apply { topMargin = Ui.dp(c, 10) })
        idle()
    }

    private fun idle() { note.text = "Pick a game to watch here"; sub.text = "Hold OK on a game, or open it and pick a channel"; msgBox.visibility = View.VISIBLE }
    private fun say(t: String, s: String = "") { note.text = t; sub.text = s; msgBox.visibility = View.VISIBLE }

    /** Plays [g] in the window: finds where it is on, then plays the first match. */
    fun watch(g: SportsGame) {
        val mine = ++asked
        stop(); say("Finding ${SportsGameSheet.titleOf(g)}…")
        Http.background {
            val now = System.currentTimeMillis()
            val ch = if (LiveTv.configured) SportsWatch.find(g, LiveTv.channels, { LiveTv.programmes(it) }, SportsWatch.picksFor(g), now).firstOrNull()?.channel else null
            Http.post {
                if (mine != asked || act.isFinishing) return@post
                if (ch != null) {
                    if (AddonChannels.isAddress(ch.url)) AddonChannels.resolve(ch.url) { s -> if (mine == asked) { if (s == null) none() else play(s.url, s.headers, ch.name) } }
                    else play(ch.url, ch.userAgent?.let { mapOf("User-Agent" to it) } ?: emptyMap(), ch.name)
                } else SportsAddonSource.find(g) { found ->
                    if (mine != asked || act.isFinishing) return@find
                    val f = found.firstOrNull() ?: return@find none()
                    StreamResolver.resolve(f.meta.type, f.meta.id, StreamResolver.DEFAULT_TIMEOUT_MS, StreamResolver.Session({ _, _ -> }, { items, _ ->
                        val pick = items.firstOrNull { Downloads.saveable(it) }
                        if (mine == asked && !act.isFinishing) { if (pick == null) none() else play(pick.url, pick.headers, f.addon.name) }
                    }))
                }
            }
        }
    }

    private fun none() = say("None of your channels or addons has this game yet", "Open it and pick a channel")

    private fun play(url: String, headers: Map<String, String>, label: String) {
        stop(); say("Loading $label…")
        val p = ExoPlayer.Builder(act, PlayerEngine.renderers(act)).setLoadControl(PlayerEngine.liveLoadControl(pane = true)).build()
        p.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_READY) msgBox.visibility = View.GONE }
            override fun onPlayerError(error: PlaybackException) { say("This channel will not play", "Open the game and pick another") }
        })
        p.setMediaSource(PlayerEngine.mediaSourceFactory(act, headers).createMediaSource(MediaItem.fromUri(url)))
        video.player = p; player = p; p.prepare(); p.playWhenReady = true
    }

    /** Stops what plays; the window goes back to its message. */
    fun stop() { video.player = null; player?.release(); player = null }
    fun release() { asked++; stop(); idle() }
}
