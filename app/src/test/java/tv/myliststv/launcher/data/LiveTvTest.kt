package tv.myliststv.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveTvTest {
    @Test fun m3uReadsChannelsWithTheirTags() {
        val text = """
            #EXTM3U
            #EXTINF:-1 tvg-id="bbc1" tvg-name="BBC One" tvg-logo="http://x/bbc.png" tvg-chno="101" group-title="UK",BBC One HD
            #EXTVLCOPT:http-user-agent=VLC/3
            http://host/live/1.ts
            #EXTINF:-1 group-title="News",Plain Channel
            http://host/live/2.m3u8
        """.trimIndent()
        val c = M3u.parse(text)
        assertEquals(2, c.size)
        assertEquals("BBC One HD", c[0].name); assertEquals(101, c[0].number); assertEquals("UK", c[0].group)
        assertEquals("bbc1", c[0].epgId); assertEquals("http://x/bbc.png", c[0].logo); assertEquals("VLC/3", c[0].userAgent)
        assertEquals(2, c[1].number); assertEquals("News", c[1].group); assertNull(c[1].logo); assertNull(c[1].userAgent)
    }

    @Test fun xmltvTimeReadsTheZone() {
        val utc = Xmltv.time("20241201120000 +0000")
        assertEquals(utc - 3600_000L, Xmltv.time("20241201120000 +0100"))
        assertEquals(utc, Xmltv.time("20241201120000"))
        assertEquals(0L, Xmltv.time("garbage"))
    }
}
