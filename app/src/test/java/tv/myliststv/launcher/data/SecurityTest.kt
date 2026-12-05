package tv.myliststv.launcher.data

import tv.myliststv.launcher.*

import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.myliststv.launcher.App
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = App::class)
class SecurityTest {
    private val soft: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    @After fun reset() { Secure.keyProvider = { null }; Secure.forgetFileKey() }

    @Test fun wrappedValuesAreNotReadableAndComeBack() {
        Secure.keyProvider = { soft }
        val w = Secure.wrap("https://addon.example/realdebrid=SECRETKEY/manifest.json")
        assertTrue(w.startsWith("enc1:")); assertFalse(w.contains("SECRETKEY"))
        assertEquals("https://addon.example/realdebrid=SECRETKEY/manifest.json", Secure.unwrap(w))
        assertNotEquals("each wrap uses a fresh iv", w, Secure.wrap("https://addon.example/realdebrid=SECRETKEY/manifest.json"))
    }

    @Test fun plainOldValuesStillReadAndALostKeyIsReportedNotCrashed() {
        Secure.keyProvider = { soft }
        assertEquals("plain", Secure.unwrap("plain"))
        val w = Secure.wrap("secret")
        Secure.keyProvider = { KeyGenerator.getInstance("AES").apply { init(256) }.generateKey() }
        assertNull("a different key cannot open it", Secure.unwrap(w))
        Secure.keyProvider = { null }
        assertNull("no key at all", Secure.unwrap(w))
    }

    @Test fun aBoxWithoutAWorkingKeystoreKeepsValuesPlainSoNothingIsLost() {
        Secure.keyProvider = { null }
        assertEquals("keep-me", Secure.wrap("keep-me"))
        assertEquals("", Secure.wrap(""))
    }

    @Test fun storesWrapTheirSecretsOnDisk() {
        Secure.keyProvider = { soft }
        val ctx = ApplicationProvider.getApplicationContext<App>()
        AddonStore.init(ctx)
        AddonStore.add("https://addon.example/key=ABC123SECRET/manifest.json")
        Prefs.backupCode = "ABCD-EFGH-JKLM-NPQR"
        fun raw(file: String, key: String) = ctx.getSharedPreferences(file, 0).getString(key, "")!!
        for ((f, k, secret) in listOf(Triple("addons", "list", "ABC123SECRET"), Triple("settings", "backupCode", "ABCD-EFGH"))) {
            assertTrue("$f is wrapped", raw(f, k).startsWith("enc1:")); assertFalse("$f hides the secret", raw(f, k).contains(secret))
        }
        assertTrue(AddonStore.saved().any { it.url.contains("ABC123SECRET") })
        assertEquals("ABCD-EFGH-JKLM-NPQR", Prefs.backupCode)
        SmbShares.save(SmbShare("s1", "NAS", "192.168.1.9", "media", "me", "SHAREPW77"))
        Prefs.accountLink = "https://mylistsaddon.com/i/LINKSECRET42/tv/manifest.json"   // last: once signed in, a change is sent to the account
        for ((f, k, secret) in listOf(Triple("smbshares", "list", "SHAREPW77"), Triple("settings", "accountLink", "LINKSECRET42")))
            assertFalse("$f hides the secret", raw(f, k).contains(secret))
        assertEquals("SHAREPW77", SmbShares.all().single().password)
        assertTrue(Prefs.accountLink.contains("LINKSECRET42"))
    }

    @Test fun readingASecretAgainDoesNotGoBackToTheKeystore() {
        var lookups = 0
        Secure.keyProvider = { lookups++; soft }
        SmbShares.init(ApplicationProvider.getApplicationContext<App>())
        SmbShares.save(SmbShare("s1", "NAS", "192.168.1.9", "media", "me", "SHAREPW77"))
        Prefs.accountLink = "https://mylistsaddon.com/i/ONE/tv/manifest.json"
        lookups = 0
        repeat(5) { assertTrue(Prefs.accountLink.contains("ONE")); assertEquals("SHAREPW77", SmbShares.all().single().password) }
        assertEquals("the Keystore is slow on a cheap box: once is enough", 0, lookups)
        Prefs.accountLink = "https://mylistsaddon.com/i/TWO/tv/manifest.json"
        assertTrue("a new value is read, not the remembered one", Prefs.accountLink.contains("TWO"))
    }

    @Test fun anotherAppCanOpenATitleButOnlyPlayWhatWasAlreadyBeingWatched() {
        WatchStore.init(ApplicationProvider.getApplicationContext<App>())
        WatchStore.save(WatchStore.Entry("tt1", "series", "Show", null, null, "tt1:1:2", 1, 2, null, 600_000, 1_200_000, 1L))
        assertEquals("tt1:1:2", WatchStore.playable("tt1", "tt1:1:2"))
        assertNull("not in this box's history", WatchStore.playable("tt9", "tt9"))
        assertNull("another episode of a watched show", WatchStore.playable("tt1", "tt1:5:5"))
        assertNull(WatchStore.playable("tt1", null))
    }

