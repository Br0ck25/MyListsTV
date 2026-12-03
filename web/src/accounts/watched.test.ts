import { beforeEach, describe, expect, it, vi } from "vitest";
import { deflateSync, inflateSync } from "node:zlib";
import { after, delta } from "./syncmath";
import * as bits from "./bits";
import { watchedByTitleOf } from "./nuvio";
import { markWatched, reportProgress, signIn } from "./stremio";
import { setWatched, watchedMarks } from "../lib/library";

describe("watched marks follow the same rule as Android", () => {
  it("joins the first time and removes nothing", () => {
    const d = delta(new Set(["a"]), new Set(["b"]), null);
    expect([...d.localAdd]).toEqual(["b"]); expect([...d.remoteAdd]).toEqual(["a"]); expect(d.localRemove.size + d.remoteRemove.size).toBe(0);
  });
  it("does on one side what was done on the other since the last sync", () => {
    const d = delta(new Set(["a", "c"]), new Set(["a", "b"]), new Set(["a", "b"]));   // here: b unmarked, c marked. account: unchanged
    expect([...d.remoteRemove]).toEqual(["b"]); expect([...d.remoteAdd]).toEqual(["c"]); expect(d.localAdd.size).toBe(0);
    expect([...after(new Set(["a", "c"]), d)].sort()).toEqual(["a", "c"]);
  });
});

describe("Stremio's watched text", () => {
  const ids = ["tt1:1:1", "tt1:1:2", "tt1:1:3", "tt1:2:1"];
  it("is written zlib-compressed with the last watched video as its anchor, and read back", async () => {
    const text = await bits.write(new Set(["tt1:1:1", "tt1:1:3"]), ids);
    expect(text.startsWith("tt1:1:3:3:")).toBe(true);
    const raw = inflateSync(Buffer.from(text.split(":").pop()!, "base64"));
    expect(raw[0]).toBe(0b101);
    expect([...(await bits.watchedIds(text, ids))].sort()).toEqual(["tt1:1:1", "tt1:1:3"]);
  });
  it("reads text another app wrote, and lines it up when the show grew", async () => {
    const other = `tt1:1:2:2:${deflateSync(Buffer.from([0b11])).toString("base64")}`;   // first two videos watched, 2 videos long
    expect([...(await bits.watchedIds(other, ["tt1:1:1", "tt1:1:2"]))]).toEqual(["tt1:1:1", "tt1:1:2"]);
    expect([...(await bits.watchedIds(other, ["tt1:1:1", "tt1:1:2", "tt1:1:3"]))].sort()).toEqual(["tt1:1:1", "tt1:1:2"]);
    expect((await bits.watchedIds(other, ["x"])).size).toBe(0);
    expect((await bits.watchedIds("garbage", ids)).size).toBe(0);
  });
});

describe("Nuvio watched rows", () => {
  it("are grouped by title", () => {
    const m = watchedByTitleOf([{ content_id: "tt1", season: 1, episode: 2 }, { content_id: "tt1", season: 1, episode: 3 }, { content_id: "tt9" }, { content_id: "bad" }]);
    expect([...m.get("tt1")!]).toEqual(["tt1:1:2", "tt1:1:3"]); expect([...m.get("tt9")!]).toEqual(["tt9"]); expect(m.has("bad")).toBe(false);
  });
});

describe("marks and progress made here go to Stremio", () => {
  beforeEach(() => { localStorage.clear(); vi.restoreAllMocks(); });
  it("writes a movie mark and a resume point, and keeps the local marks by title", async () => {
    const puts: any[] = [];
    vi.stubGlobal("fetch", vi.fn(async (url: string, init: RequestInit) => {
      const body = JSON.parse(String(init.body)), r = (x: unknown) => new Response(JSON.stringify({ result: x }));
      if (url.endsWith("/login")) return r({ authKey: "K" });
      if (url.endsWith("datastoreGet")) return r([]);
      if (url.endsWith("datastorePut")) { puts.push(...body.changes); return r({ success: true }); }
      throw new Error("unexpected " + url);
    }));
    await signIn("a@b.c", "x");
    await markWatched({ metaId: "tt5", type: "movie", season: -1, episode: -1, watched: true }, { name: "Film" });
    expect(puts[0]).toMatchObject({ _id: "tt5", removed: true, temp: true }); expect(puts[0].state.timesWatched).toBe(1);
    await reportProgress({ id: "tt6", type: "movie", name: "Other", videoId: "tt6", season: -1, episode: -1, positionSec: 600, durationSec: 6000, at: 1 }, true);
    expect(puts[1].state).toMatchObject({ video_id: "tt6", timeOffset: 600000, duration: 6000000 });
    setWatched("tt1:1:2", true, false); setWatched("tt1:1:3", true, false); setWatched("tt9", true, false);
    expect([...watchedMarks("tt1")].sort()).toEqual(["tt1:1:2", "tt1:1:3"]);
    setWatched("tt1:1:2", false, false); expect([...watchedMarks("tt1")]).toEqual(["tt1:1:3"]);
  });
});
