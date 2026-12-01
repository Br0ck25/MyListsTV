package tv.myliststv.launcher.ui

import androidx.annotation.OptIn
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import java.nio.ByteBuffer
import kotlin.math.abs

/**
 * Moves the sound against the picture. A positive [delayMs] plays the sound later (silence is put in front of it after every start or seek);
 * a negative one plays it earlier (the first part of it is dropped). The player has to be flushed (a seek to where it is) for a new value to
 * take effect. Sound sent on to the TV as Dolby or DTS (passthrough) cannot be moved: that path never reaches this.
 */
@OptIn(UnstableApi::class)
class AudioDelay : BaseAudioProcessor() {
    @Volatile var delayMs = 0L
    private var silence = 0   // bytes of silence still to put in
    private var skip = 0      // bytes of sound still to drop

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (!Util.isEncodingLinearPcm(inputAudioFormat.encoding)) throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        return inputAudioFormat
    }

    override fun onFlush() {
        val f = inputAudioFormat
        val bytes = (abs(delayMs) * f.sampleRate / 1000).toInt() * Util.getPcmFrameSize(f.encoding, f.channelCount)
        silence = if (delayMs > 0) bytes else 0
        skip = if (delayMs < 0) bytes else 0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (skip > 0) { val d = minOf(skip, inputBuffer.remaining()); inputBuffer.position(inputBuffer.position() + d); skip -= d }
        val n = inputBuffer.remaining()
        if (n == 0) return
        val out = replaceOutputBuffer(silence + n)
        if (silence > 0) { out.put(ByteArray(silence)); silence = 0 }
        out.put(inputBuffer)
        out.flip()
    }
}
