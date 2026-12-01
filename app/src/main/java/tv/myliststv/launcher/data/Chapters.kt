package tv.myliststv.launcher.data

import java.net.HttpURLConnection
import java.net.URL

/**
 * The chapters of a Matroska (.mkv) video, read straight from the file's header (the player itself does not report them). Only the start of the
 * file is fetched, plus the one spot the file's index points to when the chapters are further in. Other containers, or a file with none, give an empty list.
 */
object Chapters {
    data class Chapter(val startMs: Long, val title: String)

    private val EBML = "1A45DFA3".toLong(16)
    private val SEGMENT = "18538067".toLong(16)
    private val SEEKHEAD = "114D9B74".toLong(16)
    private val SEEK = 0x4DBBL
    private val SEEK_ID = 0x53ABL
    private val SEEK_POS = 0x53ACL
    private val CHAPTERS = "1043A770".toLong(16)
    private val EDITION = 0x45B9L
    private val ATOM = 0xB6L
    private val TIME_START = 0x91L
    private val DISPLAY = 0x80L
    private val CHAP_STRING = 0x85L
    private val CLUSTER = "1F43B675".toLong(16)
    private const val FIRST = 2 * 1024 * 1024

    private fun fetch(url: String, headers: Map<String, String>, from: Long, len: Int): ByteArray? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 12000
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        c.setRequestProperty("Range", "bytes=$from-${from + len - 1}")
        if (c.responseCode != 206 && !(c.responseCode == 200 && from == 0L)) null
        else c.inputStream.use { s ->
            val out = java.io.ByteArrayOutputStream(); val b = ByteArray(16 * 1024); var total = 0
            while (total < len) { val n = s.read(b, 0, minOf(b.size, len - total)); if (n < 0) break; out.write(b, 0, n); total += n }
            out.toByteArray()
        }
    } catch (_: Exception) { null }

    /** Reads the chapters of the video at [url]. Blocks: call it off the main thread. */
    fun read(url: String, headers: Map<String, String> = emptyMap()): List<Chapter> {
        if (!url.startsWith("http", true)) return emptyList()
        val head = fetch(url, headers, 0, FIRST) ?: return emptyList()
        if (head.size < 8 || id(head, 0)?.first != EBML) return emptyList()
        var p = 0
        // Skip the EBML header to the Segment.
        var segStart = -1; var segEnd = head.size
        while (p < head.size) {
            val (i, il) = id(head, p) ?: break
            val (sz, sl) = size(head, p + il) ?: break
            val data = p + il + sl
            if (i == SEGMENT) { segStart = data; segEnd = if (sz < 0) head.size else minOf(head.size.toLong(), data + sz).toInt(); break }
            if (sz < 0) break
            p = (data + sz).toInt()
        }
        if (segStart < 0) return emptyList()
        var seekTo = -1L
        p = segStart
        while (p < segEnd) {
            val (i, il) = id(head, p) ?: break
            val (sz, sl) = size(head, p + il) ?: break
            val data = p + il + sl
            if (i == CLUSTER) break   // the picture starts: nothing of interest follows in this stretch
            val end = if (sz < 0) segEnd else (data + sz).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            if (i == CHAPTERS && end <= head.size) return parse(head, data, end)
            if (i == SEEKHEAD) seekTo = seekFor(head, data, minOf(end, head.size)).takeIf { it >= 0 } ?: seekTo
            if (sz < 0 || end > head.size) break
            p = end
        }
        if (seekTo < 0) return emptyList()
        val buf = fetch(url, headers, segStart + seekTo, 256 * 1024) ?: return emptyList()
        val (i, il) = id(buf, 0) ?: return emptyList()
        val (sz, sl) = size(buf, il) ?: return emptyList()
        return if (i == CHAPTERS && sz >= 0) parse(buf, il + sl, minOf(buf.size.toLong(), il + sl + sz).toInt()) else emptyList()
    }

    /** Where the SeekHead (a list of "this element is at that place") says the Chapters are, relative to the start of the Segment's data, or -1. */
    private fun seekFor(b: ByteArray, from: Int, to: Int): Long {
        var p = from
        while (p < to) {
            val (i, il) = id(b, p) ?: return -1
            val (sz, sl) = size(b, p + il) ?: return -1
            val data = p + il + sl
            if (sz < 0) return -1
            val end = (data + sz).toInt()
            if (i == SEEK) {
                var q = data; var target = -1L; var pos = -1L
                while (q < end) {
                    val (ci, cl) = id(b, q) ?: break
                    val (cs, csl) = size(b, q + cl) ?: break
                    val d = q + cl + csl
                    if (cs < 0) break
                    if (ci == SEEK_ID) target = uint(b, d, cs.toInt())
                    if (ci == SEEK_POS) pos = uint(b, d, cs.toInt())
                    q = (d + cs).toInt()
                }
                if (target == CHAPTERS) return pos
            }
            p = end
        }
        return -1
    }

    private fun parse(b: ByteArray, from: Int, to: Int): List<Chapter> {
        val out = ArrayList<Chapter>()
        fun walk(f: Int, t: Int) {
            var p = f
            while (p < t) {
                val (i, il) = id(b, p) ?: return
                val (sz, sl) = size(b, p + il) ?: return
                val data = p + il + sl
                if (sz < 0) return
                val end = (data + sz).toInt().coerceAtMost(t)
                if (i == EDITION) walk(data, end)
                else if (i == ATOM) {
                    var start = -1L; var name = ""
                    var q = data
                    while (q < end) {
                        val (ci, cl) = id(b, q) ?: break
                        val (cs, csl) = size(b, q + cl) ?: break
                        val d = q + cl + csl
                        if (cs < 0) break
                        val ce = (d + cs).toInt().coerceAtMost(end)
                        if (ci == TIME_START) start = uint(b, d, cs.toInt())
                        else if (ci == DISPLAY && name.isEmpty()) {
                            var r = d
                            while (r < ce) {
                                val (di, dl) = id(b, r) ?: break
                                val (ds, dsl) = size(b, r + dl) ?: break
                                val dd = r + dl + dsl
                                if (ds < 0) break
                                if (di == CHAP_STRING) name = String(b, dd, minOf(ds.toInt(), b.size - dd), Charsets.UTF_8)
                                r = (dd + ds).toInt()
                            }
                        } else if (ci == ATOM) walk(q, ce)   // a chapter inside a chapter
                        q = ce
                    }
                    if (start >= 0) out += Chapter(start / 1_000_000, name.trim())
                }
                p = end
            }
        }
        walk(from, to)
        return out.distinctBy { it.startMs }.sortedBy { it.startMs }.mapIndexed { n, c -> if (c.title.isEmpty()) c.copy(title = "Chapter ${n + 1}") else c }
    }

    /** An element id (its length marker bits kept) and its byte length. */
    private fun id(b: ByteArray, p: Int): Pair<Long, Int>? {
        if (p >= b.size) return null
        val first = b[p].toInt() and 0xFF
        val len = Integer.numberOfLeadingZeros(first) - 24 + 1
        if (first == 0 || len > 4 || p + len > b.size) return null
        var v = 0L
        for (k in 0 until len) v = (v shl 8) or (b[p + k].toLong() and 0xFF)
        return v to len
    }

    /** An element's data size (-1 when unknown) and the byte length of the size field. */
    private fun size(b: ByteArray, p: Int): Pair<Long, Int>? {
        if (p >= b.size) return null
        val first = b[p].toInt() and 0xFF
        val len = Integer.numberOfLeadingZeros(first) - 24 + 1
        if (first == 0 || len > 8 || p + len > b.size) return null
        var v = (first and (0xFF shr len)).toLong()
        var allOnes = v == (0xFF shr len).toLong()
        for (k in 1 until len) { val x = b[p + k].toLong() and 0xFF; v = (v shl 8) or x; if (x != 0xFFL) allOnes = false }
        return (if (allOnes) -1L else v) to len
    }

    private fun uint(b: ByteArray, p: Int, n: Int): Long { var v = 0L; for (k in 0 until n.coerceAtMost(8)) if (p + k < b.size) v = (v shl 8) or (b[p + k].toLong() and 0xFF); return v }
}
