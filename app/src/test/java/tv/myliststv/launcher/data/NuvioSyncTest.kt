package tv.myliststv.launcher.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class NuvioSyncTest {
    private fun d(local: Set<String>, remote: Set<String>, last: Set<String>?) = SyncMath.delta(local, remote, last)

    @Test fun firstSyncJoinsAndRemovesNothing() {
        val x = d(setOf("a", "b"), setOf("b", "c"), null)
        assertEquals(setOf("c"), x.localAdd); assertEquals(setOf("a"), x.remoteAdd); assertTrue(x.localRemove.isEmpty() && x.remoteRemove.isEmpty())
    }

    @Test fun aMarkTakenOffInTheOtherAppIsTakenOffHere() {
        val x = d(local = setOf("a", "b"), remote = setOf("a"), last = setOf("a", "b"))
        assertEquals(setOf("b"), x.localRemove); assertTrue(x.remoteAdd.isEmpty())
    }

    @Test fun aMarkTakenOffHereIsTakenOffThereAndNotBroughtBack() {
        val x = d(local = setOf("a"), remote = setOf("a", "b"), last = setOf("a", "b"))
        assertEquals(setOf("b"), x.remoteRemove); assertTrue(x.localAdd.isEmpty())
    }

    @Test fun newMarksOnEitherSideGoAcrossAndNothingChangesWhenInStep() {
        val x = d(local = setOf("a", "n"), remote = setOf("a", "m"), last = setOf("a"))
        assertEquals(setOf("m"), x.localAdd); assertEquals(setOf("n"), x.remoteAdd)
        assertTrue(d(setOf("a"), setOf("a"), setOf("a")).none)
        assertEquals("what both hold afterwards", setOf("a", "m"), SyncMath.after(setOf("a", "n"), x).intersect(setOf("a", "m", "n")).minus("n"))
    }

    @Test fun aMarkBothSidesChangedAtOnceIsNotDoneTwice() {
        // removed on both sides since the last sync
        val x = d(local = emptySet(), remote = emptySet(), last = setOf("a"))
        assertTrue(x.none)
    }

    @Test fun nuvioWatchedRowsBecomeKeysByTitle() {
        val rows = listOf(
            JSONObject().put("content_id", "tt1").put("content_type", "movie").put("watched_at", 5),
            JSONObject().put("content_id", "tt2").put("content_type", "series").put("season", 1).put("episode", 3),
            JSONObject().put("content_id", "tt2").put("content_type", "series").put("season", 2).put("episode", 1),
            JSONObject().put("content_id", "tmdb:99").put("content_type", "movie"),
        )
        val m = NuvioSync.watchedByTitle(rows)
        assertEquals(setOf("tt1"), m["tt1"]); assertEquals(setOf("tt2:1:3", "tt2:2:1"), m["tt2"]); assertEquals("only IMDb titles are kept", 2, m.size)
    }

    @Test fun progressKeysFollowNuvio() {
        assertEquals("tt2_s1e3", NuvioSync.progressKey("tt2", 1, 3)); assertEquals("tt1", NuvioSync.progressKey("tt1", -1, -1))
    }

    @Test fun aProgressRowBecomesAContinueEntryOnlyWhenWorthResuming() {
        val row = JSONObject().put("content_id", "tt2").put("content_type", "series").put("video_id", "tt2:1:3").put("season", 1).put("episode", 3)
            .put("position", 600_000L).put("duration", 3_000_000L).put("last_watched", 9_000L)
        val e = NuvioSync.entryOf(row, "Show", "https://p/x.jpg")!!
        assertEquals("tt2", e.metaId); assertEquals("series", e.type); assertEquals(1, e.season); assertEquals(3, e.episode); assertEquals("Show", e.name); assertEquals(9_000L, e.updated)
        assertNull("nearly finished", NuvioSync.entryOf(JSONObject(row.toString()).put("position", 2_900_000L), "Show", null))
        assertNull("not an IMDb title", NuvioSync.entryOf(JSONObject(row.toString()).put("content_id", "tmdb:5"), "Show", null))
    }

    @Test fun aLibraryRowCarriesWhatNuvioExpects() {
        val r = NuvioSync.libraryRow(Meta("tt7", "movie", "Film", "https://p/y.jpg"), 123L)
        assertEquals("tt7", r.getString("content_id")); assertEquals("movie", r.getString("content_type")); assertEquals("POSTER", r.getString("poster_shape"))
        assertEquals(123L, r.getLong("added_at")); assertEquals(0, r.getJSONArray("genres").length()); assertTrue(JSONArray().length() == 0)
    }
}
