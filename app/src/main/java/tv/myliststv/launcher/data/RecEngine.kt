package tv.myliststv.launcher.data

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** A playlist of an HLS stream, read just enough to save it: the pieces in order, which are new, whether it has an end, and how they are locked. */
object Hls {
    class Seg(val url: String, val seq: Long, val keyUrl: String?, val iv: ByteArray?)
    class Variant(val url: String, val bandwidth: Long)
    class Playlist(val variants: List<Variant>, val segs: List<Seg>, val ended: Boolean, val targetSec: Int, val initUrl: String?)

    private fun attr(line: String, name: String): String? = Regex("""(?:^|[:,])$name=("([^"]*)"|[^,]*)""").find(line)?.let { it.groupValues[2].ifEmpty { it.groupValues[1].trim('"') } }

    private fun abs(base: String, rel: String) = try { URL(URL(base), rel).toString() } catch (_: Exception) { rel }

    fun hex(s: String): ByteArray? = try {
        val t = s.removePrefix("0x").removePrefix("0X").padStart(32, '0')
        ByteArray(16) { t.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    } catch (_: Exception) { null }

    fun parse(text: String, base: String): Playlist {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val variants = ArrayList<Variant>(); val segs = ArrayList<Seg>()
        var seq = 0L; var ended = false; var target = 6; var init: String? = null
        var keyUrl: String? = null; var keyIv: ByteArray? = null
        var bw = -1L
        for (l in lines) {
            when {
                l.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> seq = l.substringAfter(':').trim().toLongOrNull() ?: 0L
                l.startsWith("#EXT-X-TARGETDURATION:") -> target = l.substringAfter(':').trim().toIntOrNull() ?: 6
                l.startsWith("#EXT-X-ENDLIST") -> ended = true
                l.startsWith("#EXT-X-STREAM-INF:") -> bw = attr(l, "BANDWIDTH")?.toLongOrNull() ?: 0L
                l.startsWith("#EXT-X-MAP:") -> attr(l, "URI")?.let { init = abs(base, it) }
                l.startsWith("#EXT-X-KEY:") -> {
                    if (attr(l, "METHOD") == "AES-128") { keyUrl = attr(l, "URI")?.let { abs(base, it) }; keyIv = attr(l, "IV")?.let(::hex) } else { keyUrl = null; keyIv = null }
                }
                l.startsWith("#") -> { }
                else -> {
                    if (bw >= 0) { variants += Variant(abs(base, l), bw); bw = -1L }
                    else { segs += Seg(abs(base, l), seq, keyUrl, keyIv); seq++ }
                }
            }
        }
        return Playlist(variants, segs, ended, target, init)
    }

    /** The picture quality to save: the biggest the stream has. */
    fun best(p: Playlist): Variant? = p.variants.maxByOrNull { it.bandwidth }
}

/**
 * Reads what a [Rec] points at and writes it to a [RecStorage.Sink]: a live channel until its end time, a movie or episode until it is all there, an HLS
 * stream piece by piece, or a file on a share. A broken connection is tried again (a recording until its end time, a download a few times) and a download
 * carries on from where it was. Everything runs on the calling thread, which is a worker's. It gives back what went wrong, or null.
 */
object RecEngine {
    private const val UA = "MyListsTV/0.1"
    private const val GIVE_UP_MS = 90_000L

    fun run(r: Rec, sink: RecStorage.Sink, resumeFrom: Long, endAt: Long, stopped: () -> Boolean, progress: (bytes: Long, total: Long) -> Unit): String? {
        return try {
            when {
                r.source.startsWith("smb://") -> copyShare(r, sink, resumeFrom, stopped, progress)
                r.source.startsWith("file://") -> copyFile(r, sink, resumeFrom, stopped, progress)
                else -> {
                    val first = if (r.source.substringBefore('?').lowercase().endsWith(".m3u8")) true else sniffHls(r)
                    if (first) hls(r, sink, endAt, stopped, progress) else progressive(r, sink, resumeFrom, endAt, stopped, progress)
                }
            }
        } catch (e: Exception) { e.message ?: e.javaClass.simpleName }
    }

