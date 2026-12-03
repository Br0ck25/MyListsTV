import type { StreamItem } from "./types";

export function resolution(text: string): number {
  const t = text.toLowerCase();
  if (/2160p|4k|uhd/.test(t)) return 2160;
  if (/1440p/.test(t)) return 1440;
  if (/1080p|1080i|fhd/.test(t)) return 1080;
  if (/720p|hd720/.test(t)) return 720;
  if (/576p/.test(t)) return 576;
  if (/480p|dvd/.test(t)) return 480;
  return 0;
}

export function sizeBytes(text: string): number {
  const m = /(\d+(?:[.,]\d+)?)\s?(GB|GiB|MB|MiB)/i.exec(text);
  if (!m) return 0;
  const n = parseFloat(m[1].replace(",", "."));
  return Math.round(n * (m[2].toUpperCase().startsWith("G") ? 1_073_741_824 : 1_048_576));
}

export const hasHdr = (text: string) => /hdr|dolby vision|\bdv\b/i.test(text);

/** Debrid addons mark cached files in several ways: [RD+], [TB+], a lightning bolt, or "cached". */
export const looksCached = (name: string, title: string) => /\+\]|⚡|cached/i.test(name + " " + title);

/** Containers and codecs a browser usually cannot play (MKV with AC3 or DTS, HEVC in Chrome). A hint, not a promise. */
export function playsInBrowser(s: StreamItem): "yes" | "maybe" | "no" {
  if (!s.url) return "no";
  if (s.notWebReady) return "no";
  const t = (s.filename ?? s.url.split("?")[0]).toLowerCase() + " " + s.name.toLowerCase() + " " + s.title.toLowerCase();
  if (/\.m3u8|\.mp4|\.m4v|\.webm/.test(t) && !/hevc|x265|h\.?265|dts|truehd|atmos|eac3|ac3/.test(t)) return "yes";
  if (/\.mkv|\.avi|\.ts\b|hevc|x265|h\.?265|dts|truehd|ac3/.test(t)) return "maybe";
  return "maybe";
}

/**
 * The order sources are tried in, as on Android: each addon's own order is trusted; cached files first; resolutions above the cap last (kept, so they can
 * still be picked by hand). Streams a browser cannot play at all (no direct link) go to the end.
 */
export function sorted(streams: StreamItem[], maxResolution: number): StreamItem[] {
  const cap = maxResolution <= 0 ? Infinity : maxResolution;
  const rank = (s: StreamItem) => (playsInBrowser(s) === "no" ? 2 : s.resolution > cap ? 1 : 0);
  return streams
    .map((s, i) => ({ s, i }))
    .sort((a, b) => rank(a.s) - rank(b.s) || Number(b.s.cached) - Number(a.s.cached) || a.i - b.i)
    .map((x) => x.s);
}
