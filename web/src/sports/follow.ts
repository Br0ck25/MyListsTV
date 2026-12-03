import { load, save } from "../lib/storage";
import { defaults, myCountry } from "./leagues";
import type { Game } from "./feed";

const lines = (k: string): string[] => load<string[]>(k, []);
const listeners: (() => void)[] = [];
export const onSportsChange = (f: () => void) => { listeners.push(f); };
let applying = false;
const touch = () => { if (!applying) listeners.forEach((f) => f()); };

export const leagues = () => lines("sportsLeagues");
export interface FollowedTeam { league: string; id: string; name: string }
export const teams = (): FollowedTeam[] => lines("sportsTeams").flatMap((l) => { const p = l.split("\t"); return p.length === 3 ? [{ league: p[0], id: p[1], name: p[2] }] : []; });
export const isTeam = (league: string, id: string) => !!id && teams().some((t) => t.league === league && t.id === id);
export const isOn = (league: string) => leagues().includes(league);
export const chosen = () => load<boolean>("sportsChosen", false);

export function setLeague(league: string, on: boolean) { save("sportsLeagues", [...leagues().filter((l) => l !== league), ...(on ? [league] : [])]); save("sportsChosen", true); touch(); }
export function toggleTeam(league: string, id: string, name: string): boolean {
  if (!id) return false;
  const on = !isTeam(league, id);
  save("sportsTeams", [...lines("sportsTeams").filter((l) => !l.startsWith(`${league}\t${id}\t`)), ...(on ? [`${league}\t${id}\t${name}`] : [])]); touch(); return on;
}
export const involves = (g: Game) => teams().some((t) => t.league === g.league && (t.id === g.home?.id || t.id === g.away?.id));

/** What All events looks at: the leagues of followed teams, the followed leagues, then the usual leagues of the viewer's country, so the page is never empty. */
export const scope = () => [...new Set([...teams().map((t) => t.league), ...leagues(), ...defaults(myCountry())])];

// ---- kept on the My Lists account with the app's other Sports settings (the app stores lists as lines of text)
const KEYS = ["sportsLeagues", "sportsTeams"];
/** The settings to send: what the account last sent (so the app's other settings survive) with this device's follows on top. */
export function toPrefs(): Record<string, unknown> {
  return { ...load<Record<string, unknown>>("sportsPrefsRaw", {}), sportsLeagues: leagues().join("\n"), sportsTeams: lines("sportsTeams").join("\n"), sportsChosen: chosen() };
}
export const hasAny = () => chosen() || leagues().length > 0 || teams().length > 0;
/** Takes the account's follows in (without sending them straight back). */
export function applyPrefs(p: Record<string, unknown>) {
  applying = true;
  try {
    save("sportsPrefsRaw", p);
    for (const k of KEYS) { const v = typeof p[k] === "string" ? (p[k] as string).split("\n").filter(Boolean) : []; save(k, v); }
    save("sportsChosen", p.sportsChosen === true);
  } finally { applying = false; }
}