    // ---- HTTP

    private fun open(r: Rec, url: String, range: Long = 0L): HttpURLConnection {
        var u = url
        repeat(6) {
            val c = URL(u).openConnection() as HttpURLConnection
            c.connectTimeout = 15_000; c.readTimeout = 20_000; c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", r.userAgent ?: UA)
            r.headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (range > 0) c.setRequestProperty("Range", "bytes=$range-")
            val code = c.responseCode
            if (code in 300..399) { val loc = c.getHeaderField("Location") ?: throw IOException("Redirected nowhere"); c.disconnect(); u = URL(URL(u), loc).toString(); return@repeat }
            return c
        }
        throw IOException("Too many redirects")
    }

    private fun sniffHls(r: Rec): Boolean = try {
        val c = open(r, r.source)
        val type = (c.contentType ?: "").lowercase()
        val hls = "mpegurl" in type
        c.disconnect(); hls
    } catch (_: Exception) { false }

    private fun text(r: Rec, url: String): String { val c = open(r, url); if (c.responseCode !in 200..299) { c.disconnect(); throw IOException("HTTP ${c.responseCode}") }; return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) } }

    private fun bytes(r: Rec, url: String): ByteArray { val c = open(r, url); if (c.responseCode !in 200..299) { c.disconnect(); throw IOException("HTTP ${c.responseCode}") }; return c.inputStream.use { it.readBytes() } }

    /** One continuous stream: a channel's .ts or a movie file. */
    private fun progressive(r: Rec, sink: RecStorage.Sink, resumeFrom: Long, endAt: Long, stopped: () -> Boolean, progress: (Long, Long) -> Unit): String? {
        val live = r.isRec
        var pos = resumeFrom
        var total = 0L
        var failedAt = 0L; var fails = 0
        val buf = ByteArray(64 * 1024)
        while (true) {
            if (stopped() || System.currentTimeMillis() >= endAt) return null
            try {
                val c = open(r, r.source, if (!live && pos > 0) pos else 0L)
                val code = c.responseCode
                if (code == 416) { c.disconnect(); return null }
                if (code !in 200..299) { c.disconnect(); throw IOException(if (code == 403 || code == 401) "The provider refused the link (HTTP $code)" else if (code == 404) "The link no longer exists (404)" else "HTTP $code") }
                var skip = 0L
                if (!live) {
                    val len = c.contentLengthLong
                    if (code == 206) total = pos + len else { total = len; skip = pos }   // a server that ignores the range sends it all again
                }
                c.inputStream.use { inp ->
                    var toSkip = skip
                    while (true) {
                        if (stopped() || System.currentTimeMillis() >= endAt) { c.disconnect(); return null }
                        val n = inp.read(buf); if (n < 0) break
                        var off = 0; var len = n
                        if (toSkip > 0) { val k = minOf(toSkip, len.toLong()).toInt(); toSkip -= k; off = k; len -= k }
                        if (len > 0) { sink.write(buf, off, len); pos += len; fails = 0; progress(pos, total) }
                    }
                }
                if (live) { Thread.sleep(1_000); continue }   // the channel closed the connection: connect again, until the end time
                if (total <= 0 || pos >= total) return null
            } catch (e: InterruptedException) { return null }
            catch (e: Exception) {
                if (stopped()) return null
                if (live) { if (System.currentTimeMillis() >= endAt) return null; try { Thread.sleep(3_000) } catch (_: InterruptedException) { return null }; continue }
                if (fails == 0) failedAt = System.currentTimeMillis()
                if (++fails >= 5 || System.currentTimeMillis() - failedAt > GIVE_UP_MS) return e.message ?: "The connection broke"
                try { Thread.sleep(2_000L * fails) } catch (_: InterruptedException) { return null }
            }
        }
    }

    /** An HLS stream: each new piece is fetched, unlocked when it is locked, and written after the last. */
    private fun hls(r: Rec, sink: RecStorage.Sink, endAt: Long, stopped: () -> Boolean, progress: (Long, Long) -> Unit): String? {
        var url = r.source
        var pl = Hls.parse(text(r, url), url)
        if (pl.variants.isNotEmpty()) { url = Hls.best(pl)!!.url; pl = Hls.parse(text(r, url), url) }
        val seen = LinkedHashSet<String>(); var wroteInit = false; var idle = 0
        val keys = HashMap<String, ByteArray>()
        var written = sink.written
        val live = r.isRec
        while (true) {
            if (stopped() || System.currentTimeMillis() >= endAt) return null
            var fresh = 0
            for (s in pl.segs) {
                if (stopped() || System.currentTimeMillis() >= endAt) return null
                if (!seen.add(s.url)) continue
                var data: ByteArray? = null; var err: Exception? = null
                for (t in 1..3) { try { data = bytes(r, s.url); break } catch (e: Exception) { err = e; if (stopped()) return null; Thread.sleep(500L * t) } }
                if (data == null) { if (live) continue else return err?.message ?: "A piece could not be fetched" }   // a live stream moves on; a movie must be whole
                if (s.keyUrl != null) {
                    val key = keys.getOrPut(s.keyUrl) { bytes(r, s.keyUrl) }
                    val iv = s.iv ?: ByteArray(16).also { var q = s.seq; for (i in 15 downTo 8) { it[i] = (q and 0xff).toByte(); q = q shr 8 } }
                    val ci = Cipher.getInstance("AES/CBC/PKCS5Padding"); ci.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
                    data = ci.doFinal(data)
                }
                if (!wroteInit && pl.initUrl != null) { val i = bytes(r, pl.initUrl!!); sink.write(i, 0, i.size); wroteInit = true }
                sink.write(data, 0, data.size); written += data.size; fresh++
                progress(written, 0L)
            }
            if (pl.ended) return null
            idle = if (fresh == 0) idle + 1 else 0
            if (!live && idle >= 4) return null
            try { Thread.sleep((pl.targetSec * 500L).coerceIn(1_000L, 4_000L)) } catch (_: InterruptedException) { return null }
            pl = try { Hls.parse(text(r, url), url) } catch (e: Exception) { if (!live) return e.message; pl }
        }
    }

    // ---- A file on this box or a drive, copied to where this download is saved

    private fun copyFile(r: Rec, sink: RecStorage.Sink, from: Long, stopped: () -> Boolean, progress: (Long, Long) -> Unit): String? {
        val f = java.io.File(r.source.removePrefix("file://"))
        if (!f.exists()) return "The file is not there any more"
        java.io.RandomAccessFile(f, "r").use { inp ->
            val size = inp.length(); var pos = from; inp.seek(pos); val buf = ByteArray(1 shl 20)
            while (pos < size) {
                if (stopped()) return null
                val n = inp.read(buf); if (n <= 0) break
                sink.write(buf, 0, n); pos += n; progress(pos, size)
            }
        }
        return null
    }

    // ---- A file on a share, copied to where this download is saved

    private fun copyShare(r: Rec, sink: RecStorage.Sink, from: Long, stopped: () -> Boolean, progress: (Long, Long) -> Unit): String? {
        val u = android.net.Uri.parse(r.source); val seg = u.pathSegments
        val share = SmbShares.find(u.host.orEmpty(), if (u.port > 0) u.port else 445, seg.firstOrNull().orEmpty()) ?: return "The network share is not set up on this box"
        val (f, size) = SmbClients.open(share, seg.drop(1).joinToString("/"))
        try {
            var pos = from; val buf = ByteArray(1 shl 20)
            while (pos < size) {
                if (stopped()) return null
                val n = f.read(buf, pos, 0, minOf(buf.size.toLong(), size - pos).toInt())
                if (n <= 0) break
                sink.write(buf, 0, n); pos += n; progress(pos, size)
            }
        } finally { try { f.close() } catch (_: Exception) { } }
        return null
    }
}
