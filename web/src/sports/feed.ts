import { leagueName } from "./leagues";

export type State = "upcoming" | "live" | "final" | "other";
export interface Team { id: string; name: string; abbr: string; logo?: string; color?: string; score?: string; record?: string }
export interface Game { id: string; league: string; leagueName: string; start: number; state: State; home?: Team; away?: Team; title: string; status: string; networks: string[]; venue?: string; round?: string }

/** The sports feed: public JSON files on GitHub, one per league (the same files the app reads). Each holds days of ESPN scoreboards. */
export const BASE = "https://raw.githubusercontent.com/zoga2o3-ops/nuvioone-sports-data/data/";
export const fileName = (id: string) => id.replace(/[^A-Za-z0-9]+/g, "_");
export const feedUrl = (id: string) => `${BASE}espn/${fileName(id)}.json`;

const str = (v: unknown) => (typeof v === "string" ? v : v == null ? "" : String(v));
/** ESPN's picture for a team when the scoreboard names none: by abbreviation for the big American leagues, by id for football and college teams. */
function fallbackLogo(league: string, t: any): string {
  const [sport, lg = ""] = league.split("/"), id = str(t.id), abbr = str(t.abbreviation).toLowerCase();
  if (["nba", "nfl", "mlb", "nhl", "wnba"].includes(lg) && abbr) return `https://a.espncdn.com/i/teamlogos/${lg}/500/${abbr}.png`;
  if (sport === "soccer" && id) return `https://a.espncdn.com/i/teamlogos/soccer/500/${id}.png`;
  if (lg.includes("college") && id) return `https://a.espncdn.com/i/teamlogos/ncaa/500/${id}.png`;
  return "";
}
function team(c: any, league = ""): Team | undefined {
  const t = c?.team; if (!t) return undefined;
  const logo = str(t.logo) || str(t.logos?.[0]?.href) || fallbackLogo(league, t);
  return { id: str(t.id), name: str(t.displayName || t.name), abbr: str(t.abbreviation), logo: /^https?:/.test(logo) ? logo : undefined, color: t.color ? "#" + str(t.color) : undefined,
    score: c.score != null && str(c.score) !== "" ? str(c.score?.displayValue ?? c.score) : undefined, record: str(c.records?.[0]?.summary) || undefined };
}
const stateOf = (s: string, completed: boolean): State => (completed || s === "post" ? "final" : s === "in" ? "live" : s === "pre" ? "upcoming" : "other");

/** The games of one ESPN scoreboard (a day of the feed). */
export function scoreboardGames(league: string, board: any): Game[] {
  const name = str(board?.leagues?.[0]?.name) || leagueName(league);
  return (Array.isArray(board?.events) ? board.events : []).flatMap((e: any): Game[] => {
    const comp = e?.competitions?.[0]; if (!e?.id) return [];
    const st = e.status ?? comp?.status ?? {}, type = st.type ?? {};
    const comps: any[] = Array.isArray(comp?.competitors) ? comp.competitors : [];
    const home = comps.find((c) => c.homeAway === "home") ?? comps[1], away = comps.find((c) => c.homeAway === "away") ?? comps[0];
    const start = Date.parse(str(e.date) || str(comp?.date));
    if (!Number.isFinite(start)) return [];
    const nets = new Set<string>();
    for (const b of Array.isArray(comp?.broadcasts) ? comp.broadcasts : []) for (const n of b?.names ?? []) nets.add(str(n));
    for (const g of Array.isArray(comp?.geoBroadcasts) ? comp.geoBroadcasts : []) if (g?.media?.shortName) nets.add(str(g.media.shortName));
    const state = stateOf(str(type.state), !!type.completed);
    const detail = state === "live" ? [str(st.displayClock) && str(st.displayClock) !== "0.0" ? str(st.displayClock) : "", str(type.shortDetail)].filter(Boolean).join(" · ") || "Live" : str(type.shortDetail || type.detail);
    return [{ id: str(e.id), league, leagueName: name, start, state, home: team(home, league), away: team(away, league), title: str(e.name), status: detail, networks: [...nets].filter(Boolean), venue: str(comp?.venue?.fullName) || undefined, round: e.week?.number ? `Week ${e.week.number}` : undefined }];
  });
}

/** A league file's games: each day's scoreboard, with the copy fetched last winning when a game sits under two days. */
export function parseFeed(league: string, o: any): Game[] {
  const byId = new Map<string, { at: number; g: Game }>();
  for (const d of Object.values<any>(o?.days ?? {})) {
    let board: any; try { board = JSON.parse(str(d?.raw)); } catch { continue; }
    const at = Number(d?.fetchedAt) || 0;
    for (const g of scoreboardGames(league, board)) { const old = byId.get(g.id); if (!old || at >= old.at) byId.set(g.id, { at, g }); }
  }
  return [...byId.values()].map((x) => x.g).sort((a, b) => a.start - b.start);
}

const cache = new Map<string, { at: number; games: Game[] }>();
/** A league's games, asked again after a minute when one is live, else after ten. A failure gives the last copy (or nothing). */
export async function loadLeague(league: string, force = false): Promise<Game[]> {
  const c = cache.get(league), age = c ? Date.now() - c.at : Infinity;
  if (c && !force && age < (c.games.some((g) => g.state === "live") ? 60_000 : 600_000)) return c.games;
  try {
    const r = await fetch(feedUrl(league)); if (!r.ok) throw new Error(String(r.status));
    const games = parseFeed(league, await r.json()); cache.set(league, { at: Date.now(), games }); return games;
  } catch { return c?.games ?? []; }
}
