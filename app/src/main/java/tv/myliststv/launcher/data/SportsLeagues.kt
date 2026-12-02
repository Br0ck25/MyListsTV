package tv.myliststv.launcher.data

/**
 * The sports leagues the page offers from the feed's ESPN files, in groups. [key] is the ESPN id (the feed names its file from it, see
 * [SportsData.fileName]); every one here was checked against the feed's espn folder. Other keys the page uses: "db:<id>" for the football
 * extras the feed lists in its index, and [WRESTLING] for the wrestling and boxing file.
 */
class SportsLeague(val key: String, val name: String, val group: String)

object SportsLeagues {
    const val WRESTLING = "w:all"
    const val DB = "db:"

    val espn: List<SportsLeague> = listOf(
        SportsLeague("football/nfl", "NFL", "American Football"), SportsLeague("football/college-football", "College football", "American Football"),
        SportsLeague("football/cfl", "CFL", "American Football"), SportsLeague("football/ufl", "UFL", "American Football"),
        SportsLeague("basketball/nba", "NBA", "Basketball"), SportsLeague("basketball/wnba", "WNBA", "Basketball"),
        SportsLeague("basketball/mens-college-basketball", "Men's college basketball", "Basketball"), SportsLeague("basketball/womens-college-basketball", "Women's college basketball", "Basketball"),
        SportsLeague("basketball/nbl", "NBL (Australia)", "Basketball"),
        SportsLeague("baseball/mlb", "MLB", "Baseball"), SportsLeague("baseball/college-baseball", "College baseball", "Baseball"),
        SportsLeague("hockey/nhl", "NHL", "Hockey"), SportsLeague("hockey/mens-college-hockey", "Men's college hockey", "Hockey"),
        SportsLeague("soccer/usa.1", "MLS", "Football"), SportsLeague("soccer/usa.nwsl", "NWSL", "Football"),
        SportsLeague("soccer/eng.1", "Premier League", "Football"), SportsLeague("soccer/eng.2", "Championship", "Football"),
        SportsLeague("soccer/eng.fa", "FA Cup", "Football"), SportsLeague("soccer/eng.league_cup", "EFL Cup", "Football"),
        SportsLeague("soccer/esp.1", "La Liga", "Football"), SportsLeague("soccer/ita.1", "Serie A", "Football"),
        SportsLeague("soccer/ger.1", "Bundesliga", "Football"), SportsLeague("soccer/fra.1", "Ligue 1", "Football"),
        SportsLeague("soccer/por.1", "Primeira Liga", "Football"), SportsLeague("soccer/ned.1", "Eredivisie", "Football"),
        SportsLeague("soccer/sco.1", "Scottish Premiership", "Football"), SportsLeague("soccer/mex.1", "Liga MX", "Football"),
        SportsLeague("soccer/bra.1", "Brasileirão", "Football"), SportsLeague("soccer/arg.1", "Argentine Liga", "Football"),
        SportsLeague("soccer/uefa.champions", "Champions League", "Football"), SportsLeague("soccer/uefa.europa", "Europa League", "Football"),
        SportsLeague("soccer/uefa.europa.conf", "Conference League", "Football"), SportsLeague("soccer/uefa.nations", "UEFA Nations League", "Football"),
        SportsLeague("soccer/concacaf.champions", "CONCACAF Champions Cup", "Football"), SportsLeague("soccer/conmebol.libertadores", "Copa Libertadores", "Football"),
        SportsLeague("soccer/fifa.world", "World Cup", "Football"),
        SportsLeague("racing/f1", "Formula 1", "Racing"), SportsLeague("racing/nascar-premier", "NASCAR Cup", "Racing"), SportsLeague("racing/irl", "IndyCar", "Racing"),
        SportsLeague("golf/pga", "PGA Tour", "Golf"), SportsLeague("golf/lpga", "LPGA", "Golf"), SportsLeague("golf/liv", "LIV Golf", "Golf"), SportsLeague("golf/eur", "DP World Tour", "Golf"),
        SportsLeague("tennis/atp", "ATP", "Tennis"), SportsLeague("tennis/wta", "WTA", "Tennis"),
        SportsLeague("mma/ufc", "UFC", "Fighting"), SportsLeague("mma/pfl", "PFL", "Fighting"),
        SportsLeague("baseball/college-softball", "College softball", "Baseball"),
        SportsLeague("hockey/womens-college-hockey", "Women's college hockey", "Hockey"),
        SportsLeague("soccer/usa.ncaa.m.1", "Men's college soccer", "Football"), SportsLeague("soccer/usa.ncaa.w.1", "Women's college soccer", "Football"),
        SportsLeague("soccer/eng.3", "League One", "Football"), SportsLeague("soccer/esp.2", "La Liga 2", "Football"), SportsLeague("soccer/ita.2", "Serie B", "Football"),
        SportsLeague("soccer/ger.2", "2. Bundesliga", "Football"), SportsLeague("soccer/fra.2", "Ligue 2", "Football"),
        SportsLeague("volleyball/mens-college-volleyball", "Men's college volleyball", "Other"), SportsLeague("volleyball/womens-college-volleyball", "Women's college volleyball", "Other"),
        SportsLeague("lacrosse/mens-college-lacrosse", "Men's college lacrosse", "Other"), SportsLeague("lacrosse/womens-college-lacrosse", "Women's college lacrosse", "Other"),
        SportsLeague("field-hockey/womens-college-field-hockey", "Women's college field hockey", "Other"),
        SportsLeague("australian-football/afl", "AFL", "Other"), SportsLeague("lacrosse/nll", "NLL", "Other"), SportsLeague("lacrosse/pll", "PLL", "Other"),
    )

