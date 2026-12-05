package tv.myliststv.launcher.data

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.myliststv.launcher.App
import java.io.File
import java.net.ServerSocket
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = App::class)
class HttpTest {
    @Test fun aRedirectFromHttpsDownToHttpIsRefused() {
        assertEquals("https://b.example/y", Http.next("https://a.example/x", "https://b.example/y"))
        assertEquals("http to https is fine", "https://a.example/y", Http.next("http://a.example/x", "https://a.example/y"))
        assertEquals("a relative place keeps the scheme", "https://a.example/z", Http.next("https://a.example/x/y", "/z"))
        assertThrows(java.io.IOException::class.java) { Http.next("https://a.example/x", "http://a.example/x") }
    }

    @Test fun anAnswerTooBigForTheBoxIsRefusedNotReadIntoMemory() {
        assertEquals(10, Http.readCapped(ByteArray(10).inputStream(), 10).size)
        assertThrows(java.io.IOException::class.java) { Http.readCapped(ByteArray(11).inputStream(), 10) }
        val big = ByteArray(9 * 1024 * 1024) { 'a'.code.toByte() }
        val s = ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!s.isClosed) try { s.accept().use { c ->
                val path = c.getInputStream().bufferedReader().readLine().split(' ')[1]
                val b = if (path == "/big") big else "{}".toByteArray()
                c.getOutputStream().apply { write("HTTP/1.1 200 OK\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(b); flush() }
            } } catch (_: Exception) {}
        }
        try {
            val base = "http://127.0.0.1:${s.localPort}"
            assertEquals("{}", Http.fetchBlocking("$base/small", 5_000, 5_000))
            assertThrows("a catalog over 8 MB", java.io.IOException::class.java) { Http.fetchBlocking("$base/big", 5_000, 5_000) }
            assertEquals("a picture may be bigger", big.size, Http.fetchBytes("$base/big").size)
        } finally { s.close() }
    }

    @Test fun aServerThatDripsItsAnswerCannotHoldAThreadForever() {
        val s = ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            try { s.accept().use { c ->
                c.getInputStream().bufferedReader().readLine()
                val o = c.getOutputStream(); o.write("HTTP/1.1 200 OK\r\nContent-Length: 100000\r\n\r\n".toByteArray()); o.flush()
                repeat(100) { o.write('a'.code); o.flush(); Thread.sleep(200) }   // each byte well inside the read timeout
            } } catch (_: Exception) {}
        }
        val t0 = System.currentTimeMillis()
        try { assertThrows(java.io.IOException::class.java) { Http.fetchBlocking("http://127.0.0.1:${s.localPort}/", 1_000, 1_000) } } finally { s.close() }
        assertTrue("gave up at its overall limit (4 s), not after 20 s of dripping", System.currentTimeMillis() - t0 < 8_000)
    }

    @Test fun aNewSignInWaitStopsTheOldOneAndCancelStopsIt() {
        val s = Pairing.Start("dev", "USER")
        Pairing.poll(s) { _, _ -> }; val first = Pairing.waiting!!
        Pairing.poll(s) { _, _ -> }; val second = Pairing.waiting!!
        assertTrue("the older wait is stopped", first.off); assertFalse(second.off)
        Pairing.cancel(); assertTrue(second.off); assertNull(Pairing.waiting)
    }

    @Test fun aCacheKeepsItselfSmallWhileTheAppRuns() {
        val d = File(App.instance.cacheDir, "trimtest").apply { deleteRecursively(); mkdirs() }
        val c = DiskCache(d, 1000)
        repeat(DiskCache.EVERY - 1) { i -> File(d, "f$i").apply { writeBytes(ByteArray(100)); setLastModified(1_000_000L + i * 1000) }; c.wrote() }
        assertTrue("not checked on every write", d.listFiles()!!.sumOf { it.length() } > 1000)
        File(d, "last").writeBytes(ByteArray(100)); c.wrote()
        assertTrue("trimmed to three quarters", d.listFiles()!!.sumOf { it.length() } <= 750)
        assertTrue("the newest stays", File(d, "last").exists()); assertFalse("the oldest goes", File(d, "f0").exists())
    }

    @Test fun anAddonLinkThatIsNotEncryptedIsCalledOut() {
        assertNull(AddonStore.plainWarning("https://a.example/manifest.json"))
        assertTrue(AddonStore.plainWarning("http://a.example/key=1/manifest.json")!!.contains("not encrypted"))
    }
}