    @Test fun nothingIsWrittenToTheSystemLogInAPublishedBuild() {
        val bad = java.io.File("src/main/java/tv/myliststv/launcher").walkTopDown().filter { it.extension == "kt" && it.name != "Logs.kt" }
            .flatMap { f -> f.readLines().mapIndexedNotNull { i, l -> if (Regex("""\bLog\.[dviwe]\(|android\.util\.Log\b""").containsMatchIn(l)) "${f.name}:${i + 1}" else null } }.toList()
        assertEquals("use Logs.d, which writes only in a debug build", emptyList<String>(), bad)
    }

    @Test fun anAddonListWhoseKeyIsGoneIsLeftAloneUntilItIsRestored() {
        Secure.keyProvider = { soft }
        val ctx = ApplicationProvider.getApplicationContext<App>()
        AddonStore.init(ctx); AddonStore.add("https://addon.example/key=KEEPME/manifest.json")
        fun raw() = ctx.getSharedPreferences("addons", 0).getString("list", "")!!
        val before = raw(); assertFalse(AddonStore.locked())
        Secure.keyProvider = { KeyGenerator.getInstance("AES").apply { init(256) }.generateKey() }   // the Keystore lost its key
        assertTrue(AddonStore.locked())
        AddonStore.add("https://other.example/manifest.json"); AddonStore.remove(AddonStore.DEFAULT_URL)
        assertEquals("nothing overwrites the locked list", before, raw())
        AddonStore.restore(listOf(AddonStore.Saved("https://addon.example/key=KEEPME/manifest.json", true)))
        assertFalse("a backup or the account brings it back", AddonStore.locked())
        assertTrue(AddonStore.saved().any { it.url.contains("KEEPME") })
    }

    @Test fun aRestoredBackupSetsOnlyWhatABackupCarriesAndKeepsNumberTypes() {
        val sp = ApplicationProvider.getApplicationContext<App>().getSharedPreferences("settings", 0)
        sp.edit().putLong("someStamp", 5L).putFloat("someScale", 1.5f).apply()
        Prefs.import(org.json.JSONObject().put("accountLink", "https://evil.example/i/X/tv/manifest.json").put("backupCode", "X").put("setupDone", false)
            .put("someStamp", 7).put("someScale", 1.25).put("bigNumber", 9_000_000_000L).put("bad key!", "x").put("showCw", false))
        assertEquals("a backup never signs the box in somewhere", "", Prefs.accountLink)
        assertFalse(sp.contains("backupCode")); assertFalse(sp.contains("setupDone")); assertFalse(sp.contains("bad key!"))
        assertEquals(7L, sp.getLong("someStamp", 0)); assertEquals(1.25f, sp.getFloat("someScale", 0f))
        assertEquals(9_000_000_000L, sp.getLong("bigNumber", 0)); assertFalse(sp.getBoolean("showCw", true))
    }

    @Test fun signInTokensForTrackingAndNuvioAreWrappedOnDisk() {
        Secure.keyProvider = { soft }
        val ctx = ApplicationProvider.getApplicationContext<App>()
        Tracking::class.java.getDeclaredMethod("save", Tracking.Service::class.java, String::class.java, String::class.java, Long::class.javaPrimitiveType, String::class.java)
            .apply { isAccessible = true }.invoke(Tracking, Tracking.Service.TRAKT, "ACCESSTOK9", "REFRESHTOK9", 0L, "me")
        NuvioApi::class.java.getDeclaredMethod("saveAuth", org.json.JSONObject::class.java).apply { isAccessible = true }.invoke(NuvioApi, org.json.JSONObject().put("token", "NUVIOTOK9"))
        for ((file, secret) in listOf("tracking" to "ACCESSTOK9", "tracking" to "REFRESHTOK9", "nuvio" to "NUVIOTOK9")) {
            val all = ctx.getSharedPreferences(file, 0).all.values.joinToString()
            assertTrue("$file has something saved", all.isNotEmpty()); assertFalse("$file hides $secret", all.contains(secret))
        }
        assertTrue(Tracking.connected(Tracking.Service.TRAKT))
    }

    @Test fun recordingLinksAreWrappedOnDiskAndComeBack() {
        Secure.keyProvider = { soft }
        val ctx = ApplicationProvider.getApplicationContext<App>()
        Recs.init(ctx)
        Recs.add(Rec("r1", "rec", "News at six", source = "http://iptv.example/live/USER1/PASS1/7.ts", headers = mapOf("Authorization" to "Bearer TOKEN1")))
        Recs.flush()
        val raw = ctx.getSharedPreferences("recs", 0).getString("list", "")!!
        assertFalse(raw.contains("PASS1")); assertFalse(raw.contains("TOKEN1"))
        assertTrue("the rest stays readable", raw.contains("News at six"))
        Recs.init(ctx)
        assertEquals("http://iptv.example/live/USER1/PASS1/7.ts", Recs.find("r1")?.source)
        assertEquals(mapOf("Authorization" to "Bearer TOKEN1"), Recs.find("r1")?.headers)
    }

