package tv.myliststv.launcher.data

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.net.Socket

class RecEngineTest {
    private lateinit var server: ServerSocket
    private val movie = ByteArray(300_000) { (it * 7).toByte() }
    private val pieces = List(3) { i -> ByteArray(5_000) { (i + 1).toByte() } }
    private val out = ByteArrayOutputStream()
    private val sink = object : RecStorage.Sink {
        override val written get() = out.size().toLong()
        override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len) }
        override fun close() { }
    }
    private fun url(p: String) = "http://127.0.0.1:${server.localPort}$p"
    private val crlf = "\r\n"

    /** A small web server: the movie (with ranges), an HLS movie, and a live stream that goes on for a while. */
    private fun serve(c: Socket) {
        try {
            val inp = c.getInputStream().bufferedReader()
            val first = inp.readLine() ?: return
            val path = first.split(" ")[1]
            var range: Int? = null
            while (true) {
                val l = inp.readLine() ?: break
                if (l.isEmpty()) break
                if (l.startsWith("Range:", true)) range = l.substringAfter("bytes=").removeSuffix("-").trim().toIntOrNull()
            }
            val o = c.getOutputStream()
            fun send(code: Int, type: String, body: ByteArray) {
                o.write(("HTTP/1.1 $code X${crlf}Content-Type: $type${crlf}Content-Length: ${body.size}${crlf}Connection: close$crlf$crlf").toByteArray()); o.write(body); o.flush()
            }
            val r = range
            when {
                path == "/movie.mkv" -> if (r != null) send(206, "video/x-matroska", movie.copyOfRange(r, movie.size)) else send(200, "video/x-matroska", movie)
                path == "/vod.m3u8" -> {
                    val text = "#EXTM3U\n#EXT-X-TARGETDURATION:2\n" + pieces.indices.joinToString("") { n -> "#EXTINF:2,\nseg" + n + ".ts\n" } + "#EXT-X-ENDLIST\n"
                    send(200, "application/vnd.apple.mpegurl", text.toByteArray())
                }
                path.startsWith("/seg") -> send(200, "video/mp2t", pieces[path.removePrefix("/seg").removeSuffix(".ts").toInt()])
                path == "/live.ts" -> {
                    o.write(("HTTP/1.1 200 X${crlf}Content-Type: video/mp2t${crlf}Connection: close$crlf$crlf").toByteArray())
                    for (i in 0 until 200) { o.write(ByteArray(1000) { 9 }); o.flush(); Thread.sleep(20) }
                }
                else -> send(404, "text/plain", ByteArray(0))
            }
        } catch (e: Exception) {
        } finally { try { c.close() } catch (e: Exception) { } }
    }

    @Before fun up() {
        server = ServerSocket(0, 20, java.net.InetAddress.getByName("127.0.0.1"))
        Thread { try { while (true) { val c = server.accept(); Thread { serve(c) }.start() } } catch (e: Exception) { } }.start()
    }

    @After fun down() { server.close() }

    private fun rec(path: String, kind: String) = Rec("t", kind, "x", source = url(path))

    @Test fun aDownloadIsSavedWhole() {
        assertNull(RecEngine.run(rec("/movie.mkv", "dl"), sink, 0, Long.MAX_VALUE, { false }) { _, _ -> })
        assertArrayEquals(movie, out.toByteArray())
    }

    @Test fun aDownloadCarriesOnFromWhatItHas() {
        out.write(movie, 0, 100_000)
        assertNull(RecEngine.run(rec("/movie.mkv", "dl"), sink, 100_000, Long.MAX_VALUE, { false }) { _, _ -> })
        assertArrayEquals(movie, out.toByteArray())
    }

    @Test fun anHlsMovieIsJoinedPieceByPiece() {
        assertNull(RecEngine.run(rec("/vod.m3u8", "dl"), sink, 0, Long.MAX_VALUE, { false }) { _, _ -> })
        assertArrayEquals(pieces.reduce { a, b -> a + b }, out.toByteArray())
    }

    @Test fun aLiveRecordingStopsAtItsEndTime() {
        val t0 = System.currentTimeMillis()
        assertNull(RecEngine.run(rec("/live.ts", "rec"), sink, 0, t0 + 600, { false }) { _, _ -> })
        assertTrue("stopped on time", System.currentTimeMillis() - t0 < 3_000)
        assertTrue("something was written", out.size() in 1_000..199_000)
    }

    @Test fun aStoppedRecordingEndsAtOnce() {
        var stop = false
        Thread { Thread.sleep(300); stop = true }.start()
        val t0 = System.currentTimeMillis()
        RecEngine.run(rec("/live.ts", "rec"), sink, 0, t0 + 60_000, { stop }) { _, _ -> }
        assertTrue(System.currentTimeMillis() - t0 < 3_000)
    }

    @Test fun aMissingLinkSaysWhy() {
        val e = RecEngine.run(rec("/nothing", "dl"), sink, 0, Long.MAX_VALUE, { false }) { _, _ -> }
        assertEquals(true, e?.contains("404"))
    }
}
