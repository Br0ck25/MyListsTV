/** One place for what the app keeps in the browser. Keys carry the active profile so each profile has its own addons, Library and history. */
let profile = localStorage.getItem("profile") || "p1";
export const activeProfile = () => profile;
export function setProfile(id: string) { profile = id; localStorage.setItem("profile", id); }

const k = (key: string, global: boolean) => (global || profile === "p1" ? key : `${key}_${profile}`);
export function load<T>(key: string, fallback: T, global = false): T {
  try { const s = localStorage.getItem(k(key, global)); return s == null ? fallback : (JSON.parse(s) as T); } catch { return fallback; }
}
export function save(key: string, value: unknown, global = false) { localStorage.setItem(k(key, global), JSON.stringify(value)); }
export function remove(key: string, global = false) { localStorage.removeItem(k(key, global)); }