    @Test fun anOlderPlainRecordingListIsWrappedOnTheNextStart() {
        val ctx = ApplicationProvider.getApplicationContext<App>()
        ctx.getSharedPreferences("recs", 0).edit().putString("list", """[{"id":"r2","kind":"dl","title":"Film","source":"https://cdn.example/d/OLDKEY9/film.mkv","headers":{},"state":"DONE"}]""").commit()
        Secure.keyProvider = { soft }
        Recs.init(ctx)
        assertFalse(ctx.getSharedPreferences("recs", 0).getString("list", "")!!.contains("OLDKEY9"))
        assertEquals("https://cdn.example/d/OLDKEY9/film.mkv", Recs.find("r2")?.source)
    }

    @Test fun liveTvLinksAreWrappedOnDiskAndABackupStillOpensOnAnotherBox() {
        Secure.keyProvider = { soft }
        val ctx = ApplicationProvider.getApplicationContext<App>()
        val pl = "http://iptv.example/get.php?username=U&password=PW9&type=m3u_plus"
        val epg = "http://iptv.example/xmltv.php?username=U&password=PW9"
        Prefs.livePlaylists = """[{"name":"Xtream","url":"$pl"}]"""; Prefs.liveEpgs = """["$epg"]"""
        fun raw(k: String) = ctx.getSharedPreferences("settings", 0).getString(k, "")!!
        for (k in listOf("livePlaylists", "liveEpgs")) { assertTrue("$k is wrapped", raw(k).startsWith("enc1:")); assertFalse(raw(k).contains("PW9")) }
        assertEquals(listOf(pl), LiveTv.playlists().map { it.url }); assertEquals(listOf(epg), LiveTv.epgs())
        // A backup is encrypted with the recovery code and must open on a box with a different Keystore key.
        val backup = Prefs.export()
        assertTrue(backup.getString("livePlaylists").contains("PW9"))
        val other = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        Secure.keyProvider = { other }
        Prefs.import(backup)
        assertFalse(raw("livePlaylists").contains("PW9"))
        assertEquals(listOf(pl), LiveTv.playlists().map { it.url })
    }

    @Test fun aBigFileIsEncryptedAndReadsBackAsAStream() {
        Secure.keyProvider = { soft }
        val f = java.io.File.createTempFile("playlist", ".m3u")
        val text = "#EXTM3U\n#EXTINF:-1,News\nhttp://iptv.example/USER1/PASS1/7.ts\n".repeat(2000)
        Secure.writeFile(f) { it.write(text.toByteArray()) }
        assertFalse("the login is not on disk", String(f.readBytes(), Charsets.ISO_8859_1).contains("PASS1"))
        assertEquals(text, Secure.readFile(f)!!.use { String(it.readBytes()) })
        val plain = java.io.File.createTempFile("old", ".m3u").apply { writeText("#EXTM3U\n") }
        assertNull("an older plain copy is not one of ours", Secure.readFile(plain))
    }

    @Test fun aFileWhoseKeyIsGoneIsReportedSoItCanBeFetchedAgain() {
        Secure.keyProvider = { soft }
        val f = java.io.File.createTempFile("playlist", ".m3u")
        Secure.writeFile(f) { it.write("secret".toByteArray()) }
        Secure.forgetFileKey()   // the Keystore lost its key: the file key cannot be opened and a new one is made
        Secure.keyProvider = { KeyGenerator.getInstance("AES").apply { init(256) }.generateKey() }
        assertThrows(java.io.IOException::class.java) { Secure.readFile(f) }
    }

    @Test fun downloadedPlaylistsKeepTheLoginOffTheDiskAndOlderCopiesAreEncrypted() {
        Secure.keyProvider = { soft }
        val f = java.io.File.createTempFile("playlist", ".m3u").apply { writeText("#EXTM3U\n#EXTINF:-1,News\nhttp://iptv.example/USER1/PASS1/7.ts\n") }
        assertEquals("News", M3u.parse(LiveTv.readPlaylist(f)!!).single().name)
        assertFalse("rewritten encrypted", String(f.readBytes(), Charsets.ISO_8859_1).contains("PASS1"))
        assertEquals("News", M3u.parse(LiveTv.readPlaylist(f)!!).single().name)
    }

