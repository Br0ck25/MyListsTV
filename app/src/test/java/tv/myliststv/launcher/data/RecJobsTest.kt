package tv.myliststv.launcher.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecJobsTest {
    private fun share(id: String, host: String = "nas.local", name: String = "Recordings", pw: String = "p", shown: Boolean = true, port: Int = 445) =
        SmbShare(id, "$name on $host", host, name, "me", pw, "", port, "tv", shown)

    // ---- shares on the account

    @Test fun theSameShareIsTheSameOnEveryBoxWhateverTheCaseOrId() {
        assertEquals(ShareSync.key(share("a")), ShareSync.key(share("b", host = "NAS.local", name = "RECORDINGS")))
        assertFalse(ShareSync.key(share("a")) == ShareSync.key(share("a", port = 4445)))
        assertEquals("nas.local:445/recordings/tv", ShareSync.key(share("a")))
        val top = SmbShare("t", "Top", "192.168.68.30", "server", "u", "p", "", 445, "", true)
        val movies = top.copy(id = "m", startPath = "media/Movies"); val shows = top.copy(id = "s", startPath = "/media/TV Shows/")
        assertEquals("192.168.68.30:445/server", ShareSync.key(top))
        assertEquals("two shares in one NAS share that open at different folders are different", 3, setOf(ShareSync.key(top), ShareSync.key(movies), ShareSync.key(shows)).size)
        assertEquals("a folder written with other slashes is the same share", ShareSync.key(shows), ShareSync.key(shows.copy(startPath = "media\\tv shows")))
    }

    @Test fun sharesGoUpWithTheirSignInAndComeBackAsTheSameShare() {
        val up = ShareSync.toJson(listOf(share("a", pw = "p@ss word")))
        assertEquals("p@ss word", up.getJSONObject(0).getString("password"))
        val back = ShareSync.fromJson(up, emptyList(), 7L).single()
        assertEquals(share("s70", pw = "p@ss word"), back)
    }

    @Test fun aShareTheBoxAlreadyHasKeepsItsIdAndItsShownSwitch() {
        val mine = listOf(share("local1", shown = false, pw = "old"))
        val got = ShareSync.fromJson(ShareSync.toJson(listOf(share("x", pw = "new"))), mine, 1L).single()
        assertEquals("local1", got.id); assertFalse(got.shown); assertEquals("new", got.password)
    }

    @Test fun rowsWithoutAHostOrAShareNameAreDropped() {
        val a = JSONArray().put(JSONObject().put("host", "").put("share", "x")).put(JSONObject().put("host", "h").put("share", "")).put(JSONObject().put("host", "h").put("share", "s").put("port", 0))
        val got = ShareSync.fromJson(a, emptyList(), 1L)
        assertEquals(1, got.size); assertEquals(445, got.single().port)
    }

    @Test fun theFirstJoinKeepsWhatOnlyThisBoxHasAndAfterThatTheAccountWins() {
        val remote = listOf(share("r1")); val onlyHere = share("h1", name = "Movies")
        assertEquals(listOf(share("r1"), onlyHere), ShareSync.merged(true, remote, listOf(share("zz"), onlyHere)))
        assertEquals(remote, ShareSync.merged(false, remote, listOf(onlyHere)))   // removed elsewhere, so removed here
    }

    // ---- a recording left for the TV

    private val rec = Rec("r1", "rec", "Clemson at Kentucky", "ESPN2", "https://img/p.png", source = "https://iptv/live/KEY/60.ts", userAgent = "UA", headers = mapOf("Referer" to "https://x"),
        target = "smb:local", startMs = 1_000L, stopMs = 9_000L, progStartMs = 2_000L, progStopMs = 8_000L)

    @Test fun aJobCarriesTheStreamAndTheTimesAndNamesTheShareNotItsPassword() {
        val j = RecJobs.jobJson(rec, "j1", "nas.local:445/recordings", "dev1", "Pixel")
        assertEquals("https://iptv/live/KEY/60.ts", j.getString("source")); assertEquals(1_000L, j.getLong("startMs")); assertEquals(9_000L, j.getLong("stopMs"))
        assertEquals("https://x", j.getJSONObject("headers").getString("Referer")); assertEquals("nas.local:445/recordings", j.getString("shareKey")); assertEquals("dev1", j.getString("deviceId"))
        assertFalse(j.toString().contains("smb:local"))
    }

    @Test fun theTvMakesTheSameRecordingOntoItsOwnCopyOfTheShare() {
        val r = RecJobs.recOf(RecJobs.jobJson(rec, "j1", "k", "dev1", "Pixel"), "tvShare")!!
        assertEquals("job-j1", r.id); assertEquals("rec", r.kind); assertEquals("smb:tvShare", r.target)
        assertEquals(rec.source, r.source); assertEquals("UA", r.userAgent); assertEquals(rec.headers, r.headers); assertEquals("ESPN2", r.sub)
        assertEquals(1_000L, r.startMs); assertEquals(9_000L, r.stopMs); assertEquals(2_000L, r.progStartMs); assertEquals(Rec.SCHEDULED, r.state)
    }

    @Test fun aJobCanOnlyRecordFromTheWebNeverCopyAFileOffTheBox() {
        fun job(src: String) = RecJobs.jobJson(rec, "j1", "k", "dev1", "Pixel").put("source", src)
        assertNotNull(RecJobs.recOf(job("http://iptv/live/1.ts"), "s"))
        for (bad in listOf("file:///data/data/tv.myliststv.launcher/shared_prefs/settings.xml", "content://x/y", "smb://nas/share/a.mkv", ""))
            assertNull(bad, RecJobs.recOf(job(bad), "s"))
    }

    @Test fun onlyWhatHappensToARecordingIsReported() {
        fun st(s: String) = RecJobs.stateOf(Rec("job-1", "rec", "t", state = s))
        assertEquals("RECORDING", st(Rec.RECORDING)); assertEquals("DONE", st(Rec.DONE)); assertEquals("FAILED", st(Rec.FAILED))
        assertNull(st(Rec.SCHEDULED))
    }

    @Test fun thePhonesOwnCopyIsSavedOnThePhoneAndKnowsItsJob() {
        val b = RecJobs.backupOf(rec, "j1")
        assertEquals("fb-j1", b.id); assertEquals(Rec.DEVICE, b.target); assertEquals(rec.source, b.source); assertEquals(1_000L, b.startMs); assertEquals(9_000L, b.stopMs)
        assertTrue(b.waiting)
    }

    @Test fun theStatusReadsInPlainWords() {
        fun s(state: String, by: String = "", err: String = "") = tv.myliststv.launcher.ui.RemoteRecordings.status(RecJobs.Sent("1", "t", 0, 0, state, by, err))
        assertEquals("Waiting for your TV to take it", s("PENDING"))
        assertEquals("Scheduled on Chromecast", s("SCHEDULED", "Chromecast")); assertEquals("Recording on your TV", s("RECORDING"))
        assertEquals("Failed: no space", s("FAILED", err = "no space")); assertEquals("Cancelled", s("CANCELLED"))
    }

    @Test fun onlyTvsThatReachTheShareAreOffered() {
        val o = org.json.JSONObject("""{"recorders":[{"id":"b","name":"Living room","keys":["nas:445/rec"]},{"id":"a","name":"Bedroom","keys":["nas:445/rec","x:445/y"]},{"id":"c","name":"Office","keys":["other:445/z"]},{"id":"","name":"No id","keys":["nas:445/rec"]}]}""")
        assertEquals(listOf("Bedroom", "Living room"), RecJobs.tvsFrom(o, "nas:445/rec").map { it.name })
        assertTrue(RecJobs.tvsFrom(null, "nas:445/rec").isEmpty())
    }

    @Test fun aJobNamesTheTvOnlyWhenOneWasChosen() {
        val rec = Rec("r1", "rec", "Game", "ABC", null, source = "http://x/s.m3u8", startMs = 1L, stopMs = 2L, state = Rec.SCHEDULED)
        assertFalse(RecJobs.jobJson(rec, "j1", "k", "dev1", "Pixel").has("forDevice"))
        assertEquals("tv9", RecJobs.jobJson(rec, "j1", "k", "dev1", "Pixel", "tv9").getString("forDevice"))
    }
}
