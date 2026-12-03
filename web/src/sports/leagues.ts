// The leagues the app offers (from its SportsLeagues.kt): the ESPN id, the name and the sport.
export interface League { key: string; name: string; group: string }
export const LEAGUES: League[] = [
  { key: "football/nfl", name: "NFL", group: "American Football" },
  { key: "football/college-football", name: "College football", group: "American Football" },
  { key: "football/cfl", name: "CFL", group: "American Football" },
  { key: "football/ufl", name: "UFL", group: "American Football" },
  { key: "basketball/nba", name: "NBA", group: "Basketball" },
  { key: "basketball/wnba", name: "WNBA", group: "Basketball" },
  { key: "basketball/mens-college-basketball", name: "Men's college basketball", group: "Basketball" },
  { key: "basketball/womens-college-basketball", name: "Women's college basketball", group: "Basketball" },
  { key: "basketball/nbl", name: "NBL (Australia)", group: "Basketball" },
  { key: "baseball/mlb", name: "MLB", group: "Baseball" },
  { key: "baseball/college-baseball", name: "College baseball", group: "Baseball" },
  { key: "hockey/nhl", name: "NHL", group: "Hockey" },
  { key: "hockey/mens-college-hockey", name: "Men's college hockey", group: "Hockey" },
  { key: "soccer/usa.1", name: "MLS", group: "Football" },
  { key: "soccer/usa.nwsl", name: "NWSL", group: "Football" },
  { key: "soccer/eng.1", name: "Premier League", group: "Football" },
  { key: "soccer/eng.2", name: "Championship", group: "Football" },
  { key: "soccer/eng.fa", name: "FA Cup", group: "Football" },
  { key: "soccer/eng.league_cup", name: "EFL Cup", group: "Football" },
  { key: "soccer/esp.1", name: "La Liga", group: "Football" },
  { key: "soccer/ita.1", name: "Serie A", group: "Football" },
  { key: "soccer/ger.1", name: "Bundesliga", group: "Football" },
  { key: "soccer/fra.1", name: "Ligue 1", group: "Football" },
  { key: "soccer/por.1", name: "Primeira Liga", group: "Football" },
  { key: "soccer/ned.1", name: "Eredivisie", group: "Football" },
  { key: "soccer/sco.1", name: "Scottish Premiership", group: "Football" },
  { key: "soccer/mex.1", name: "Liga MX", group: "Football" },
  { key: "soccer/bra.1", name: "Brasileirão", group: "Football" },
  { key: "soccer/arg.1", name: "Argentine Liga", group: "Football" },
  { key: "soccer/uefa.champions", name: "Champions League", group: "Football" },
  { key: "soccer/uefa.europa", name: "Europa League", group: "Football" },
  { key: "soccer/uefa.europa.conf", name: "Conference League", group: "Football" },
  { key: "soccer/uefa.nations", name: "UEFA Nations League", group: "Football" },
  { key: "soccer/concacaf.champions", name: "CONCACAF Champions Cup", group: "Football" },
  { key: "soccer/conmebol.libertadores", name: "Copa Libertadores", group: "Football" },
  { key: "soccer/fifa.world", name: "World Cup", group: "Football" },
  { key: "racing/f1", name: "Formula 1", group: "Racing" },
  { key: "racing/nascar-premier", name: "NASCAR Cup", group: "Racing" },
  { key: "racing/irl", name: "IndyCar", group: "Racing" },
  { key: "golf/pga", name: "PGA Tour", group: "Golf" },
  { key: "golf/lpga", name: "LPGA", group: "Golf" },
  { key: "golf/liv", name: "LIV Golf", group: "Golf" },
  { key: "golf/eur", name: "DP World Tour", group: "Golf" },
  { key: "tennis/atp", name: "ATP", group: "Tennis" },
  { key: "tennis/wta", name: "WTA", group: "Tennis" },
  { key: "mma/ufc", name: "UFC", group: "Fighting" },
  { key: "mma/pfl", name: "PFL", group: "Fighting" },
  { key: "baseball/college-softball", name: "College softball", group: "Baseball" },
  { key: "hockey/womens-college-hockey", name: "Women's college hockey", group: "Hockey" },
  { key: "soccer/usa.ncaa.m.1", name: "Men's college soccer", group: "Football" },
  { key: "soccer/usa.ncaa.w.1", name: "Women's college soccer", group: "Football" },
  { key: "soccer/eng.3", name: "League One", group: "Football" },
  { key: "soccer/esp.2", name: "La Liga 2", group: "Football" },
  { key: "soccer/ita.2", name: "Serie B", group: "Football" },
  { key: "soccer/ger.2", name: "2. Bundesliga", group: "Football" },
  { key: "soccer/fra.2", name: "Ligue 2", group: "Football" },
  { key: "volleyball/mens-college-volleyball", name: "Men's college volleyball", group: "Other" },
  { key: "volleyball/womens-college-volleyball", name: "Women's college volleyball", group: "Other" },
  { key: "lacrosse/mens-college-lacrosse", name: "Men's college lacrosse", group: "Other" },
  { key: "lacrosse/womens-college-lacrosse", name: "Women's college lacrosse", group: "Other" },
  { key: "field-hockey/womens-college-field-hockey", name: "Women's college field hockey", group: "Other" },
  { key: "australian-football/afl", name: "AFL", group: "Other" },
  { key: "lacrosse/nll", name: "NLL", group: "Other" },
  { key: "lacrosse/pll", name: "PLL", group: "Other" },
];
export const GROUPS = ["American Football", "Basketball", "Baseball", "Hockey", "Football", "Racing", "Golf", "Tennis", "Fighting", "Other"].filter((g) => LEAGUES.some((l) => l.group === g));
export const leagueName = (key: string) => LEAGUES.find((l) => l.key === key)?.name ?? key;

/** The leagues that are on when the viewer has not chosen: by country (US and Canada the American leagues, the UK the English ones, everyone else the big soccer leagues). */
export function defaults(country: string): string[] {
  switch (country.toUpperCase()) {
    case "US": case "CA": return ["football/nfl", "basketball/nba", "baseball/mlb", "hockey/nhl", "soccer/usa.1", "football/college-football", "basketball/mens-college-basketball"];
    case "GB": case "UK": case "IE": return ["soccer/eng.1", "soccer/eng.2", "soccer/uefa.champions"];
    default: return ["soccer/eng.1", "soccer/esp.1", "soccer/ita.1", "soccer/ger.1", "soccer/fra.1", "soccer/uefa.champions"];
  }
}
export const myCountry = () => (navigator.language.split("-")[1] ?? "US");
