package tv.myliststv.launcher.data

import android.content.Context
import android.os.Environment
import android.os.storage.StorageManager
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import java.io.File
import java.io.FileOutputStream
import java.util.EnumSet
import java.util.Locale

/**
 * The places a recording or a download can be saved: this device, each USB drive or SD card that is plugged in, and each network share the Files page knows.
 * A drive uses the app's own folder on it (no permission, no folder picker); a share gets a "MyListsTV" folder. Files from the share show on the Files page too.
 */
object RecStorage {
    class Choice(val id: String, val label: String, val dir: File? = null, val share: SmbShare? = null, val free: Long = 0L) {
        val isSmb get() = share != null
        val isDevice get() = id == Rec.DEVICE
    }

    /** Somewhere to write bytes, in order. [written] is what has been written so far. */
    interface Sink { val written: Long; fun write(b: ByteArray, off: Int, len: Int); fun close() }

    /** This device first, then each drive, then each share. */
    fun choices(c: Context): List<Choice> {
        val out = ArrayList<Choice>()
        val sm = c.getSystemService(StorageManager::class.java)
        val dirs = try { c.getExternalFilesDirs(null).toList() } catch (_: Exception) { emptyList() }
        dirs.forEachIndexed { i, base ->
            if (base == null) return@forEachIndexed
            val mounted = try { Environment.getExternalStorageState(base) == Environment.MEDIA_MOUNTED } catch (_: Exception) { i == 0 }
            if (!mounted) return@forEachIndexed
            val vol = try { sm?.getStorageVolume(base) } catch (_: Exception) { null }
            val primary = i == 0 || vol?.isPrimary == true
            if (primary) { if (out.none { it.isDevice }) out += Choice(Rec.DEVICE, "This device", base, free = base.usableSpace) }
            else out += Choice("usb:" + (vol?.uuid ?: base.absolutePath), (try { vol?.getDescription(c) } catch (_: Exception) { null }?.takeIf { it.isNotBlank() } ?: "USB drive"), base, free = base.usableSpace)
        }
        if (out.none { it.isDevice }) out.add(0, Choice(Rec.DEVICE, "This device", c.filesDir, free = c.filesDir.usableSpace))
        SmbShares.all().forEach { out += Choice("smb:" + it.id, "Share · " + it.label + " on " + it.host, share = it) }
        return out
    }

    /** The chosen place, or this device when it is not there any more (a drive taken out, a share removed). */
    fun resolve(c: Context, id: String): Choice { val all = choices(c); return all.firstOrNull { it.id == id } ?: all.first { it.isDevice } }

