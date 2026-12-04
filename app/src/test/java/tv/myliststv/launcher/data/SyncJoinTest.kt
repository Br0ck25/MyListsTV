package tv.myliststv.launcher.data

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.myliststv.launcher.App

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = App::class)
class SyncJoinTest {
    private fun link(secret: String) = "https://mylistsaddon.com/i/$secret/tv/manifest.json"
    @After fun signOut() { Prefs.accountLink = "" }

    @Test fun onlyADifferentKnownPairingCountsAsNew() {
        assertFalse(SyncJoin.differs("", "b")); assertFalse(SyncJoin.differs("a", "")); assertFalse(SyncJoin.differs("a", "a"))
        assertTrue(SyncJoin.differs("a", "b"))
    }

    @Test fun signingInAgainWithANewPairingMakesTheBoxJoinTheAccountAgainOnce() {
        Prefs.accountLink = link("secretA")
        assertFalse("first sight of a part only remembers it", SyncJoin.repaired("setup"))
        assertFalse("same pairing", SyncJoin.repaired("setup"))
        Prefs.accountLink = ""            // signed out
        assertFalse(SyncJoin.repaired("setup"))
        Prefs.accountLink = link("secretB")
        assertTrue("a new pairing: forget the old marks", SyncJoin.repaired("setup"))
        assertFalse("and only once", SyncJoin.repaired("setup"))
    }

    @Test fun eachPartKeepsItsOwnCount() {
        Prefs.accountLink = link("secretA")
        SyncJoin.repaired("setup"); SyncJoin.repaired("library")
        Prefs.accountLink = link("secretB")
        assertTrue(SyncJoin.repaired("setup"))
        assertTrue("the library has not been told yet", SyncJoin.repaired("library"))
    }

    @Test fun returningToTheSamePairingIsNotNew() {
        Prefs.accountLink = link("secretA"); SyncJoin.repaired("shares")
        Prefs.accountLink = link("secretA")
        assertFalse(SyncJoin.repaired("shares"))
    }
}
