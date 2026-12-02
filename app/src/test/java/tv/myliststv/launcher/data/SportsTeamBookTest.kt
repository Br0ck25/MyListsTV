package tv.myliststv.launcher.data

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.myliststv.launcher.App

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = App::class)
class SportsTeamBookTest {
    private val book get() = SportsTeamBook.load(ApplicationProvider.getApplicationContext())

    @Test fun theBigLeaguesHaveTheirWholeTeamLists() {
        val b = book
        assertEquals(32, b["football/nfl"]?.size); assertEquals(30, b["basketball/nba"]?.size); assertEquals(30, b["baseball/mlb"]?.size)
        assertEquals(32, b["hockey/nhl"]?.size); assertEquals(20, b["soccer/eng.1"]?.size)
    }

    @Test fun idsAndNamesAreTheOnesTheFeedUsesInGames() {
        val nfl = book["football/nfl"].orEmpty()
        assertEquals("Panthers", nfl.first { it.id == "29" }.name); assertEquals("Buccaneers", nfl.first { it.id == "27" }.name)
        assertTrue(nfl.all { !it.logo.isNullOrEmpty() && it.name.isNotBlank() })
    }

    @Test fun everyLeagueInTheBookIsAListedLeague() {
        val listed = SportsLeagues.espn.map { it.key }.toSet()
        assertTrue(book.keys.all { it in listed })
    }

    @Test fun collegeTeamsAreInEveryCollegeSportWithColourAndPlace() {
        val b = book
        for (k in listOf("football/college-football", "basketball/mens-college-basketball", "basketball/womens-college-basketball", "baseball/college-baseball", "baseball/college-softball", "volleyball/womens-college-volleyball"))
            assertTrue("$k has Kentucky", b[k].orEmpty().any { it.name == "Kentucky" && it.place == "Kentucky" })
        val uk = b["basketball/womens-college-basketball"]!!.first { it.name == "Kentucky" }
        assertTrue("the colour is opaque", uk.color != 0 && (uk.color ushr 24) == 0xFF)
        assertTrue(b.values.sumOf { it.size } > 4000)
    }
}
