package tv.myliststv.launcher.data

import org.junit.Assert.*
import org.junit.Test

/** Score Delay, channel regions and groups, the extras of a game summary, a roster, and finding a game in an addon's list. */
class SportsMoreTest {
    private val now = 1_800_000_000_000L
    private fun game(id: String, state: GameState, a: Int, h: Int, status: String = "Q1") =
        SportsGame(id, "football/nfl", "NFL", now - 600_000, true, state, SportsTeam("1", "Homes", "HOM", null, 0, h.toString()), SportsTeam("2", "Aways", "AWY", null, 0, a.toString()), "t", status)
    private fun ch(name: String, group: String = "") = LiveTv.Channel(name, 1, name, null, group, "http://x/$name", name)

    @Test fun scoreDelayShowsTheOldScoreUntilTheDelayHasPassed() {
        SportsDelay.apply(emptyList(), 0, now)
        val first = SportsDelay.apply(listOf(game("g", GameState.LIVE, 0, 0)), 30_000, now)
        assertEquals("0", first[0].home!!.score)
        val held = SportsDelay.apply(listOf(game("g", GameState.LIVE, 0, 7)), 30_000, now + 10_000)
        assertEquals("a goal 10 seconds ago is not shown yet", "0", held[0].home!!.score)
        val shown = SportsDelay.apply(listOf(game("g", GameState.LIVE, 0, 7)), 30_000, now + 41_000)
        assertEquals("7", shown[0].home!!.score)
        assertEquals("off shows everything at once", "9", SportsDelay.apply(listOf(game("g", GameState.LIVE, 0, 9)), 0, now + 32_000)[0].home!!.score)
    }

    @Test fun aChannelSaysWhereItIsFrom() {
        assertEquals("UK", SportsRegions.code(ch("UK: Sky Sports Main Event")))
        assertEquals("lang:es", SportsRegions.code(ch("ES | ESPN Deportes")))
        assertEquals("UK", SportsRegions.code(ch("Sky Sports [UK]")))
        assertNull(SportsRegions.code(ch("ESPN")))
        assertTrue(SportsRegions.includes(ch("US: ESPN"), SportsRegions.ENGLISH)); assertFalse(SportsRegions.includes(ch("ES: ESPN"), SportsRegions.ENGLISH))
        assertTrue(SportsRegions.rank(ch("ESPN", "My Sports"), setOf("my sports"), "") > SportsRegions.rank(ch("UK: Sky"), emptySet(), "UK"))
    }

    @Test fun aSummaryGivesStatsLeadersAndInfo() {
        val json = """{"boxscore":{"teams":[{"homeAway":"away","team":{"id":"2"},"statistics":[{"name":"totalYards","label":"Total Yards","displayValue":"214"},{"name":"turnovers","label":"Turnovers","displayValue":"2"},{"name":"rushingYards","label":"Rush","displayValue":"80"},{"name":"netPassingYards","label":"Pass","displayValue":"134"}]},
          {"homeAway":"home","team":{"id":"1"},"statistics":[{"name":"totalYards","label":"Total Yards","displayValue":"331"},{"name":"turnovers","label":"Turnovers","displayValue":"1"},{"name":"rushingYards","label":"Rush","displayValue":"120"},{"name":"netPassingYards","label":"Pass","displayValue":"211"}]}]},
          "leaders":[{"team":{"id":"1"},"leaders":[{"displayName":"Passing Yards","shortDisplayName":"PASS","leaders":[{"displayValue":"22/31, 236 YDS","athlete":{"displayName":"A. Quarterback"}}]}]}],
          "gameInfo":{"venue":{"address":{"city":"Tampa","state":"FL"}},"weather":{"temperature":78,"displayValue":"Sunny"},"attendance":65000},
          "predictor":{"homeTeam":{"gameProjection":"61.5"},"awayTeam":{"gameProjection":"38.5"}}}"""
        val e = SportsExtras.parse(org.json.JSONObject(json), "football")
        assertEquals("TOTAL YARDS", e.stats[0].label); assertEquals(214.0, e.stats[0].awayValue!!, 0.0); assertEquals("331", e.stats[0].home)
        assertEquals("A. Quarterback", e.performers.single().name)
        assertEquals("Tampa, FL", e.city); assertEquals(78, e.tempF); assertEquals(65000, e.attendance); assertEquals(61.5, e.homeWin!!, 0.0)
        assertEquals(24.0 * 60 + 12, SportsExtras.num("24:12")!!, 0.0)
    }

    @Test fun aRosterIsReadFlatOrByGroup() {
        val grouped = """{"athletes":[{"position":"offense","items":[{"displayName":"A. Back","jersey":"12","position":{"abbreviation":"QB"},"age":27,"displayHeight":"6' 2\""}]},{"position":"defense","items":[{"displayName":"B. End","jersey":"99","position":{"abbreviation":"DE"}}]}]}"""
        val r = SportsEspn.parseRoster(grouped)
        assertEquals(listOf("Offense", "Defense"), r.map { it.group }); assertEquals("QB", r[0].position); assertEquals(27, r[0].age)
        val flat = SportsEspn.parseRoster("""{"athletes":[{"displayName":"C. Guard","jersey":"3","position":{"abbreviation":"G","displayName":"Guard"}}]}""")
        assertEquals("Guard", flat.single().group)
    }

    @Test fun aListingNamesAGameWhenBothTeamsAreInIt() {
        val g = game("g", GameState.LIVE, 0, 0).copy(home = SportsTeam("1", "Kentucky Wildcats", "UK", null, 0, null), away = SportsTeam("2", "Clemson Tigers", "CLEM", null, 0, null))
        assertTrue(SportsAddonSource.matches(g, "NCAAB: Clemson vs Kentucky 7:00 PM"))
        assertTrue(SportsAddonSource.matches(g, "Wildcats at Tigers"))
        assertFalse("one team is not the game", SportsAddonSource.matches(g, "Kentucky vs Louisville"))
    }

    @Test fun aListingIsMatchedSideBySide() {
        fun t(id: String, n: String) = SportsTeam(id, n, "", null, 0, null)
        val east = game("g", GameState.LIVE, 0, 0).copy(home = t("1", "Ball State"), away = t("2", "E Michigan"))
        assertFalse("Michigan State is not Eastern Michigan", SportsAddonSource.matches(east, "Michigan State vs Drake"))
        assertTrue(SportsAddonSource.matches(east, "Eastern Michigan vs Ball State"))
        val pens = game("g", GameState.LIVE, 0, 0).copy(home = t("3", "West Florida"), away = t("4", "Pensacola Chrs"))
        assertTrue("a short name is a short form", SportsAddonSource.matches(pens, "Pensacola Christian vs West Florida"))
        val mon = game("g", GameState.LIVE, 0, 0).copy(home = t("5", "Lehigh"), away = t("6", "Monmouth"))
        assertTrue(SportsAddonSource.matches(mon, "LIVE: Monmouth vs Lehigh Dec 05 2:00PM ET"))
        val mich = game("g", GameState.LIVE, 0, 0).copy(home = t("7", "Michigan"), away = t("8", "Drake"))
        assertFalse("Michigan is not Michigan State", SportsAddonSource.matches(mich, "Michigan State vs Drake"))
    }
}
