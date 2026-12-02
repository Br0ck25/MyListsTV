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
        SportsLeague("football/nfl", "NFL", "Football"), SportsLeague("football/college-football", "College football", "Football"),
        SportsLeague("football/cfl", "CFL", "Football"), SportsLeague("football/ufl", "UFL", "Football"),
        SportsLeague("basketball/nba", "NBA", "Basketball"), SportsLeague("basketball/wnba", "WNBA", "Basketball"),
        SportsLeague("basketball/mens-college-basketball", "Men's college basketball", "Basketball"), SportsLeague("basketball/womens-college-basketball", "Women's college basketball", "Basketball"),
        SportsLeague("basketball/nbl", "NBL (Australia)", "Basketball"),
        SportsLeague("baseball/mlb", "MLB", "Baseball"), SportsLeague("baseball/college-baseball", "College baseball", "Baseball"),
        SportsLeague("hockey/nhl", "NHL", "Hockey"), SportsLeague("hockey/mens-college-hockey", "Men's college hockey", "Hockey"),
        SportsLeague("soccer/usa.1", "MLS", "Soccer"), SportsLeague("soccer/usa.nwsl", "NWSL", "Soccer"),
        SportsLeague("soccer/eng.1", "Premier League", "Soccer"), SportsLeague("soccer/eng.2", "Championship", "Soccer"),
        SportsLeague("soccer/eng.fa", "FA Cup", "Soccer"), SportsLeague("soccer/eng.league_cup", "EFL Cup", "Soccer"),
        SportsLeague("soccer/esp.1", "La Liga", "Soccer"), SportsLeague("soccer/ita.1", "Serie A", "Soccer"),
        SportsLeague("soccer/ger.1", "Bundesliga", "Soccer"), SportsLeague("soccer/fra.1", "Ligue 1", "Soccer"),
        SportsLeague("soccer/por.1", "Primeira Liga", "Soccer"), SportsLeague("soccer/ned.1", "Eredivisie", "Soccer"),
        SportsLeague("soccer/sco.1", "Scottish Premiership", "Soccer"), SportsLeague("soccer/mex.1", "Liga MX", "Soccer"),
        SportsLeague("soccer/bra.1", "Brasileirão", "Soccer"), SportsLeague("soccer/arg.1", "Argentine Liga", "Soccer"),
        SportsLeague("soccer/uefa.champions", "Champions League", "Soccer"), SportsLeague("soccer/uefa.europa", "Europa League", "Soccer"),
        SportsLeague("soccer/uefa.europa.conf", "Conference League", "Soccer"), SportsLeague("soccer/uefa.nations", "UEFA Nations League", "Soccer"),
        SportsLeague("soccer/concacaf.champions", "CONCACAF Champions Cup", "Soccer"), SportsLeague("soccer/conmebol.libertadores", "Copa Libertadores", "Soccer"),
        SportsLeague("soccer/fifa.world", "World Cup", "Soccer"),
        SportsLeague("racing/f1", "Formula 1", "Racing"), SportsLeague("racing/nascar-premier", "NASCAR Cup", "Racing"), SportsLeague("racing/irl", "IndyCar", "Racing"),
        SportsLeague("golf/pga", "PGA Tour", "Golf"), SportsLeague("golf/lpga", "LPGA", "Golf"), SportsLeague("golf/liv", "LIV Golf", "Golf"), SportsLeague("golf/eur", "DP World Tour", "Golf"),
        SportsLeague("tennis/atp", "ATP", "Tennis"), SportsLeague("tennis/wta", "WTA", "Tennis"),
        SportsLeague("mma/ufc", "UFC", "Fighting"), SportsLeague("mma/pfl", "PFL", "Fighting"),
        SportsLeague("australian-football/afl", "AFL", "Other"), SportsLeague("lacrosse/nll", "NLL", "Other"), SportsLeague("lacrosse/pll", "PLL", "Other"),
    )

    val groups: List<String> = espn.map { it.group }.distinct()

    fun find(key: String): SportsLeague? = espn.firstOrNull { it.key == key }

    /** The sport a league key belongs to (for the sport chips): its group, football extras are Soccer, wrestling and boxing are Fighting. */
    fun sportOf(key: String): String = find(key)?.group ?: if (key.startsWith(DB)) "Soccer" else "Fighting"

    fun isEspn(key: String) = !key.startsWith(DB) && key != WRESTLING

    /** The leagues that are on when the viewer has not chosen: by country (US and Canada the American leagues, the UK the English ones, everyone else the big soccer leagues). */
    fun defaults(country: String): List<String> = when (country.uppercase()) {
        "US", "CA" -> listOf("football/nfl", "basketball/nba", "baseball/mlb", "hockey/nhl", "soccer/usa.1", "football/college-football", "basketball/mens-college-basketball")
        "GB", "UK", "IE" -> listOf("soccer/eng.1", "soccer/eng.2", "soccer/uefa.champions")
        else -> listOf("soccer/eng.1", "soccer/esp.1", "soccer/ita.1", "soccer/ger.1", "soccer/fra.1", "soccer/uefa.champions")
    }
}