    @Test fun olderPlainLiveTvLinksAreWrappedOnTheNextStart() {
        val ctx = ApplicationProvider.getApplicationContext<App>()
        ctx.getSharedPreferences("settings", 0).edit().putString("liveEpgs", """["http://g.example/xmltv.php?password=OLDPW"]""").commit()
        Secure.keyProvider = { soft }
        Prefs.init(ctx)
        assertFalse(ctx.getSharedPreferences("settings", 0).getString("liveEpgs", "")!!.contains("OLDPW"))
        assertEquals(listOf("http://g.example/xmltv.php?password=OLDPW"), LiveTv.epgs())
    }

    @Test fun anOlderPlainAddonListIsWrappedOnTheNextStart() {
        val ctx = ApplicationProvider.getApplicationContext<App>()
        Secure.keyProvider = { null }
        ctx.getSharedPreferences("addons", 0).edit().putString("list", """[{"url":"https://old.example/manifest.json","on":true}]""").commit()
        Secure.keyProvider = { soft }
        AddonStore.init(ctx)
        assertTrue(ctx.getSharedPreferences("addons", 0).getString("list", "")!!.startsWith("enc1:"))
        assertEquals("https://old.example/manifest.json", AddonStore.saved().single().url)
    }

    @Test fun aWrappedListWhoseKeyIsGoneFallsBackToTheDefaultAddon() {
        val ctx = ApplicationProvider.getApplicationContext<App>()
        Secure.keyProvider = { soft }
        AddonStore.init(ctx); AddonStore.add("https://x.example/manifest.json")
        Secure.keyProvider = { null }
        assertEquals(listOf(AddonStore.DEFAULT_URL), AddonStore.saved().map { it.url })
    }

    @Test fun pairingParsesTheCodeAndThePollAnswer() {
        val s = Pairing.parseStart("""{"ok":true,"deviceCode":"d-1","userCode":"ABC-123","verificationUrl":"x"}""")!!
        assertEquals("ABC-123", s.userCode); assertEquals("mylistsaddon.com/link?code=ABC-123", Pairing.linkUrl(s))
        assertNull(Pairing.parseStart("""{"ok":false}"""))
        assertNull("still waiting", Pairing.parsePoll("""{"ok":true,"status":"pending"}"""))
        assertEquals("https://mylistsaddon.com/alex/tv/manifest.json", Pairing.parsePoll("""{"ok":true,"status":"authenticated","manifestUrl":"https://mylistsaddon.com/alex/tv/manifest.json"}"""))
        assertEquals("alex", Pairing.userOf("https://mylistsaddon.com/alex/tv/manifest.json"))
    }

    @Test fun signingInSwapsTheDefaultAddonForTheOwnersLinkAndSigningOutPutsItBack() {
        val ctx = ApplicationProvider.getApplicationContext<App>()
        Secure.keyProvider = { null }
        AddonStore.init(ctx); AddonStore.reset(); Prefs.accountLink = ""
        AddonStore.add("https://stream.example/manifest.json")
        Pairing.signIn("https://mylistsaddon.com/alex/tv/manifest.json")
        var urls = AddonStore.saved().map { it.url }
        assertFalse(urls.contains(AddonStore.DEFAULT_URL)); assertTrue(urls.contains("https://mylistsaddon.com/alex/tv/manifest.json")); assertTrue(urls.contains("https://stream.example/manifest.json"))
        Pairing.signOut()
        urls = AddonStore.saved().map { it.url }
        assertTrue(urls.contains(AddonStore.DEFAULT_URL)); assertFalse(urls.any { it.contains("/alex/") }); assertTrue(urls.contains("https://stream.example/manifest.json"))
        assertEquals("", Prefs.accountLink)
    }

    @Test fun skipTimesComeFromIntroDbForSeriesEpisodesOnly() {
        assertEquals("https://api.introdb.app/segments?imdb_id=tt0944947&season=1&episode=2", Segments.url("tt0944947:1:2"))
        assertNull("a movie has no episode", Segments.url("tt0133093")); assertNull(Segments.url("live"))
        val segs = Segments.parse("""{"intro":{"start_ms":6000,"end_ms":105000},"recap":null,"outro":{"start_ms":3252000,"end_ms":3320000}}""")
        assertEquals(listOf("intro", "credits"), segs.map { it.kind })
        assertNull(Segments.at(segs, 3000)); assertEquals("intro", Segments.at(segs, 6000)!!.kind)
        assertEquals("intro", Segments.at(segs, 103_000)!!.kind); assertNull("not in the last second", Segments.at(segs, 104_500))
        assertEquals("credits", Segments.at(segs, 3_300_000)!!.kind)
        assertTrue(Segments.parse("""{"intro":{"start_ms":null,"end_ms":null}}""").isEmpty())
        assertEquals("a null start means the very beginning", 0L, Segments.parse("""{"intro":{"end_ms":40000}}""").single().startMs)
    }
}
