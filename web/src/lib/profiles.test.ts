import { beforeEach, describe, expect, it } from "vitest";
import * as profiles from "./profiles";
import { activeProfile, load, save, setProfile } from "./storage";

describe("profiles", () => {
  beforeEach(() => { localStorage.clear(); setProfile("p1"); });
  it("starts with Main and keeps each profile's data apart", () => {
    expect(profiles.all().map((p) => p.name)).toEqual(["Main"]);
    save("library", ["main"]);
    const id = profiles.add("Sam", true);
    profiles.switchTo(id);
    expect(activeProfile()).toBe(id);
    expect(load("library", [])).toEqual([]);
    save("library", ["sam"]);
    profiles.switchTo("p1");
    expect(load("library", [])).toEqual(["main"]);
  });
  it("removes a profile with what it kept, but never Main", () => {
    const id = profiles.add("Sam", false); profiles.switchTo(id); save("library", ["x"]); save("acct_stremio", { authKey: "k" });
    profiles.remove(id);
    expect(activeProfile()).toBe("p1");
    expect(profiles.all()).toHaveLength(1);
    expect(Object.keys(localStorage).some((k) => k.endsWith("_" + id))).toBe(false);
    profiles.remove("p1"); expect(profiles.all()).toHaveLength(1);
  });
  it("hides adult titles on a kids profile only", () => {
    const adult = { genres: ["Horror"], certification: undefined }, rated = { genres: [], certification: "TV-MA" }, fine = { genres: ["Animation"], certification: "G" };
    expect(profiles.allows(adult)).toBe(true);
    profiles.switchTo(profiles.add("Kid", true));
    expect(profiles.allows(adult)).toBe(false); expect(profiles.allows(rated)).toBe(false); expect(profiles.allows(fine)).toBe(true);
  });
  it("asks who is watching again only after the timeout and only with several profiles", () => {
    profiles.markLeft(); expect(profiles.idleExpired()).toBe(false);
    profiles.add("Sam", false);
    save("profileLeftAt", Date.now() - 31 * 60_000, true); expect(profiles.idleExpired()).toBe(true);
    save("profileLeftAt", Date.now() - 10 * 60_000, true); expect(profiles.idleExpired()).toBe(false);
    profiles.setTimeoutMin(0); save("profileLeftAt", Date.now() - 999 * 60_000, true); expect(profiles.idleExpired()).toBe(false);
  });
});
