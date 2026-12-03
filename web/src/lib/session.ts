import type { Meta, StreamItem } from "../addons/types";

/** What was just opened, passed between pages in memory (a hash route carries only the ids). */
export const cache = new Map<string, Meta>();
export interface PlayInfo { meta: Meta; videoId: string; season: number; episode: number; episodeTitle?: string; streams: StreamItem[]; index: number; resumeSec: number }
export let play: PlayInfo | null = null;
export const setPlay = (p: PlayInfo | null) => { play = p; };