    /** The sports in the order the Follow page lists them. */
    private val SPORT_ORDER = listOf("American Football", "Basketball", "Baseball", "Hockey", "Football", "Racing", "Golf", "Tennis", "Fighting", "Other")
    val groups: List<String> = espn.map { it.group }.distinct().sortedBy { SPORT_ORDER.indexOf(it).let { i -> if (i < 0) 99 else i } }

    /** A small picture for a sport, in the chips and lists. */
    fun glyph(sport: String): String = when (sport) {
        "American Football" -> "🏈"; "Basketball" -> "🏀"; "Baseball" -> "⚾"; "Hockey" -> "🏒"; "Football" -> "⚽"
        "Racing" -> "🏁"; "Golf" -> "⛳"; "Tennis" -> "🎾"; "Fighting" -> "🥊"; else -> "🏅"
    }

    /** The short name a league goes by next to a team ("NCAAW" beside a women's college basketball team), or its name. */
    private val SHORT = mapOf(
        "football/college-football" to "NCAAF", "basketball/mens-college-basketball" to "NCAAM", "basketball/womens-college-basketball" to "NCAAW",
        "baseball/college-baseball" to "NCAAB", "baseball/college-softball" to "NCAASB", "hockey/mens-college-hockey" to "NCAAH", "hockey/womens-college-hockey" to "NCAAWH",
        "soccer/usa.ncaa.m.1" to "NCAAMS", "soccer/usa.ncaa.w.1" to "NCAAWS", "volleyball/mens-college-volleyball" to "NCAAV", "volleyball/womens-college-volleyball" to "NCAAWV",
        "lacrosse/mens-college-lacrosse" to "NCAAML", "lacrosse/womens-college-lacrosse" to "NCAAWL", "field-hockey/womens-college-field-hockey" to "NCAAFH")
    fun short(key: String): String = SHORT[key] ?: find(key)?.name ?: key

    fun find(key: String): SportsLeague? = espn.firstOrNull { it.key == key }

    /** The sport a league key belongs to (for the sport chips): its group, football extras are Soccer, wrestling and boxing are Fighting. */
    fun sportOf(key: String): String = find(key)?.group ?: if (key.startsWith(DB)) "Football" else "Fighting"

    fun isEspn(key: String) = !key.startsWith(DB) && key != WRESTLING

    /** The leagues that are on when the viewer has not chosen: by country (US and Canada the American leagues, the UK the English ones, everyone else the big soccer leagues). */
    fun defaults(country: String): List<String> = when (country.uppercase()) {
        "US", "CA" -> listOf("football/nfl", "basketball/nba", "baseball/mlb", "hockey/nhl", "soccer/usa.1", "football/college-football", "basketball/mens-college-basketball")
        "GB", "UK", "IE" -> listOf("soccer/eng.1", "soccer/eng.2", "soccer/uefa.champions")
        else -> listOf("soccer/eng.1", "soccer/esp.1", "soccer/ita.1", "soccer/ger.1", "soccer/fra.1", "soccer/uefa.champions")
    }
}
