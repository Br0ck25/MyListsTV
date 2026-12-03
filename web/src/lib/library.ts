import type { Meta } from "../addons/types";
import { load, save } from "./storage";

export interface Progress { id: string; type: string; name: string; poster?: string; background?: string; videoId: string; season: number; episode: number; episodeTitle?: string; positionSec: number; durationSec: number; at: number }

export const library = (): Meta[] => load<Meta[]>("library", []);
export const inLibrary = (id: string) => library().some((m) => m.id === id);
export function toggleLibrary(m: Meta): boolean {
  const has = inLibrary(m.id);
  save("library", has ? library().filter((x) => x.id !== m.id) : [{ ...m, videos: [] }, ...library()]);
  return !has;
}

const history = (): Progress[] => load<Progress[]>("progress", []);
export function saveProgress(p: Progress) { save("progress", [p, ...history().filter((x) => x.id !== p.id)].slice(0, 60)); }
export const progressFor = (id: string) => history().find((p) => p.id === id);
export const watchedOf = (videoId: string) => load<string[]>("watched", []).includes(videoId);
export function markWatched(videoId: string) { const w = load<string[]>("watched", []); if (!w.includes(videoId)) save("watched", [...w, videoId]); }

/** Titles started and not finished (between 2% and 93%), newest first: the Continue Watching row. */
export const continueWatching = (): Progress[] => history().filter((p) => p.durationSec > 0 && p.positionSec / p.durationSec > 0.02 && p.positionSec / p.durationSec < 0.93);
