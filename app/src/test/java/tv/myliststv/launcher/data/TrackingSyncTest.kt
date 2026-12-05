package tv.myliststv.launcher.data

import org.junit.Assert.*
import org.junit.Test

class TrackingSyncTest {
    @Test fun firstJoinKeepsBothSides() {
        val p = TrackingSync.plan(null, setOf("tt1", "tt2"), setOf("tt2", "tt3"))
        assertEquals(setOf("tt3"), p.addRemote); assertEquals(setOf("tt1"), p.addLocal)
        assertTrue(p.removeRemote.isEmpty() && p.removeLocal.isEmpty())
    }
    @Test fun aTitleTakenOffHereIsTakenOffThere() {
        val p = TrackingSync.plan(setOf("tt1", "tt2"), setOf("tt1", "tt2"), setOf("tt1"))
        assertEquals(setOf("tt2"), p.removeRemote); assertTrue(p.addLocal.isEmpty())
    }
    @Test fun aTitleTakenOffThereIsTakenOffHere() {
        val p = TrackingSync.plan(setOf("tt1", "tt2"), setOf("tt1"), setOf("tt1", "tt2"))
        assertEquals(setOf("tt2"), p.removeLocal); assertTrue(p.addRemote.isEmpty())
    }
    @Test fun newOnBothSidesJoin() {
        val p = TrackingSync.plan(setOf("tt1"), setOf("tt1", "tt5"), setOf("tt1", "tt6"))
        assertEquals(setOf("tt6"), p.addRemote); assertEquals(setOf("tt5"), p.addLocal)
    }
    @Test fun episodeBodyNamesSeasonAndEpisode() {
        val b = TrackingSync.watchedBody("tt9", "series", 2, 5).toString()
        assertTrue(b.contains("\"imdb\":\"tt9\"") && b.contains("\"number\":2") && b.contains("\"number\":5"))
        assertFalse(TrackingSync.watchedBody("tt9", "series", -1, -1).toString().contains("seasons"))
        assertTrue(TrackingSync.watchedBody("tt9", "movie", -1, -1).has("movies"))
    }
    @Test fun scrobbleCarriesPercent() {
        val e = WatchStore.Entry("tt9", "series", "S", null, null, "tt9:1:2", 1, 2, null, 30_000_000L, 60_000_000L, 0L)
        val o = TrackingSync.scrobbleBody(e)
        assertEquals(50.0, o.getDouble("progress"), 0.01); assertEquals(2, o.getJSONObject("episode").getInt("number"))
    }
}
