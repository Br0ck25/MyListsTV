import type { Meta } from "../addons/types";
import { addSaved, removeAddon, installedUrls, setEnabled, DEFAULT_URL } from "../addons/client";
import { normalizeAddonLink } from "../addons/urls";
import * as live from "../live/store";
import * as sports from "../sports/follow";
import { pullProgress } from "./mylistsHome";
import { get, put, drop } from "./state";
import { library, setLibrary } from "../lib/library";

const ORIGIN = "https://mylistsaddon.com";
const post = async (path: string, body: object) => {
  let r: Response;
  try { r = await fetch(ORIGIN + path, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) }); } catch { throw new Error("Could not reach My Lists. Check your network."); }
  const o = await r.json().catch(() => null);
  return { status: r.status, o };
};
const reason = (status: number) => (status >= 300 && status < 400 ? `mylistsaddon.com answered with a redirect (HTTP ${status}).` : `My Lists answered with an error (HTTP ${status}). Try again in a moment.`);

export interface Start { deviceCode: string; userCode: string }
/** The page to open on any device to approve the code. */
export const linkFor = (s: Start) => `${ORIGIN}/link?code=${encodeURIComponent(s.userCode)}`;

export const accountLink = () => get<string>("mylistsLink", "");
export const name = () => get<string>("mylistsName", "");
export const signedIn = () => !!accountLink();

export async function start(): Promise<Start> {
  const { status, o } = await post("/api/nuvio-tv/device/code", {});
  if (!o?.ok) throw new Error(reason(status));
  return { deviceCode: o.deviceCode, userCode: o.userCode };
}

/** Signs in with the account's username and key (or password) instead of approving on another device: the same claim the website's Link page makes. */
export async function claim(s: Start, username: string, key: string): Promise<void> {
  const { status, o } = await post("/api/nuvio-tv/device/claim", { userCode: s.userCode, creatorName: username.trim(), creatorKey: key });
  if (!o?.ok) throw new Error(o?.error || reason(status));
}

/** Checks every 3 seconds, for up to 10 minutes, until the code is approved. Resolves with the personal addon link and the account name, or null when it ran out or [stop] was called. */
export async function poll(s: Start, stopped: () => boolean): Promise<{ link: string; user: string } | null> {
  const end = Date.now() + 10 * 60_000;
  while (!stopped() && Date.now() < end) {
    try {
      const r = await fetch(`${ORIGIN}/api/nuvio-tv/device/poll?deviceCode=${encodeURIComponent(s.deviceCode)}`);
      if (r.status === 404) return null;
      const o = await r.json().catch(() => null);
      if (o?.status === "authenticated" && o.manifestUrl) return { link: o.manifestUrl, user: o.username || "" };
    } catch { /* try again */ }
    await new Promise((ok) => setTimeout(ok, 3000));
  }
  return null;
}

