package tv.myliststv.launcher.data

import android.util.Base64
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * How Stremio keeps which episodes of a show are watched: one text, "<anchor video id>:<anchor length>:<bits>", where the bits are one per video of
 * the show (in the order its details list them), packed eight to a byte, low bit first, compressed with zlib and written as base64.
 * The anchor is the last watched video and its place + 1, so a list that grew (new episodes) is lined up again by finding the anchor.
 */
object StremioBits {
    class Field(val anchor: String, val length: Int, val bits: ByteArray)

    fun parse(text: String?): Field? {
        if (text.isNullOrEmpty()) return null
        val p = text.split(':')
        if (p.size < 3) return null   // an anchor id may hold ":" itself, so the last two parts are the length and the bits and the rest is the id
        val length = p[p.size - 2].toIntOrNull() ?: return null
        val bits = try { inflate(Base64.decode(p.last(), Base64.DEFAULT)) } catch (_: Exception) { return null }
        return Field(p.dropLast(2).joinToString(":"), length, bits)
    }

    private fun bit(b: ByteArray, i: Int) = i >= 0 && i / 8 < b.size && ((b[i / 8].toInt() shr (i % 8)) and 1) != 0

    /** The videos in [videoIds] that [text] says are watched. */
    fun watchedIds(text: String?, videoIds: List<String>): Set<String> {
        val f = parse(text) ?: return emptySet()
        val at = videoIds.indexOf(f.anchor)
        if (at < 0) return emptySet()   // the anchor is gone from the list: nothing can be lined up
        val offset = f.length - at - 1
        val out = HashSet<String>()
        for (i in videoIds.indices) {
            val old = i + offset
            if (offset == 0) { if (bit(f.bits, i)) out += videoIds[i] }
            else if (old >= 0 && old < videoIds.size && bit(f.bits, old)) out += videoIds[i]
        }
        return out
    }

    /** The text for "these videos of [videoIds] are watched". */
    fun write(watched: Set<String>, videoIds: List<String>): String {
        val bytes = ByteArray((videoIds.size + 7) / 8)
        var last = 0
        videoIds.forEachIndexed { i, id -> if (id in watched) { bytes[i / 8] = (bytes[i / 8].toInt() or (1 shl (i % 8))).toByte(); last = i } }
        val anchor = videoIds.getOrElse(last) { "undefined" }
        return "$anchor:${last + 1}:" + Base64.encodeToString(deflate(bytes), Base64.NO_WRAP)
    }

    private fun deflate(b: ByteArray): ByteArray {
        val d = Deflater(6); d.setInput(b); d.finish()
        val out = ByteArrayOutputStream(); val buf = ByteArray(256)
        while (!d.finished()) out.write(buf, 0, d.deflate(buf))
        d.end(); return out.toByteArray()
    }

    private fun inflate(b: ByteArray): ByteArray {
        val i = Inflater(); i.setInput(b)
        val out = ByteArrayOutputStream(); val buf = ByteArray(256)
        while (!i.finished()) { val n = i.inflate(buf); if (n == 0 && (i.needsInput() || i.needsDictionary())) break; out.write(buf, 0, n) }
        i.end(); return out.toByteArray()
    }
}
