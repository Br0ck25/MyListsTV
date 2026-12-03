import type { CatalogDef, Manifest, Meta, StreamItem, Video } from "./types";
import { hasHdr, looksCached, resolution, sizeBytes } from "./rank";

const str = (v: unknown): string => (typeof v === "string" ? v : "");
const arr = (v: unknown): unknown[] => (Array.isArray(v) ? v : []);
const names = (v: unknown): string[] => arr(v).map((x) => (typeof x === "string" ? x : str((x as { name?: unknown })?.name))).filter(Boolean);

export function parseManifest(o: any): Manifest {
  const catalogs: CatalogDef[] = arr(o?.catalogs).map((c: any) => {
    const extra: any[] = arr(c?.extra);
    const search = extra.find((e) => e?.name === "search");
    const genre = extra.find((e) => e?.name === "genre");
    const required = arr(c?.extraRequired).map(String);
    return {
      type: str(c?.type), id: str(c?.id), name: str(c?.name) || str(c?.id),
      supportsSearch: !!search || required.includes("search"),
      searchRequired: !!search?.isRequired || required.includes("search"),
      genres: arr(genre?.options).map(String),
      genreRequired: !!genre?.isRequired || required.includes("genre"),
    };
  });
  const resources = arr(o?.resources).map((r: any) => (typeof r === "string" ? r : str(r?.name)));
  return { id: str(o?.id), name: str(o?.name) || "Addon", version: str(o?.version), logo: str(o?.logo) || undefined, types: arr(o?.types).map(String), idPrefixes: arr(o?.idPrefixes).map(String), resources, catalogs };
}

export function parseMeta(o: any): Meta | null {
  const id = str(o?.id), name = str(o?.name);
  if (!id || !name) return null;
  const videos: Video[] = arr(o?.videos).map((v: any) => ({
    id: str(v?.id), title: str(v?.title) || str(v?.name), season: Number(v?.season ?? 0), episode: Number(v?.episode ?? v?.number ?? 0),
    thumbnail: str(v?.thumbnail) || undefined, overview: str(v?.overview) || str(v?.description) || undefined, released: str(v?.released) || undefined,
  })).filter((v) => v.id);
  const trailers = arr(o?.trailerStreams).map((t: any) => str(t?.ytId)).concat(arr(o?.trailers).map((t: any) => str(t?.source))).filter(Boolean);
  return {
    id, type: str(o?.type), name, poster: str(o?.poster) || undefined, background: str(o?.background) || undefined, logo: str(o?.logo) || undefined,
    description: str(o?.description) || undefined, year: str(o?.releaseInfo) || str(o?.year) || undefined, rating: str(o?.imdbRating) || undefined, runtime: str(o?.runtime) || undefined, certification: str(o?.certification) || str(o?.rated) || undefined,
    genres: arr(o?.genres).map(String).concat(arr(o?.genre).map(String)), cast: names(o?.cast), directors: names(o?.director), writers: names(o?.writer), trailers, videos,
  };
}

export const parseMetas = (o: any): Meta[] => arr(o?.metas).map(parseMeta).filter((m): m is Meta => !!m);

export function parseStreams(o: any, addonName: string, addonUrl: string): StreamItem[] {
  return arr(o?.streams).flatMap((s: any): StreamItem[] => {
    const url = str(s?.url) || undefined, infoHash = str(s?.infoHash) || undefined;
    if (!url && !infoHash) return [];
    const name = str(s?.name), title = str(s?.title) || str(s?.description);
    const hints = s?.behaviorHints ?? {};
    const text = name + " " + title + " " + str(hints.filename);
    const headers: Record<string, string> = hints?.proxyHeaders?.request ?? {};
    return [{
      addonName, addonUrl, url, infoHash, name, title, filename: str(hints.filename) || undefined,
      resolution: resolution(text), sizeBytes: Number(hints.videoSize) || sizeBytes(text), cached: looksCached(name, title), hdr: hasHdr(text),
      bingeGroup: str(hints.bingeGroup) || undefined, headers, notWebReady: hints.notWebReady === true,
    }];
  });
}
