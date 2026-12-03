import * as stremio from "./stremio";
import * as nuvio from "./nuvio";
import * as mylists from "./mylists";
import * as mylistsHome from "./mylistsHome";
import { onLibraryChange, onWatchedChange, onProgress, removeFromLibrary, clearProgress, saveProgress, progressFor } from "../lib/library";
import { installedUrls, removeAddon, onAddonsChange } from "../addons/client";
import { getJson, CINEMETA } from "../addons/client";
import { normalizeAddonLink } from "../addons/urls";

export { stremio, nuvio, mylists };
export const anySignedIn = () => stremio.signedIn() || (nuvio.signedIn() && nuvio.profile() > 0) || mylists.signedIn();

/** Pulls every signed-in account in turn; a failure in one never stops the others. Returns a line per account. */
export async function syncAll(): Promise<string[]> {
  const out: string[] = [];
  const run = async (label: string, ok: boolean, f: () => Promise<string>) => { if (!ok) return; try { out.push(`${label}: ${await f()}`); } catch (e) { out.push(`${label}: ${(e as Error).message}`); } };
  await run("My Lists", mylists.signedIn(), mylists.pull);
  await run("Stremio", stremio.signedIn(), async () => { const s = await stremio.pull(); await resume(await stremio.resumePoints()); return s; });
  await run("Nuvio", nuvio.signedIn() && nuvio.profile() > 0, async () => { const s = await nuvio.pull(); await resume(await nuvio.resumePoints(metaFor)); return s; });
  return out;
}

/** Where the account's apps stopped comes here, unless this device stopped later. */
async function resume(points: import("../lib/library").Progress[]) {
  for (const p of points) { const mine = progressFor(p.id); if (!mine || p.at > mine.at + 2000) saveProgress(p); }
}
const names = new Map<string, { name: string; poster?: string } | null>();
async function metaFor(id: string, type: string) {
  if (names.has(id)) return names.get(id)!;
  let m: { name: string; poster?: string } | null = null;
  try { const x = (await getJson(`${CINEMETA}/meta/${type}/${id}.json`)).meta; if (x?.name) m = { name: x.name, poster: x.poster }; } catch { /* unnamed */ }
  names.set(id, m); return m;
}

// A Library change here goes on to every signed-in account.
onLibraryChange(() => { if (stremio.signedIn()) void stremio.libraryChanged().catch(() => {}); if (nuvio.signedIn()) void nuvio.libraryChanged().catch(() => {}); if (mylists.signedIn()) void mylists.push(); });

// Addons installed, removed or switched here go to the My Lists account.
onAddonsChange(() => { if (mylists.signedIn()) void mylists.pushSetup(); });

import { onLiveSetupChange } from "../live/store";
import { onSportsChange } from "../sports/follow";
onSportsChange(() => { if (mylists.signedIn()) void mylists.pushSetup(); });
onLiveSetupChange(() => { if (mylists.signedIn()) void mylists.pushSetup(); });

// A movie or episode marked here, and where the viewer stopped, go on to every signed-in account.
onWatchedChange((m) => { void stremio.markWatched(m).catch(() => {}); void nuvio.markWatched(m).catch(() => {}); void mylistsHome.markWatched(m).catch(() => {}); });
onProgress((p) => { void stremio.reportProgress(p).catch(() => {}); void nuvio.reportProgress(p).catch(() => {}); void mylistsHome.reportProgress(p).catch(() => {}); });

/** Signs out of Stremio or Nuvio. With [clear], what came from that account goes too: the addons it offered, the Library it brought and the history. */
export function signOut(which: "stremio" | "nuvio", clear: boolean) {
  const came = which === "stremio" ? stremio.cameFrom() : nuvio.cameFrom();
  (which === "stremio" ? stremio.signOut : nuvio.signOut)();
  if (!clear) return;
  const gone = new Set(came.addons.map((u) => normalizeAddonLink(u).url));
  for (const s of installedUrls()) if (gone.has(s.url)) removeAddon(s.url);
  came.titles.forEach(removeFromLibrary);
  clearProgress();
}
