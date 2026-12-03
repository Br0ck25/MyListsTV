/** Path segments as addons expect them: percent-encoded, but a colon stays (it is part of an episode id such as tt123:1:2). */
const seg = (s: string) => encodeURIComponent(s).replace(/%3A/g, ":");

export interface Extra { skip?: number; search?: string; genre?: string }

export function catalogUrl(base: string, type: string, id: string, x: Extra = {}): string {
  const extra: string[] = [];
  if (x.search) extra.push("search=" + encodeURIComponent(x.search));
  if (x.genre) extra.push("genre=" + encodeURIComponent(x.genre));
  if (x.skip && x.skip > 0) extra.push("skip=" + x.skip);
  return `${base}/catalog/${seg(type)}/${seg(id)}${extra.length ? "/" + extra.join("&") : ""}.json`;
}
export const metaUrl = (base: string, type: string, id: string) => `${base}/meta/${seg(type)}/${seg(id)}.json`;
export const streamUrl = (base: string, type: string, id: string) => `${base}/stream/${seg(type)}/${seg(id)}.json`;

/** An addon link as typed: stremio:// becomes https://, and the base is the link without manifest.json. */
export function normalizeAddonLink(link: string): { url: string; base: string } {
  let url = link.trim().replace(/^stremio:\/\//i, "https://");
  if (!/^https?:\/\//i.test(url)) url = "https://" + url;
  url = url.split("#")[0];
  const base = url.split("?")[0].replace(/\/manifest\.json$/i, "").replace(/\/+$/, "");
  return { url, base };
}
