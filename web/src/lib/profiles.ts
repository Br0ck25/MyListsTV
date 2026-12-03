import type { Meta } from "../addons/types";
import { activeProfile, load, save, setProfile } from "./storage";

export interface Profile { id: string; name: string; kids: boolean; avatar?: string }

const list = (): Profile[] => load<Profile[]>("profiles", [{ id: "p1", name: "Main", kids: false }], true);
export const all = list;
export const active = (): Profile => list().find((p) => p.id === activeProfile()) ?? list()[0];
export const switchTo = (id: string) => setProfile(id);

export function add(name: string, kids: boolean, avatar = ""): string {
  let stamp = Date.now(); while (list().some((p) => p.id === "p" + stamp)) stamp++;
  const id = "p" + stamp;
  save("profiles", [...list(), { id, name: name.trim() || "Profile", kids, avatar }], true);
  return id;
}
export function update(id: string, name: string, kids: boolean, avatar = "") { save("profiles", list().map((p) => (p.id === id ? { ...p, name: name.trim() || p.name, kids, avatar } : p)), true); }

/** Removes a profile and what it kept (its addons, Library, history and sign-ins). The first profile, "Main", cannot be removed. */
export function remove(id: string) {
  if (id === "p1" || list().length <= 1) return;
  save("profiles", list().filter((p) => p.id !== id), true);
  for (const k of Object.keys(localStorage)) if (k.endsWith("_" + id)) localStorage.removeItem(k);
  if (activeProfile() === id) setProfile("p1");
}

const blockedGenres = new Set(["horror", "thriller", "crime", "war"]);
const blockedRatings = new Set(["R", "NC-17", "TV-MA", "18", "X"]);
/** A kids profile hides titles whose genres or rating are for adults (a title with neither is let through, as on Android). */
export const allows = (m: Pick<Meta, "genres" | "certification">): boolean => !active().kids || (!(m.genres ?? []).some((g) => blockedGenres.has(g.toLowerCase())) && !blockedRatings.has((m.certification ?? "").toUpperCase()));

// ---- who is watching: asked at start, and again when the app has been left for a while ----
export const timeoutMin = (): number => load<number>("profileTimeoutMin", 30, true);
export const setTimeoutMin = (m: number) => save("profileTimeoutMin", m, true);
export const markLeft = () => save("profileLeftAt", Date.now(), true);
/** True when there is more than one profile and the app was left longer than the timeout. */
export function idleExpired(): boolean {
  const left = load<number>("profileLeftAt", 0, true), m = timeoutMin();
  return list().length > 1 && m > 0 && left > 0 && Date.now() - left > m * 60_000;
}
const hues = [212, 340, 28, 150, 270, 190, 50, 0];
export const hueOf = (p: Profile) => hues[[...p.id].reduce((a, c) => a + c.charCodeAt(0), 0) % hues.length];
