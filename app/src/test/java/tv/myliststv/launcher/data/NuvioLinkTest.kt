package tv.myliststv.launcher.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NuvioLinkTest {
    @Test fun threeWayTakesTheChangedSide() {
        val synced = mapOf("a" to "1", "b" to "1")
        val r = ThreeWay.resolve(synced, remote = mapOf("a" to "2", "b" to "1"), local = mapOf("a" to "1", "b" to "9"))
        assertEquals(mapOf("a" to "2"), r.local); assertEquals(mapOf("b" to "9"), r.remote); assertEquals(mapOf("a" to "2", "b" to "9"), r.next)
    }

    @Test fun threeWayAccountWinsWhenBothChanged() {
        val r = ThreeWay.resolve(mapOf("a" to "1"), mapOf("a" to "2"), mapOf("a" to "3"))
        assertEquals(mapOf("a" to "2"), r.local); assertTrue(r.remote.isEmpty())
    }

    @Test fun firstJoinTakesTheAccountsAndSendsWhatItLacks() {
        val r = ThreeWay.resolve(null, mapOf("a" to "2"), mapOf("a" to "1", "b" to "5"))
        assertEquals(mapOf("a" to "2"), r.local); assertEquals(mapOf("b" to "5"), r.remote)
    }

    private val catalogs = mapOf("cinemeta|movie|top" to "Popular · Movies", "cinemeta|series|top" to "Popular · Series")
    private val cols = mapOf("c1" to "Genres")

    @Test fun rowsAreMatchedToThisBoxsTitles() {
        val s = JSONObject("""{"items":[{"addon_id":"cinemeta","type":"series","catalog_id":"top","enabled":false,"order":1},{"is_collection":true,"collection_id":"c1","enabled":true,"order":0},{"addon_id":"gone","type":"movie","catalog_id":"x","order":2}]}""")
        val rows = NuvioLink.rowsOf(s)
        assertEquals(listOf("Genres", "Popular · Series", null), rows.map { NuvioLink.titleOf(it, catalogs, cols) })
    }

    @Test fun reorderFillsTheCatalogPlacesAndKeepsTheOthers() {
        val known = setOf("A", "B", "C")
        assertEquals(listOf("Your Apps", "C", "A", "Continue Watching", "B"), NuvioLink.reorder(listOf("Your Apps", "A", "B", "Continue Watching", "C"), listOf("C", "A", "B"), known))
        assertEquals(listOf("X", "B", "A"), NuvioLink.reorder(listOf("X", "A"), listOf("B", "A"), known))
    }

    @Test fun itemsKeepWhatTheAccountHadAndAppendWhatThisBoxCannotShow() {
        val remote = NuvioLink.rowsOf(JSONObject("""{"items":[{"addon_id":"cinemeta","type":"movie","catalog_id":"top","enabled":true,"order":0,"custom_title":"Mine"},{"addon_id":"gone","type":"movie","catalog_id":"x","enabled":true,"order":1}]}"""))
        val items: JSONArray = NuvioLink.homeItems(listOf("Popular · Series", "Popular · Movies"), setOf("Popular · Series"), catalogs, cols, remote)
        assertEquals(3, items.length())
        assertEquals("series", items.getJSONObject(0).getString("type")); assertEquals(false, items.getJSONObject(0).getBoolean("enabled")); assertEquals(0, items.getJSONObject(0).getInt("order"))
        assertEquals("Mine", items.getJSONObject(1).getString("custom_title")); assertEquals(1, items.getJSONObject(1).getInt("order"))
        assertEquals("gone", items.getJSONObject(2).getString("addon_id")); assertEquals(2, items.getJSONObject(2).getInt("order"))
    }

    @Test fun aNuvioCollectionIsReadByItsAddonSources() {
        val c = JSONObject("""{"id":"c1","title":"T","folders":[{"id":"f","title":"F","sources":[{"provider":"addon","addonId":"cinemeta","type":"movie","catalogId":"top"},{"provider":"tmdb","title":"x"}]}]}""")
        val r = NuvioLink.readable(c) { _, _, _ -> "Popular" }
        val src = r.getJSONArray("folders").getJSONObject(0).getJSONArray("catalogSources")
        assertEquals(1, src.length()); assertEquals("Popular", src.getJSONObject(0).getString("name"))
    }

    @Test fun settingsAreEncodedTheWayNuviosAppsStoreThem() {
        assertEquals("""{"type":"boolean","value":true}""", NuvioLink.encodeSetting('b', "true").toString())
        assertEquals(3, NuvioLink.encodeSetting('n', "3").getInt("value"))
        assertEquals("en", NuvioLink.encodeSetting('s', "en").getString("value"))
    }
}
