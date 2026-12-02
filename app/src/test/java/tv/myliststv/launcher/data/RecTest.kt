package tv.myliststv.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecTest {
    @Test fun aMasterPlaylistGivesItsBiggestVariant() {
        val p = Hls.parse("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=800000\nlow/index.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1280x720\nhigh/index.m3u8\n", "https://h.example/live/master.m3u8")
        assertEquals("https://h.example/live/high/index.m3u8", Hls.best(p)?.url)
        assertTrue(p.segs.isEmpty())
    }

    @Test fun aMediaPlaylistGivesItsPiecesInOrderWithTheirNumbers() {
        val p = Hls.parse("#EXTM3U\n#EXT-X-TARGETDURATION:8\n#EXT-X-MEDIA-SEQUENCE:40\n#EXTINF:6,\nseg40.ts\n#EXTINF:6,\n/abs/seg41.ts\n#EXTINF:6,\nhttps://cdn.example/seg42.ts\n", "https://h.example/live/index.m3u8")
        assertEquals(listOf("https://h.example/live/seg40.ts", "https://h.example/abs/seg41.ts", "https://cdn.example/seg42.ts"), p.segs.map { it.url })
        assertEquals(listOf(40L, 41L, 42L), p.segs.map { it.seq })
        assertEquals(8, p.targetSec); assertFalse(p.ended)
    }

    @Test fun anEndedPlaylistAndALockedPieceAreRecognised() {
        val p = Hls.parse("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\",IV=0x000102030405060708090a0b0c0d0e0f\n#EXTINF:4,\na.ts\n#EXT-X-ENDLIST\n", "https://h.example/v/index.m3u8")
        assertTrue(p.ended)
        assertEquals("https://h.example/v/key.bin", p.segs.single().keyUrl)
        assertEquals(16, p.segs.single().iv?.size); assertEquals(15, p.segs.single().iv!![15].toInt())
    }

    @Test fun namesAreSafeForAnyFileSystemAndShare() {
        assertEquals("AC DC Live", RecStorage.safe("AC/DC: Live?"))
        assertEquals("Untitled", RecStorage.safe("..."))
    }

    @Test fun filesAreNamedLikeAPersonWouldName() {
        assertEquals("Show S01E02 - Pilot", RecStorage.fileStem(Rec("1", "dl", "Show", "S01E02 - Pilot", metaType = "series")))
        assertEquals("Movie (2019)", RecStorage.fileStem(Rec("2", "dl", "Movie", "2019", metaType = "movie")))
        assertTrue(RecStorage.fileStem(Rec("3", "rec", "Game", "ESPN", progStartMs = 1_700_000_000_000L)).startsWith("ESPN - Game 2023-11-"))
        assertEquals("", RecStorage.folderFor(Rec("3", "rec", "x")))
        assertEquals("Shows/Show", RecStorage.folderFor(Rec("1", "dl", "Show", metaType = "series")))
    }

    @Test fun aRecordKeepsEverythingThroughItsJson() {
        val r = Rec("r1", "rec", "Game", "ESPN", "p.png", "tt1", "movie", "v1", "s1", "http://x/y.ts", "UA", mapOf("A" to "b"), "smb:s1", "a/b.ts", 10, 20, 11, 19, Rec.SCHEDULED, 5, 6, "e", 7)
        val b = Rec.from(r.json())
        assertNotNull(b)
        assertEquals(r.json().toString(), b!!.json().toString())
        assertEquals(mapOf("A" to "b"), b.headers)
        assertEquals("s1", b.seriesId)
        assertTrue(b.waiting); assertFalse(b.live)
    }

    @Test fun aShowIsMatchedByItsTitleWithoutMarksOrPunctuation() {
        assertEquals(RecRules.key("The Office"), RecRules.key("the office (2005) [HD]"))
        assertEquals(RecRules.key("Law & Order: SVU"), RecRules.key("Law & Order SVU (S5E2)"))
        assertFalse(RecRules.key("The Office") == RecRules.key("The Office UK"))
    }

    @Test fun aGameIsPlacedByTheClockWhateverItsSavedStateSays() {
        val now = 10_000_000_000L; val h = 3_600_000L
        fun g(state: GameState, start: Long, time: Boolean = true) = SportsGame("i", "l", "L", start, time, state, null, null, "t", "", emptyList(), null, null)
        assertEquals(SportsRows.Stage.UPCOMING, SportsRows.stage(g(GameState.UPCOMING, now + h), now))
        assertEquals(SportsRows.Stage.STARTED, SportsRows.stage(g(GameState.UPCOMING, now - h), now))
        assertEquals(SportsRows.Stage.STALE, SportsRows.stage(g(GameState.UPCOMING, now - 5 * h), now))
        assertEquals(SportsRows.Stage.STALE, SportsRows.stage(g(GameState.OTHER, now - h), now))
        assertEquals(SportsRows.Stage.LIVE, SportsRows.stage(g(GameState.LIVE, now - h), now))
        assertEquals(SportsRows.Stage.FINAL, SportsRows.stage(g(GameState.FINAL, now - 9 * h), now))
    }
}
