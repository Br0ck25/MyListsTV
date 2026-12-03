package tv.myliststv.launcher.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.myliststv.launcher.App

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = App::class)
class StremioTest {
    private val eps = listOf("tt1:1:1", "tt1:1:2", "tt1:1:3", "tt1:2:1", "tt1:2:2")

    @Test fun watchedTextRoundTripsAndNamesTheLastWatchedVideoAsAnchor() {
        val text = StremioBits.write(setOf("tt1:1:1", "tt1:1:3"), eps)
        assertTrue("anchor is the last watched video and its place + 1", text.startsWith("tt1:1:3:3:"))
        assertEquals(setOf("tt1:1:1", "tt1:1:3"), StremioBits.watchedIds(text, eps))
    }

    @Test fun aGrownListIsLinedUpByItsAnchor() {
        val text = StremioBits.write(setOf("tt1:1:1", "tt1:1:2"), eps)
        val grown = listOf("tt1:0:1") + eps   // a special put in front shifts every place by one
        assertEquals("the same episodes, not the same places", setOf("tt1:1:1", "tt1:1:2"), StremioBits.watchedIds(text, grown))
    }

    @Test fun anAnchorThatIsGoneMeansNothingCanBeSaid() {
        assertTrue(StremioBits.watchedIds(StremioBits.write(setOf("tt1:2:2"), eps), listOf("tt9:1:1")).isEmpty())
        assertTrue(StremioBits.watchedIds(null, eps).isEmpty()); assertTrue(StremioBits.watchedIds("garbage", eps).isEmpty())
    }

    @Test fun nothingWatchedStillWritesAReadableText() {
        val text = StremioBits.write(emptySet(), eps)
        assertTrue(StremioBits.watchedIds(text, eps).isEmpty())
    }

    @Test fun firstSyncJoinsTheTwoListsAndSendsWhatTheAccountLacks() {
        val m = StremioSync.merge(local = listOf("a", "b"), remote = listOf("b", "c"), last = null)
        assertEquals(setOf("a", "b", "c"), m.library.toSet()); assertEquals(setOf("a"), m.addRemote); assertTrue(m.removeRemote.isEmpty())
    }

    @Test fun afterwardsAddsAndRemovalsGoAcrossBothWays() {
        val last = setOf("a", "b", "c")
        // here: removed a, added d.  account: removed b, added e.
        val m = StremioSync.merge(local = listOf("d", "b", "c"), remote = listOf("a", "c", "e"), last = last)
        assertEquals(setOf("d", "c", "e"), m.library.toSet())
        assertEquals("what was added here goes to the account", setOf("d"), m.addRemote)
        assertEquals("a title taken off here is taken off there too", emptySet<String>(), m.removeRemote - "a")
        assertTrue("a" in m.removeRemote)
    }

    @Test fun aTitleTakenOffHereIsNotBroughtBackByTheAccount() {
        val m = StremioSync.merge(local = listOf("b"), remote = listOf("a", "b"), last = setOf("a", "b"))
        assertEquals(listOf("b"), m.library); assertEquals(setOf("a"), m.removeRemote)
    }

    @Test fun markingAnEpisodeKeepsTheOthersAndUnmarkingTakesOnlyThatOne() {
        val o = StremioSync.newItem("tt1", "series", "Show", null, false, 1_000_000L)
        StremioSync.markEpisodes(o, listOf("tt1:1:1", "tt1:1:2"), eps, true, 2_000_000L)
        StremioSync.markEpisodes(o, listOf("tt1:1:1"), eps, false, 3_000_000L)
        assertEquals(setOf("tt1:1:2"), StremioBits.watchedIds(o.getJSONObject("state").getString("watched"), eps))
    }

    @Test fun aMovieMarkedWatchedCountsAndUnmarkedGoesBackToNone() {
        val o = StremioSync.newItem("tt2", "movie", "Film", null, false, 1_000_000L)
        StremioSync.markMovie(o, true, 2_000_000L); assertEquals(1, o.getJSONObject("state").getInt("timesWatched"))
        StremioSync.markMovie(o, false, 3_000_000L); assertEquals(0, o.getJSONObject("state").getInt("timesWatched"))
    }

    @Test fun savedAndOnlyWatchedRecordsAreToldApart() {
        val saved = StremioSync.newItem("tt3", "movie", "A", null, true, 5L); val history = StremioSync.newItem("tt4", "movie", "B", null, false, 5L)
        assertFalse(saved.getBoolean("removed")); assertFalse(saved.getBoolean("temp"))
        assertTrue(history.getBoolean("removed")); assertTrue(history.getBoolean("temp"))
        StremioSync.setSaved(history, true, 6L); assertFalse(history.getBoolean("removed")); assertFalse(history.getBoolean("temp"))
        StremioSync.setSaved(history, false, 7L); assertTrue(history.getBoolean("removed")); assertFalse(history.getBoolean("temp"))
    }

    @Test fun whereTheAccountStoppedBecomesAContinueEntryOnlyWhenWorthResuming() {
        val o = StremioSync.newItem("tt5", "series", "Show", "https://p/x.jpg", false, 1_000_000L)
        StremioSync.setProgress(o, "tt5:2:3", 600_000L, 3_000_000L, 5_000_000L)
        val e = StremioSync.entryOf(o)!!
        assertEquals("tt5:2:3", e.videoId); assertEquals(2, e.season); assertEquals(3, e.episode); assertEquals(600_000L, e.positionMs)
        StremioSync.setProgress(o, "tt5:2:3", 2_900_000L, 3_000_000L, 6_000_000L)
        assertNull("almost finished is not resumed", StremioSync.entryOf(o))
        val gone = StremioSync.newItem("tt6", "movie", "F", null, true, 5L).also { it.put("removed", true).put("temp", false) }
        StremioSync.setProgress(gone, "tt6", 600_000L, 3_000_000L, 6_000_000L)
        assertNull("a title taken out of the library is not in Continue Watching", StremioSync.entryOf(gone))
    }

    @Test fun datesRoundTrip() { assertEquals(1_700_000_000_000L, StremioSync.msOf(StremioSync.isoOf(1_700_000_000_000L))); assertEquals(0L, StremioSync.msOf(null)) }
}
