import type { Meta } from "../addons/types";
import { load, save } from "./storage";

export interface Progress { id: string; type: string; name: string; poster?: string; background?: string; videoId: string; season: number; episode: number; episodeTitle?: string; positionSec: number; durationSec: number; at: number }

export const library = (): Meta[] => load<Meta[]>("library", []);
const listeners: (() => void)[] = [];
/** Called after the Library changes here, so a signed-in account can be told. */
export const onLibraryChange = (f: () => void) => { listeners.push(f); };
export function setLibrary(list: Meta[], notify = true) { save("library", list); if (notify) listeners.forEach((f) => f()); }
export function removeFromLibrary(id: string) { save("library", library().filter((m) => m.id !== id)); }
export function clearProgress() { save("progress", []); save("watched", []); }
export const inLibrary = (id: string) => library().some((m) => m.id === id);
export function toggleLibrary(m: Meta): boolean {
  const has = inLibrary(m.id);
  setLibrary(has ? library().filter((x) => x.id !== m.id) : [{ ...m, videos: [] }, ...library()]);
  return !has;
}

const history = (): Progress[] => load<Progress[]>("progress", []);
export function saveProgress(p: Progress) { save("progress", [p, ...history().filter((x) => x.id !== p.id)].slice(0, 60)); }
export const progressFor = (id: string) => history().find((p) => p.id === id);
export const watchedOf = (videoId: string) => load<string[]>("watched", []).includes(videoId);
export function markWatched(videoId: string) { if (!watchedOf(videoId)) setWatched(videoId, true); }

/** Titles started and not finished (between 2% and 93%), newest first: the Continue Watching row. */
export const continueWatching = (): Progress[] => history().filter((p) => p.durationSec === 0 || (p.positionSec / p.durationSec > 0.02 && p.positionSec / p.durationSec < 0.93));   // a next-up episode from the account has no length yet

// ---- watched marks, by title: a movie is its own id, an episode is "id:season:episode" ----
const watchedAll = () => load<string[]>("watched", []);
const titleOf = (videoId: string) => videoId.split(":")[0];
export const watchedByTitle = (): Map<string, Set<string>> => { const m = new Map<string, Set<string>>(); for (const v of watchedAll()) { const t = titleOf(v); (m.get(t) ?? m.set(t, new Set()).get(t)!).add(v); } return m; };
export const watchedMarks = (titleId: string): Set<string> => watchedByTitle().get(titleId) ?? new Set();
const marksListeners: ((m: { metaId: string; type: string; season: number; episode: number; watched: boolean }) => void)[] = [];
const progressListeners: ((p: Progress) => void)[] = [];
export const onWatchedChange = (f: (typeof marksListeners)[number]) => { marksListeners.push(f); };
export const onProgress = (f: (p: Progress) => void) => { progressListeners.push(f); };
/** Marks or unmarks one movie or episode; [notify] false when the change came from an account (so it is not sent back). */
export function setWatched(videoId: string, watched: boolean, notify = true) {
  const w = watchedAll().filter((x) => x !== videoId);
  save("watched", watched ? [...w, videoId] : w);
  if (!notify) return;
  const p = videoId.split(":");
  marksListeners.forEach((f) => f({ metaId: p[0], type: p.length === 3 ? "series" : "movie", season: p.length === 3 ? Number(p[1]) : -1, episode: p.length === 3 ? Number(p[2]) : -1, watched }));
}
export function reportProgress(p: Progress) { progressListeners.forEach((f) => f(p)); }
