package tv.myliststv.launcher.data

import android.content.Context
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.myliststv.launcher.App

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = App::class)
class SettingsSyncTest {
    private fun sp(n: String) = App.instance.getSharedPreferences(n, Context.MODE_PRIVATE)
    @After fun clean() { listOf("settings", "player", "recs").forEach { sp(it).edit().clear().apply() } }

    @Test fun onlyTheSettingsThatWereSetAreSent() {
        assertEquals(0, SettingsSync.toJson().length())
        Prefs.accent = 3; Prefs.homeOrder = listOf("Continue Watching", "Streaming Services"); PlayerPrefs.subSize = 120
        val o = SettingsSync.toJson()
        assertEquals(3, o.getInt("accent")); assertEquals("Continue Watching\nStreaming Services", o.getString("homeOrder")); assertEquals(120, o.getInt("playerSubSize"))
        assertFalse(o.has("cardSize"))
    }

    @Test fun theAccountsValuesAreTakenForTheSettingsItHas() {
        val onlyHere = SettingsSync.apply(JSONObject().put("accent", 5).put("homeOrder", "A\nB").put("horizontalPosters", true).put("playerSubBg", "Box").put("recPost", 15))
        assertEquals(5, Prefs.accent); assertEquals(listOf("A", "B"), Prefs.homeOrder); assertTrue(Prefs.horizontalPosters); assertEquals("Box", PlayerPrefs.subBackground); assertEquals(15, Recs.postMin)
        assertFalse(onlyHere)
    }

    @Test fun aSettingTheAccountLacksIsKeptAndReportedSoItIsSent() {
        Prefs.cardSize = 2; Prefs.accent = 1
        val onlyHere = SettingsSync.apply(JSONObject().put("accent", 4))
        assertEquals(4, Prefs.accent); assertEquals("left as it was", 2, Prefs.cardSize)
        assertTrue(onlyHere)
    }

    @Test fun nothingAboutOneBoxOrASecretIsEverTaken() {
        Prefs.accountLink = "https://mylistsaddon.com/i/mine/tv/manifest.json"
        val before = sp("settings").all.toMap()
        SettingsSync.apply(JSONObject().put("accountLink", "https://evil/i/x/").put("backupCode", "stolen").put("maxRes", 480).put("navStyle", 2).put("lite", "On").put("appHidden", "x").put("setupDone", true).put("buttonMap", "x").put("updateChannel", "beta"))
        assertEquals("https://mylistsaddon.com/i/mine/tv/manifest.json", Prefs.accountLink)
        assertEquals(before.filterKeys { it != "accountLink" }, sp("settings").all.filterKeys { it != "accountLink" }.toMap())
        assertFalse(SettingsSync.items.any { it.key in setOf("accountLink", "backupCode", "maxRes", "navStyle", "lite", "buttonMap", "iconPack", "appOrder", "appNames", "updateChannel", "setupDone", "homeCustom") })
    }

    @Test fun aValueOfTheWrongKindIsIgnored() {
        Prefs.accent = 2
        SettingsSync.apply(JSONObject().put("accent", "blue").put("autoPick", 1).put("homeOrder", 7))
        assertEquals(2, Prefs.accent); assertTrue(Prefs.autoPick); assertEquals(emptyList<String>(), Prefs.homeOrder)
    }

    @Test fun everyNameIsOneTheServerKnows() {
        val server = java.io.File("../../addon-repo/src/api/84_tv-setup-routes.js").takeIf { it.exists() }?.readText() ?: return   // checked where both repos sit side by side
        SettingsSync.items.forEach { assertTrue("${it.wire} is not on the server's list", server.contains("\"${it.wire}\"")) }
    }

    @Test fun joiningKeepsWhatThisBoxHasAndTakesTheRestFromTheAccount() {
        Prefs.homeOrder = listOf("Continue Watching", "Collections"); Prefs.homeHiddenAddons = listOf("https://a/x")
        val onlyHere = SettingsSync.apply(JSONObject().put("homeOrder", "A\nB").put("homeHiddenAddons", "").put("accent", 4).put("homeHidden", "Row"), keepMine = true)
        assertEquals(listOf("Continue Watching", "Collections"), Prefs.homeOrder); assertEquals(listOf("https://a/x"), Prefs.homeHiddenAddons)
        assertEquals("a setting this box lacks comes from the account", 4, Prefs.accent); assertEquals(listOf("Row"), Prefs.homeHidden)
        assertTrue("what differed has to be sent up", onlyHere)
    }
}
