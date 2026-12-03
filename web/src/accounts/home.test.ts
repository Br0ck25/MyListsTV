import { beforeEach, expect, it, vi } from "vitest";
import { put } from "./state";
import { airing, cover, parseCollections, pullProgress } from "./mylistsHome";
import { continueWatching } from "../lib/library";

beforeEach(() => { localStorage.clear(); vi.restoreAllMocks(); put("mylistsLink", "https://mylistsaddon.com/james/tv/manifest.json"); });

it("brings in the account's Continue Watching (with next-up episodes) and Airing Next", async () => {
  const future = new Date(Date.now() + 3 * 86_400_000).toISOString().slice(0, 10);
  vi.stubGlobal("fetch", vi.fn(async () => new Response(JSON.stringify({
    items: [{ id: "tt1", type: "series", season: 2, episode: 5, showTitle: "Show", name: "Ep", poster: "p", positionMs: 600000, durationMs: 3000000, watchedAt: 5 }, { id: "tt2", type: "series", season: 1, episode: 2, name: "Next Show", poster: "q" }],
    airing: [{ id: "tt3", name: "Soon", season: 4, episode: 8, airDate: future, premiere: true }, { id: "tt4", name: "Old", season: 1, episode: 1, airDate: "2020-01-01" }],
  }))));
  expect(await pullProgress()).toBe(2);
  const c = continueWatching();
  expect(c.find((p) => p.id === "tt1")).toMatchObject({ videoId: "tt1:2:5", positionSec: 600, durationSec: 3000, name: "Show" });
  expect(c.find((p) => p.id === "tt2")).toMatchObject({ durationSec: 0, season: 1, episode: 2 });
  expect(airing().map((a) => a.id)).toEqual(["tt3"]);
});

it("reads the account's collections like the app", () => {
  const list = parseCollections({ collections: [
    { id: "c1", title: "Streaming Services", own: true, folders: [{ id: "f1", title: "Netflix", coverImageUrl: "/api/channel-poster?x=1", catalogSources: [{ addonId: "a", catalogId: "top", name: "Top", type: "movie" }] }, { id: "f2", title: "Empty", catalogSources: [] }, { id: "f3", title: "Hid", hidden: true, catalogSources: [{ catalogId: "z" }] }] },
    { id: "c2", title: "Hidden", hidden: true, folders: [] }] });
  expect(list).toHaveLength(1); expect(list[0].folders.map((f) => f.id)).toEqual(["f1"]);
  expect(list[0].folders[0].cover).toBe("https://mylistsaddon.com/api/channel-poster?x=1&format=landscape");
  expect(cover("https://x/y.png")).toBe("https://x/y.png");
});