const parts = (u: string) => u.replace(/^https?:\/\//, "").split("/");
/** What My Lists wants as the device's id: the secret in /i/<secret>/tv/..., or the username in /<user>/tv/.... */
export const targetOf = (link: string) => { const p = parts(link); return p[1] === "i" ? p[2] ?? "" : p[1] ?? ""; };
/** Who the link belongs to, for display: a paired device's /i/<secret>/ link names nobody and is never shown. */
export const userOf = (link: string) => { const u = parts(link)[1]; return u && u !== "i" ? u : "your account"; };

/** Signing in swaps the default My Lists addon for the account's own link, so Home shows the owner's lists. */
export async function signIn(link: string, user: string) {
  removeAddon(DEFAULT_URL); addSaved(link);
  put("mylistsLink", link); put("mylistsName", user || userOf(link));
  await pull();
}

// ---- the addons on the account (what the app keeps in "setup"): the account's own link and the default addon are not shared, each device has its own ----
let applying = false;
const shared = (url: string) => url !== normalizeAddonLink(DEFAULT_URL).url && url !== normalizeAddonLink(accountLink()).url;
const setup = (action: "get" | "set", extra: object = {}) => post("/api/nuvio-tv/setup", { action, targetId: targetOf(accountLink()), ...extra });

/** Sends this device's addons to the account. Left unsent (and tried again later) if it fails. */
export async function pushSetup(): Promise<void> {
  if (!signedIn() || applying) return;
  put("mylistsSetupDirty", true);
  try {
    const { status, o } = await setup("set", {
      addons: installedUrls().filter((s) => shared(s.url)).map((s) => ({ url: s.url, on: s.enabled })),
      // Live TV lists go once this device has some or has joined with the account, so a device that never set any cannot empty the account's.
      ...(sports.hasAny() ? { prefs: sports.toPrefs() } : {}),   // the Sports follows, with the app's other settings kept as the account had them
      ...(live.touched() || live.playlists().length || live.epgs().length ? { live: { playlists: live.playlists(), epgs: live.epgs() } } : {}),
    });
    if (status >= 200 && status < 300) { put("mylistsSetupAt", Number(o?.updatedAt) || 0); put("mylistsSetupDirty", false); }
  } catch { /* sent with the next change or check */ }
}

/** Brings the account's addons in: the first time joined with this device's, after that the account's list wins when it is newer. Returns a short summary, or "". */
export async function pullSetup(): Promise<string> {
  if (!signedIn()) return "";
  if (get<boolean>("mylistsSetupDirty", false)) { await pushSetup(); return ""; }
  const { status, o } = await setup("get");
  if (status < 200 || status >= 300) return "";
  const at = Number(o?.updatedAt) || 0, last = get<number>("mylistsSetupAt", 0), first = last === 0;
  if (!first && at <= last) return "";
  const theirs: { url: string; on: boolean }[] = (Array.isArray(o?.addons) ? o.addons : []).filter((a: any) => a?.url).map((a: any) => ({ url: normalizeAddonLink(String(a.url)).url, on: a.on !== false }));
  let added = 0;
  const rl = o?.live, rp: live.Source[] | null = Array.isArray(rl?.playlists) ? rl.playlists.filter((x: any) => x?.url).map((x: any) => ({ name: String(x.name ?? ""), url: String(x.url) })) : null, re: string[] | null = Array.isArray(rl?.epgs) ? rl.epgs.map(String).filter(Boolean) : null;
  let liveSent = false, liveNote = "";
  const rpf = o?.prefs && typeof o.prefs === "object" ? (o.prefs as Record<string, unknown>) : null;
  if (rpf && Object.keys(rpf).length && (!first || !sports.hasAny())) sports.applyPrefs(rpf);
  else if (first && sports.hasAny()) liveSent = true;   // this device follows things the account does not: send them
  if (rp && re) {
    const mp = live.playlists(), me = live.epgs();
    const np = first ? [...rp, ...mp.filter((m) => !rp.some((r) => r.url === m.url))] : rp, ne = first ? [...re, ...me.filter((m) => !re.includes(m))] : re;
    if (JSON.stringify(np) !== JSON.stringify(mp) || JSON.stringify(ne) !== JSON.stringify(me)) { live.restore(np, ne); liveNote = np.length ? `${np.length} playlist${np.length === 1 ? "" : "s"}` : ""; }
    liveSent = first && (np.length !== rp.length || ne.length !== re.length);
  }
  applying = true;
  try {
    for (const t of theirs) { if (addSaved(t.url)) added++; setEnabled(t.url, t.on); }
    if (!first) for (const s of installedUrls()) if (shared(s.url) && !theirs.some((t) => t.url === s.url)) removeAddon(s.url);
  } finally { applying = false; }
  put("mylistsSetupAt", at);
  if (first && installedUrls().some((s) => shared(s.url) && !theirs.some((t) => t.url === s.url))) await pushSetup();   // this device had some the account did not: send the joined list
  else if (liveSent) await pushSetup();
  return [added ? `${added} addon${added === 1 ? "" : "s"}` : "", liveNote].filter(Boolean).join(", ");
}

export function signOut() {
  const l = accountLink(); if (l) removeAddon(l);
  addSaved(DEFAULT_URL);
  drop("mylistsLink", "mylistsName", "mylistsSyncedAt", "mylistsDirty", "mylistsSetupAt", "mylistsSetupDirty");
}

const items = (l: Meta[]) => l.map((m) => ({ id: m.id, type: m.type, name: m.name, poster: m.poster ?? "" }));
const lib = (action: "get" | "set", extra: object = {}) => post("/api/nuvio-tv/library", { action, targetId: targetOf(accountLink()), ...extra });

/** Sends the Library to the account. If it fails the list is marked unsent and goes with the next change or check. */
export async function push(): Promise<void> {
  if (!signedIn()) return;
  put("mylistsDirty", true);
  try { const { status, o } = await lib("set", { items: items(library()) }); if (status >= 200 && status < 300) { put("mylistsSyncedAt", Number(o?.updatedAt) || 0); put("mylistsDirty", false); } } catch { /* sent next time */ }
}

/** Brings the account's Watchlist in. The first time the two lists are joined; after that the newer side wins. Returns a short summary. */
export async function pull(): Promise<string> {
  if (!signedIn()) return "";
  const addons = await pullSetup().catch(() => "");
  const lib = await pullLibrary();
  const resumed = await pullProgress().catch(() => 0);
  return [addons, lib, resumed ? `${resumed} to continue` : ""].filter(Boolean).join(", ");
}

async function pullLibrary(): Promise<string> {
  if (!signedIn()) return "";
  if (get<boolean>("mylistsDirty", false)) { await push(); return "Library sent"; }
  const { status, o } = await lib("get");
  if (status < 200 || status >= 300) return "";
  const at = Number(o?.updatedAt) || 0, remote: any[] = Array.isArray(o?.items) ? o.items : [];
  if (o?.username) put("mylistsName", o.username);
  const theirs: Meta[] = remote.filter((r) => String(r.id).startsWith("tt")).map((r) => ({ id: r.id, type: r.type === "series" ? "series" : "movie", name: r.name || r.title || r.id, poster: r.poster || undefined, genres: [], cast: [], directors: [], writers: [], trailers: [], videos: [] }));
  const last = get<number>("mylistsSyncedAt", 0), mine = library();
  if (last === 0) { setLibrary([...mine, ...theirs.filter((t) => !mine.some((m) => m.id === t.id))], false); await push(); return "Library joined"; }
  if (at > last) { setLibrary(theirs, false); put("mylistsSyncedAt", at); return "Library updated"; }
  return "Up to date";
}
