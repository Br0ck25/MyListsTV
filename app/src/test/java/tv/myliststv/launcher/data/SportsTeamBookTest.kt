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
}
