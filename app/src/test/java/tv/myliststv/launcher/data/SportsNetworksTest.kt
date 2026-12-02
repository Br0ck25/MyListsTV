package tv.myliststv.launcher.data

import org.junit.Assert.*
import org.junit.Test

class SportsNetworksTest {
    private fun ch(key: String, name: String) = LiveTv.Channel(key, 1, name, null, "", "http://x/$key", key)

    @Test fun channelsAreFoundByWholeWordsAndOtherChannelsAreLeftOut() {
        val found = SportsNetworks.find(listOf(ch("a", "US: NFL Network HD"), ch("b", "NFL RedZone"), ch("c", "NBA TV Canada"), ch("d", "NBA TV"), ch("e", "NFL Network Classic"), ch("f", "Ligue 1+"), ch("g", "News")))
        assertEquals(listOf("a"), found["nfl"]!!.map { it.key })
        assertEquals(listOf("b"), found["redzone"]!!.map { it.key })
        assertEquals("canada is its own network", listOf("d"), found["nbatv"]!!.map { it.key })
        assertEquals(listOf("c"), found["nbatvca"]!!.map { it.key })
        assertEquals(listOf("f"), found["ligue1"]!!.map { it.key })
        assertNull("a replay channel is not the channel", found["nfl"]!!.firstOrNull { it.key == "e" })
    }

    @Test fun theBetterPictureLeadsAndAPickLeadsOverIt() {
        val a = ch("hd", "NBA TV HD"); val b = ch("uhd", "NBA TV 4K"); val c = ch("sd", "NBA TV SD")
        val found = SportsNetworks.find(listOf(a, c, b))
        val tile = SportsNetworks.tiles(found, listOf(a, b, c).associateBy { it.key }, emptyMap()).first { it.network.id == "nbatv" }
        assertEquals("uhd", tile.lead!!.key); assertEquals(2, tile.others.size); assertFalse(tile.picked)
        val picked = SportsNetworks.tiles(found, listOf(a, b, c).associateBy { it.key }, mapOf("nbatv" to "sd")).first { it.network.id == "nbatv" }
        assertEquals("sd", picked.lead!!.key); assertTrue(picked.picked)
    }
}
