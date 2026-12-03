import { beforeEach, describe, expect, it, vi } from "vitest";
import { merge } from "./merge";
import { entryOf as stremioEntry, signIn as stremioSignIn, signedIn as stremioIn, pull as stremioPull, signOut as stremioOut } from "./stremio";
import { entryOf as nuvioEntry } from "./nuvio";
import { targetOf, userOf } from "./mylists";
import { library, setLibrary } from "../lib/library";
import { installedUrls } from "../addons/client";
import { dump } from "../test-setup";

describe("merge (the same rule as the Android app)", () => {
  it("joins both lists the first time and removes nothing", () => {
    const m = merge(["a", "b"], ["b", "c"], null);
    expect(m.library).toEqual(["c", "a", "b"]); expect([...m.addRemote]).toEqual(["a"]); expect(m.removeRemote.size).toBe(0);
  });
  it("does on one side what was done on the other since the last sync", () => {
    const m = merge(["a", "d"], ["a", "b"], new Set(["a", "b", "c"]));   // here: b and c removed, d added. account: c removed
    expect(m.library).toEqual(["a", "d"]); expect([...m.addRemote]).toEqual(["d"]); expect([...m.removeRemote]).toEqual(["b"]);
    const n = merge(["a", "b"], ["a", "b"], new Set(["a", "b", "x"]));
    expect(n.library).toEqual(["a", "b"]);
  });
  it("does not bring back a title the viewer took off here", () => {
    const m = merge(["a"], ["a", "b"], new Set(["a", "b"]));
    expect(m.library).toEqual(["a"]); expect([...m.removeRemote]).toEqual(["b"]);
  });
  it("brings in what was added in the account, and takes off what was removed there", () => {
    const m = merge(["a", "b"], ["a", "c"], new Set(["a", "b"]));
    expect(m.library).toEqual(["c", "a"]); expect(m.addRemote.size).toBe(0); expect(m.removeRemote.size).toBe(0);
  });
});

describe("what the accounts say about where things stopped", () => {
  it("reads a Stremio record", () => {
    const e = stremioEntry({ _id: "tt1", type: "series", name: "S", poster: "p", state: { timeOffset: 600000, duration: 2400000, video_id: "tt1:2:3", lastWatched: "2026-01-01T00:00:00.000Z" } })!;
    expect(e).toMatchObject({ id: "tt1", season: 2, episode: 3, positionSec: 600, durationSec: 2400, videoId: "tt1:2:3" });
    expect(stremioEntry({ _id: "tt1", type: "movie", state: { timeOffset: 2300000, duration: 2400000 } })).toBeNull();   // nearly done
    expect(stremioEntry({ _id: "xyz", type: "movie", state: { timeOffset: 1, duration: 9999999 } })).toBeNull();      // not a title
  });
  it("reads a Nuvio progress row", () => {
    const e = nuvioEntry({ content_id: "tt9", content_type: "series", season: 1, episode: 4, position: 300000, duration: 3000000, last_watched: 5 }, { name: "N", poster: "p" })!;
    expect(e).toMatchObject({ id: "tt9", name: "N", season: 1, episode: 4, videoId: "tt9:1:4", positionSec: 300 });
    expect(nuvioEntry({ content_id: "tt9", content_type: "movie", position: 0, duration: 3000000 })).toBeNull();
  });
});

describe("My Lists links", () => {
  it("finds who a link belongs to and never shows a device secret", () => {
    expect(targetOf("https://mylistsaddon.com/jim/tv/manifest.json")).toBe("jim");
    expect(targetOf("https://mylistsaddon.com/i/SECRET/tv/manifest.json")).toBe("SECRET");
    expect(userOf("https://mylistsaddon.com/jim/tv/manifest.json")).toBe("jim");
    expect(userOf("https://mylistsaddon.com/i/SECRET/tv/manifest.json")).toBe("your account");
  });
});

describe("Stremio sign-in and the first pull", () => {
  beforeEach(() => { localStorage.clear(); vi.restoreAllMocks(); });
  const answer = (result: unknown) => new Response(JSON.stringify({ result }));
  it("keeps only the session key, never the password, and brings in the addons and Library", async () => {
    setLibrary([{ id: "tt1", type: "movie", name: "Mine", genres: [], cast: [], directors: [], writers: [], trailers: [], videos: [] }], false);
    const calls: string[] = [];
    vi.stubGlobal("fetch", vi.fn(async (url: string, init: RequestInit) => {
      calls.push(url.split("/api/")[1]);
      const body = JSON.parse(String(init.body));
      if (url.endsWith("/login")) return answer({ authKey: "KEY", user: {} });
      if (url.endsWith("addonCollectionGet")) return answer({ addons: [{ transportUrl: "https://x.y/a/manifest.json" }, { transportUrl: "http://127.0.0.1:11470/manifest.json" }] });
      if (url.endsWith("datastoreGet")) return answer([{ _id: "tt2", type: "series", name: "Theirs", poster: "p", removed: false, temp: false, _mtime: "2026-01-02T00:00:00.000Z", state: {} }]);
      if (url.endsWith("datastorePut")) { expect(body.changes[0]._id).toBe("tt1"); return answer({ success: true }); }
      throw new Error("unexpected " + url);
    }));
    await stremioSignIn("me@x.y", "secret");
    expect(stremioIn()).toBe(true);
    expect(dump()).not.toContain("secret");
    const summary = await stremioPull();
    expect(summary).toContain("1 addon"); expect(summary).toContain("Library updated");
    expect(library().map((m) => m.id)).toEqual(["tt2", "tt1"]);
    expect(installedUrls().some((s) => s.url === "https://x.y/a/manifest.json")).toBe(true);
    expect(installedUrls().some((s) => s.url.includes("127.0.0.1"))).toBe(false);
    expect(calls).toContain("datastorePut");
    stremioOut(); expect(stremioIn()).toBe(false);
  });
  it("says Stremio's own words when it refuses", async () => {
    vi.stubGlobal("fetch", vi.fn(async () => new Response(JSON.stringify({ error: { message: "Wrong passphrase" } }))));
    await expect(stremioSignIn("a@b.c", "x")).rejects.toThrow("Wrong passphrase");
  });
});
