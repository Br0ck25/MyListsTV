import { CINEMETA, getJson } from "../addons/client";

export interface Show { name: string; poster?: string; videos: string[]; aired: string[] }
const cache = new Map<string, Show | null>();

/** A title's name, poster and video ids from Cinemeta (which Stremio itself uses): "videos" is every video, "aired" those out already. */
export async function show(id: string, type: string): Promise<Show | null> {
  const key = type + id;
  if (cache.has(key)) return cache.get(key)!;
  let out: Show | null = null;
  try {
    const m = (await getJson(`${CINEMETA}/meta/${type}/${id}.json`, 20_000)).meta;
    if (m) {
      const now = new Date().toISOString(), vs: any[] = Array.isArray(m.videos) ? m.videos : [];
      out = { name: m.name || id, poster: m.poster || undefined, videos: vs.map((v) => String(v.id)).filter(Boolean),
        aired: vs.filter((v) => v.id && !String(v.id).includes(":0:") && (!v.released || v.released < now)).map((v) => String(v.id)) };
    }
  } catch { /* unknown */ }
  cache.set(key, out); return out;
}
