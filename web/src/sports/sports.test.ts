import { beforeEach, expect, it } from "vitest";
import { parseFeed } from "./feed";
import { applyPrefs, involves, isTeam, scope, teams, toPrefs, toggleTeam, setLeague, leagues } from "./follow";

const board = { leagues: [{ name: "National Basketball Association" }], events: [
  { id: "1", date: "2026-12-05T00:00Z", name: "Sixers at Hawks", status: { type: { state: "pre", shortDetail: "12/4 - 7:00 PM EST", completed: false } },
    competitions: [{ venue: { fullName: "State Farm Arena" }, broadcasts: [{ names: ["Prime Video"] }], competitors: [
      { homeAway: "home", score: "0", records: [{ summary: "8-10" }], team: { id: "1", displayName: "Atlanta Hawks", abbreviation: "ATL", color: "c8102e", logo: "https://x/atl.png" } },
      { homeAway: "away", team: { id: "20", displayName: "Philadelphia 76ers", abbreviation: "PHI" } }] }] },
  { id: "2", date: "2026-12-03T01:00Z", name: "Done", status: { displayClock: "0.0", type: { state: "post", completed: true, shortDetail: "Final" } }, competitions: [{ competitors: [{ homeAway: "home", score: "100", team: { id: "3", displayName: "A" } }, { homeAway: "away", score: "90", team: { id: "4", displayName: "B" } }] }] },
] };
beforeEach(() => localStorage.clear());

it("reads the feed's days like the app", () => {
  const old = JSON.stringify({ ...board, events: [{ ...board.events[0], status: { type: { state: "in", shortDetail: "Q1 5:00", completed: false } } }] });
  const games = parseFeed("basketball/nba", { days: { "20261202": { fetchedAt: 1, raw: old }, "20261203": { fetchedAt: 2, raw: JSON.stringify(board) } } });
  expect(games.map((g) => g.id)).toEqual(["2", "1"]);   // soonest first; a game under two days keeps the copy fetched last
  const g = games[1];
  expect(g).toMatchObject({ state: "upcoming", leagueName: "National Basketball Association", venue: "State Farm Arena", networks: ["Prime Video"], status: "12/4 - 7:00 PM EST" });
  expect(g.home).toMatchObject({ name: "Atlanta Hawks", color: "#c8102e", logo: "https://x/atl.png", record: "8-10" });
  expect(games[0]).toMatchObject({ state: "final", home: { score: "100" }, away: { score: "90" } });
});

it("keeps follows in the app's text format and takes the account's in without losing its other settings", () => {
  toggleTeam("basketball/nba", "1", "Atlanta Hawks"); setLeague("soccer/eng.1", true);
  expect(isTeam("basketball/nba", "1")).toBe(true); expect(teams()).toEqual([{ league: "basketball/nba", id: "1", name: "Atlanta Hawks" }]);
  expect(scope().slice(0, 2)).toEqual(["basketball/nba", "soccer/eng.1"]);
  applyPrefs({ sportsLeagues: "football/nfl\nsoccer/esp.1", sportsTeams: "", sportsChosen: true, sportsDelay: 30 });
  expect(leagues()).toEqual(["football/nfl", "soccer/esp.1"]); expect(teams()).toEqual([]);
  const sent = toPrefs();
  expect(sent).toMatchObject({ sportsLeagues: "football/nfl\nsoccer/esp.1", sportsTeams: "", sportsChosen: true, sportsDelay: 30 });
  expect(involves({ league: "x", home: { id: "1", name: "" } } as never)).toBe(false);
});
