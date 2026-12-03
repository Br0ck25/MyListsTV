import type { Addon, Manifest, Meta, StreamItem } from "./types";
import { parseManifest, parseMeta, parseMetas, parseStreams } from "./parse";
import { catalogUrl, metaUrl, normalizeAddonLink, streamUrl, type Extra } from "./urls";
import { load, save } from "../lib/storage";

export const DEFAULT_URL = "https://mylistsaddon.com/manifest.json";
export const CINEMETA = "https://v3-cinemeta.strem.io";

/** A GET that gives up after a while: one slow addon must not hold the page. */
export async function getJson(url: string, timeoutMs = 12_000): Promise<any> {
  const ctl = new AbortController();
  const t = setTimeout(() => ctl.abort(), timeoutMs);
  try {
    const r = await fetch(url, { signal: ctl.signal });
    if (!r.ok) throw new Error("HTTP " + r.status);
    return await r.json();
  } finally { clearTimeout(t); }
}

interface Saved { url: string; enabled: boolean }
const savedAddons = (): Saved[] => load<Saved[]>("addons", [{ url: DEFAULT_URL, enabled: true }]);

/** The installed addons, read from their manifests (an addon that does not answer is left out until it does). */
export async function loadAddons(): Promise<Addon[]> {
  const out = await Promise.all(savedAddons().map(async (s): Promise<Addon | null> => {
    try {
      const m: Manifest = parseManifest(await getJson(s.url));
      return { url: s.url, base: normalizeAddonLink(s.url).base, manifest: m, enabled: s.enabled };
    } catch { return null; }
  }));
  return out.filter((a): a is Addon => !!a);
}

const addonListeners: (() => void)[] = [];
/** [f] runs whenever the installed addons change (to send them to the My Lists account). */
export const onAddonsChange = (f: () => void) => { addonListeners.push(f); };
const saveAddons = (list: { url: string; enabled: boolean }[]) => { save("addons", list); addonListeners.forEach((f) => f()); };

/** Adds an addon link without asking it first (an account's own list); false when it is already there. */
export function addSaved(link: string): boolean {
  const { url } = normalizeAddonLink(link);
  if (savedAddons().some((s) => s.url === url)) return false;
  saveAddons([...savedAddons(), { url, enabled: true }]); return true;
}
export const installedUrls = () => savedAddons();
export function setEnabled(url: string, enabled: boolean) { saveAddons(savedAddons().map((s) => (s.url === url ? { ...s, enabled } : s))); }
export function removeAddon(url: string) { saveAddons(savedAddons().filter((s) => s.url !== url)); }
export async function installAddon(link: string): Promise<Manifest> {
  const { url } = normalizeAddonLink(link);
  const m = parseManifest(await getJson(url));
  if (!m.id) throw new Error("That does not look like an addon.");
  const list = savedAddons().filter((s) => s.url !== url);
  saveAddons([...list, { url, enabled: true }]);
  return m;
}

export async function catalog(a: Addon, type: string, id: string, x: Extra = {}): Promise<Meta[]> {
  return parseMetas(await getJson(catalogUrl(a.base, type, id, x)));
}

/** A title's details: the first addon that serves its type and id, then Cinemeta for anything the addon left out. */
export async function meta(addons: Addon[], type: string, id: string, fallback?: Meta): Promise<Meta | null> {
  const bases = addons.filter((a) => a.enabled && a.manifest.resources.includes("meta") && (a.manifest.types.length === 0 || a.manifest.types.includes(type)) && (a.manifest.idPrefixes.length === 0 || a.manifest.idPrefixes.some((p) => id.startsWith(p)))).map((a) => a.base);
  for (const base of [...bases, CINEMETA]) {
    try { const m = parseMeta((await getJson(metaUrl(base, type, id))).meta); if (m) return m; } catch { /* try the next */ }
  }
  return fallback ?? null;
}

/** Streams from every addon that offers them, as each one answers. [onMore] gets the full list so far. */
export async function streams(addons: Addon[], type: string, id: string, onMore: (all: StreamItem[]) => void): Promise<StreamItem[]> {
  const all: StreamItem[] = [];
  const asked = addons.filter((a) => a.enabled && a.manifest.resources.includes("stream") && (a.manifest.types.length === 0 || a.manifest.types.includes(type)) && (a.manifest.idPrefixes.length === 0 || a.manifest.idPrefixes.some((p) => id.startsWith(p))));
  await Promise.all(asked.map(async (a) => {
    try { all.push(...parseStreams(await getJson(streamUrl(a.base, type, id), 20_000), a.manifest.name, a.url)); onMore([...all]); } catch { /* this addon had nothing */ }
  }));
  return all;
}