    /** Letters, digits and a few marks only: nothing a file system or a share would refuse. */
    fun safe(name: String): String = name.replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), " ").replace(Regex("\\s+"), " ").trim().trim('.').take(120).ifEmpty { "Untitled" }

    /** The folder inside the place, by what is saved ("Recordings", "Downloads/Movies", "Downloads/Shows/Name"). */
    fun folderFor(r: Rec): String = when {
        r.recordingLike -> ""
        r.metaType == "series" -> "Shows/" + safe(r.title)
        r.metaType == "movie" -> "Movies"
        else -> ""
    }

    /** The folder chosen for [r]'s place, then the sub-folder for what it is; no leading or trailing slash. */
    fun pathFor(r: Rec, placeId: String): String = listOf(clean(if (r.recordingLike) Recs.recFolder(placeId) else Recs.dlFolder(placeId)), folderFor(r)).filter { it.isNotEmpty() }.joinToString("/")

    /** A folder path typed or picked: slashes either way, no empty or unsafe parts. */
    fun clean(p: String): String = p.replace("\\", "/").split('/').map { it.trim() }.filter { it.isNotEmpty() && it != "." && it != ".." }.joinToString("/") { safe(it) }

    /** What the player is given for the saved file. */
    fun uriOf(c: Context, r: Rec): String {
        val ch = resolve(c, r.target)
        return if (ch.share != null) ch.share.uriFor(r.location) else "file://" + r.location
    }

    /** Is the file there to be played? */
    fun exists(c: Context, r: Rec): Boolean = r.location.isNotEmpty() && try {
        val ch = resolve(c, r.target)
        if (ch.share != null) ch.share.id == r.target.removePrefix("smb:") && SmbClients.share(ch.share).fileExists(dos(r.location)) else File(r.location).exists()
    } catch (_: Exception) { false }

    fun sizeOf(c: Context, r: Rec): Long = try {
        val ch = resolve(c, r.target)
        if (ch.share != null) SmbClients.open(ch.share, r.location).also { it.first.close() }.second else File(r.location).length()
    } catch (_: Exception) { 0L }

    fun delete(c: Context, r: Rec) {
        try {
            val ch = resolve(c, r.target)
            if (r.location.isEmpty()) return
            if (ch.share != null) { if (ch.share.id == r.target.removePrefix("smb:")) SmbClients.share(ch.share).rm(dos(r.location)) }
            else File(r.location).delete()
        } catch (_: Exception) { }
    }

    private fun dos(p: String) = p.trim('/').replace('/', '\\')

    private fun uniqueName(taken: (String) -> Boolean, base: String, ext: String): String {
        var n = "$base.$ext"; var i = 2
        while (taken(n)) { n = "$base ($i).$ext"; i++ }
        return n
    }

    /**
     * Opens the file for [r] in its place and sets [Rec.location]. With [append] (a recording or download that was cut off) the file it already has is carried on.
     * Throws when the place cannot be written to; the caller says why.
     */
    fun open(c: Context, r: Rec, ext: String, append: Boolean): Sink {
        val ch = resolve(c, r.target)
        val rel = pathFor(r, ch.id)
        val stem = fileStem(r)
        if (ch.share != null) {
            val d = SmbClients.share(ch.share)
            var acc = ""
            for (seg in rel.split('/')) { acc = if (acc.isEmpty()) seg else "$acc/$seg"; if (!d.folderExists(dos(acc))) d.mkdir(dos(acc)) }
            val keep = append && r.location.isNotEmpty()
            val name = if (keep) r.location.substringAfterLast('/') else uniqueName({ d.fileExists(dos("$rel/$it")) }, stem, ext)
            r.location = if (keep) r.location else "$rel/$name"
            return SmbSink(ch.share, r.location, keep)
        }
        val base = File(ch.dir ?: c.filesDir, rel).also { it.mkdirs() }
        val keep = append && r.location.isNotEmpty() && File(r.location).exists()
        val f = if (keep) File(r.location) else File(base, uniqueName({ File(base, it).exists() }, stem, ext))
        r.location = f.absolutePath
        return FileSink(f, keep)
    }

    /** "Channel - Show 2026-12-02 1900", "Show S01E02 - Title" or "Movie (2019)": what a person would call the file. */
    fun fileStem(r: Rec): String {
        if (r.recordingLike) {
            val at = java.text.SimpleDateFormat("yyyy-MM-dd HHmm", Locale.US).format(if (r.progStartMs > 0) r.progStartMs else r.startMs)
            return safe((if (r.sub.isNotEmpty()) r.sub + " - " else "") + r.title + " " + at)
        }
        return safe(if (r.sub.isNotEmpty() && r.metaType == "series") r.title + " " + r.sub else if (r.sub.isNotEmpty() && r.metaType == "movie") r.title + " (" + r.sub + ")" else r.title)
    }

    /** Writes to a file on this box or a drive, flushing every few seconds so a watch of a recording in progress stays close to live. */
    private class FileSink(f: File, append: Boolean) : Sink {
        private val out = FileOutputStream(f, append)
        private var lastFlush = System.currentTimeMillis()
        override var written = if (append) f.length() else 0L; private set
        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len); written += len
            val now = System.currentTimeMillis(); if (now - lastFlush > 3_000L) { out.flush(); lastFlush = now }
        }
        override fun close() { try { out.flush(); out.fd.sync() } catch (_: Exception) { }; try { out.close() } catch (_: Exception) { } }
    }

    /**
     * Writes to a file on a share. The bytes are gathered into half-megabyte writes (a round trip for every small piece would be slow), and when the share drops
     * the connection it is made again and the writing goes on from where it was.
     */
    private class SmbSink(private val share: SmbShare, private val path: String, append: Boolean) : Sink {
        private var file: com.hierynomus.smbj.share.File? = null
        private val buf = ByteArray(512 * 1024); private var n = 0
        private var pos = 0L
        private var lastFlush = System.currentTimeMillis()
        override val written get() = pos + n

        init {
            val f = open(if (append) SMB2CreateDisposition.FILE_OPEN_IF else SMB2CreateDisposition.FILE_OVERWRITE_IF)
            if (append) pos = f.fileInformation.standardInformation.endOfFile
            file = f
        }

        private fun open(how: SMB2CreateDisposition) = SmbClients.share(share).openFile(dos(path), EnumSet.of(AccessMask.GENERIC_READ, AccessMask.GENERIC_WRITE), null, SMB2ShareAccess.ALL, how, null)

        private fun flush() {
            if (n == 0) return
            var tries = 0
            while (true) {
                try { file!!.write(buf, pos, 0, n); pos += n; n = 0; lastFlush = System.currentTimeMillis(); return }
                catch (e: Exception) {
                    if (++tries > 3) throw java.io.IOException(e.message ?: "The share stopped answering", e)
                    try { file?.close() } catch (_: Exception) { }
                    SmbClients.forget(share)
                    Thread.sleep(1_000L * tries)
                    file = try { open(SMB2CreateDisposition.FILE_OPEN_IF) } catch (_: Exception) { file }
                }
            }
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            var o = off; var left = len
            while (left > 0) {
                val k = minOf(left, buf.size - n); System.arraycopy(b, o, buf, n, k); n += k; o += k; left -= k
                if (n == buf.size) flush()
            }
            if (System.currentTimeMillis() - lastFlush > 5_000L) flush()
        }

        override fun close() { try { flush() } catch (_: Exception) { }; try { file?.close() } catch (_: Exception) { } }
    }
}
