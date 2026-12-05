package tv.myliststv.launcher.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Small HTTP layer: HttpURLConnection (built in, no library), a three-thread pool, and a disk cache
 * that answers instantly from the last copy and refreshes in the background (stale-while-revalidate).
 */
object Http {
    private const val MAX_CACHE_BYTES = 40L * 1024 * 1024
    /** The most an answer may be: a catalog or an API answer, and a picture. Anything bigger is refused rather than read into memory. */
    private const val MAX_TEXT = 8 * 1024 * 1024
    private const val MAX_IMAGE = 15 * 1024 * 1024
    private val io = Executors.newFixedThreadPool(3)
    /** Big downloads (playlists, guides, the app update) wait here, so they never hold up the rows and search on [io]. */
    private val slowIo = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())
    private var dir: File? = null
    private var cache: DiskCache? = null

    fun init(context: Context) {
        val d = File(context.cacheDir, "http").also { it.mkdirs() }
        dir = d
        cache = DiskCache(d, MAX_CACHE_BYTES).also { c -> io.execute { c.prune() } }
    }

    /** Calls [cb] on the main thread: first with the cached copy if any, then with a fresh copy if the cache was older than [ttlMs]. */
    fun get(url: String, ttlMs: Long, cb: (body: String?, fromCache: Boolean, error: String?) -> Unit) {
        io.execute {
            val f = file(url)
            val cached = try { if (f != null && f.exists()) f.readText() else null } catch (_: Exception) { null }
            val age = if (cached != null && f != null) System.currentTimeMillis() - f.lastModified() else Long.MAX_VALUE
            if (cached != null) main.post { cb(cached, true, null) }
            if (cached != null && age < ttlMs) return@execute
            try {
                val body = fetchBlocking(url, 12_000, 20_000)
                try { f?.writeText(body); cache?.wrote() } catch (_: Exception) {}
                main.post { cb(body, false, null) }
            } catch (e: Exception) {
                if (cached == null) main.post { cb(null, false, e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    /** Runs [block] on the network pool. */
    fun background(block: () -> Unit) { io.execute(block) }

    /** Runs a big download [block] on its own small pool. */
    fun slow(block: () -> Unit) { slowIo.execute(block) }

    fun post(block: () -> Unit) { main.post(block) }

    fun postDelayed(ms: Long, block: () -> Unit) { main.postDelayed(block, ms) }

    /** Where a redirect from [from] to [location] leads. Refuses one from https down to http: a link that carries a key must not leave encryption. */
    internal fun next(from: String, location: String?): String {
        val to = URL(URL(from), location ?: throw IOException("Redirect with no location"))
        if (from.startsWith("https:", true) && to.protocol.equals("http", true)) throw IOException("Refused a redirect from https to http")
        return to.toString()
    }

    /** Reads all of [i], or throws when it is more than [max] bytes or still going at [until] (a clock time). */
    internal fun readCapped(i: InputStream, max: Int, until: Long = Long.MAX_VALUE): ByteArray {
        val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(16 * 1024)
        while (true) {
            val n = i.read(buf); if (n < 0) break; out.write(buf, 0, n)
            if (out.size() > max) throw IOException("Answer too big")
            if (System.currentTimeMillis() > until) throw IOException("Took too long")
        }
        return out.toByteArray()
    }

    /**
     * Blocking download for use from a background thread. Follows up to five redirects, including http to https.
     * [readMs] is the longest silence; the whole answer must come within twice [connectMs] plus [readMs], so a server that drips it cannot hold a thread.
     */
    fun fetchBlocking(url: String, connectMs: Int, readMs: Int, headers: Map<String, String> = emptyMap()): String {
        val until = System.currentTimeMillis() + 2L * (connectMs + readMs)
        var current = url
        for (hop in 0..5) {
            val c = URL(current).openConnection() as HttpURLConnection
            c.connectTimeout = connectMs
            c.readTimeout = readMs
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "MyListsTV/0.1")
            c.setRequestProperty("Accept", "application/json,*/*")
            for ((k, v) in headers) c.setRequestProperty(k, v)
            try {
                val code = c.responseCode
                if (code in 300..399) { current = next(current, c.getHeaderField("Location")); continue }
                if (code !in 200..299) throw IllegalStateException("HTTP $code")
                return String(c.inputStream.use { readCapped(it, MAX_TEXT, until) })
            } finally {
                c.disconnect()
            }
        }
        throw IllegalStateException("Too many redirects")
    }

    /** One request with any method. Returns the HTTP status and the body text (empty for none). Never throws on a 4xx/5xx. For a background thread. */
    fun send(method: String, url: String, body: String?, contentType: String = "text/plain", headers: Map<String, String> = emptyMap(), readMs: Int = 20_000): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method; c.connectTimeout = 10_000; c.readTimeout = readMs; c.instanceFollowRedirects = false   // an API answer that redirects is wrong; never follow it with a body or a secret
            c.setRequestProperty("User-Agent", "MyListsTV/0.1"); c.setRequestProperty("Accept", "application/json,*/*"); headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", contentType); c.outputStream.use { it.write(body.toByteArray()) } }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.use { String(readCapped(it, MAX_TEXT)) } ?: ""
            return code to text
        } finally { c.disconnect() }
    }

    /** Sends [body] with PUT and returns the HTTP status. */
    fun put(url: String, body: String): Int = send("PUT", url, body).first

    /** Streams a download straight to a file (large guides must never be held in memory). */
    fun download(url: String, to: File) {
        var current = url
        for (hop in 0..5) {
            val c = URL(current).openConnection() as HttpURLConnection
            c.connectTimeout = 12_000; c.readTimeout = 30_000; c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "MyListsTV/0.1")
            try {
                val code = c.responseCode
                if (code in 300..399) { current = next(current, c.getHeaderField("Location")); continue }
                if (code !in 200..299) throw IllegalStateException("HTTP $code")
                val tmp = File(to.path + ".part")
                c.inputStream.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
                tmp.renameTo(to); return
            } finally { c.disconnect() }
        }
        throw IllegalStateException("Too many redirects")
    }

    /**
     * A download that asks first: [etag] (what the last copy came with) goes as If-None-Match, so a file that has not changed answers 304 and costs almost
     * nothing. A changed file is streamed to [to] (through a temporary file, so a failed download keeps the old copy). Returns the status (200 or 304) and the file's ETag.
     */
    fun fetchConditional(url: String, etag: String?, to: File): Pair<Int, String?> {
        var current = url
        for (hop in 0..5) {
            val c = URL(current).openConnection() as HttpURLConnection
            c.connectTimeout = 12_000; c.readTimeout = 30_000; c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "MyListsTV/0.1")
            if (!etag.isNullOrEmpty()) c.setRequestProperty("If-None-Match", etag)
            try {
                val code = c.responseCode
                if (code in 300..399 && code != 304) { current = next(current, c.getHeaderField("Location")); continue }
                if (code == 304) return 304 to etag
                if (code !in 200..299) throw IllegalStateException("HTTP $code")
                val tmp = File(to.path + ".part")
                c.inputStream.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
                to.delete(); tmp.renameTo(to)
                return 200 to c.getHeaderField("ETag")
            } finally { c.disconnect() }
        }
        throw IllegalStateException("Too many redirects")
    }

    /** Downloads raw bytes (images). */
    fun fetchBytes(url: String, connectMs: Int = 10_000, readMs: Int = 20_000): ByteArray {
        var current = url
        for (hop in 0..5) {
            val c = URL(current).openConnection() as HttpURLConnection
            c.connectTimeout = connectMs
            c.readTimeout = readMs
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "MyListsTV/0.1")
            try {
                val code = c.responseCode
                if (code in 300..399) { current = next(current, c.getHeaderField("Location")); continue }
                if (code !in 200..299) throw IllegalStateException("HTTP $code")
                return c.inputStream.use { readCapped(it, MAX_IMAGE) }
            } finally {
                c.disconnect()
            }
        }
        throw IllegalStateException("Too many redirects")
    }

    fun file(url: String): File? = dir?.let { File(it, sha1(url)) }

    fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    fun clear() { dir?.listFiles()?.forEach { it.delete() } }

    fun cacheBytes(): Long = dir?.listFiles()?.sumOf { it.length() } ?: 0L

}

/** A folder of cached files kept under [max] bytes: the oldest go first, down to three quarters. Checked at start and every [EVERY] files written, as a launcher runs for days. */
class DiskCache(private val dir: File, private val max: Long) {
    private val writes = java.util.concurrent.atomic.AtomicInteger()

    fun wrote() { if (writes.incrementAndGet() % EVERY == 0) prune() }

    fun prune() {
        val files = dir.listFiles() ?: return
        var total = files.sumOf { it.length() }
        if (total <= max) return
        for (f in files.sortedBy { it.lastModified() }) {
            total -= f.length(); f.delete()
            if (total <= max * 3 / 4) break
        }
    }

    companion object { const val EVERY = 50 }
}
