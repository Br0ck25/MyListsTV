package tv.myliststv.launcher.screens

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import tv.myliststv.launcher.ui.*

/** A short video (a game highlight) full screen: the player's own bar, OK pauses, Back leaves. Extras: "url" and "title". */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class ClipActivity : Activity() {
    private lateinit var player: ExoPlayer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra("url") ?: run { finish(); return }
        val c = this
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val root = FrameLayout(c).apply { setBackgroundColor(Ui.BG) }
        val view = PlayerView(c).apply { useController = true; controllerShowTimeoutMs = 3000; resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT; setShutterBackgroundColor(Ui.BG) }
        root.addView(view, FrameLayout.LayoutParams(-1, -1))
        val title = Ui.text(c, intent.getStringExtra("title").orEmpty(), 16f, Ui.TEXT, true, 1).apply { setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 16), Ui.dp(c, 8)); background = Ui.rounded(c, Ui.SCRIM_SLATE, Ui.R_CARD) }
        root.addView(title, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(Ui.dp(c, 24), Ui.dp(c, 24), Ui.dp(c, 24), 0) })
        val note = Ui.text(c, "", 16f, Ui.TEXT, true).apply { visibility = View.GONE; setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 16), Ui.dp(c, 8)); background = Ui.rounded(c, Ui.SCRIM_SLATE, Ui.R_CARD) }
        root.addView(note, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        setContentView(root)
        player = ExoPlayer.Builder(this, PlayerEngine.renderers(this)).build()
        player.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        view.player = player
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                when (state) { Player.STATE_BUFFERING -> { note.text = "Loading…"; note.visibility = View.VISIBLE }; Player.STATE_READY -> note.visibility = View.GONE; Player.STATE_ENDED -> finish() }
            }
            override fun onPlayerError(error: PlaybackException) { note.text = "This clip will not play."; note.visibility = View.VISIBLE }
        })
        player.setMediaSource(PlayerEngine.mediaSourceFactory(this, emptyMap()).createMediaSource(MediaItem.fromUri(url)))
        player.prepare(); player.playWhenReady = true
        view.requestFocus()
    }

    override fun onStop() { super.onStop(); if (::player.isInitialized) player.pause() }
    override fun onDestroy() { if (::player.isInitialized) player.release(); super.onDestroy() }
}
