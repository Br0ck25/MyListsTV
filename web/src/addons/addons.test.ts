import { describe, expect, it } from "vitest";
import { catalogUrl, normalizeAddonLink, streamUrl } from "./urls";
import { parseManifest, parseMetas, parseStreams } from "./parse";
import { playsInBrowser, resolution, sizeBytes, sorted } from "./rank";

describe("urls", () => {
  it("builds catalog urls with extras and keeps the colon in episode ids", () => {
    expect(catalogUrl("https://a.b", "movie", "top")).toBe("https://a.b/catalog/movie/top.json");
    expect(catalogUrl("https://a.b", "movie", "top", { search: "the matrix", skip: 20 })).toBe("https://a.b/catalog/movie/top/search=the%20matrix&skip=20.json");
    expect(streamUrl("https://a.b", "series", "tt1:2:3")).toBe("https://a.b/stream/series/tt1:2:3.json");
  });
  it("turns an addon link into a base", () => {
    expect(normalizeAddonLink("stremio://x.y/abc/manifest.json")).toEqual({ url: "https://x.y/abc/manifest.json", base: "https://x.y/abc" });
    expect(normalizeAddonLink("x.y/abc/manifest.json?k=1").base).toBe("https://x.y/abc");
  });
});

describe("parse", () => {
  it("reads catalogs, search and genres from a manifest", () => {
    const m = parseManifest({ id: "i", name: "N", resources: ["catalog", { name: "stream", types: ["movie"] }], types: ["movie"], catalogs: [{ type: "movie", id: "a", name: "A", extra: [{ name: "search" }, { name: "genre", options: ["Drama"], isRequired: true }] }] });
    expect(m.resources).toEqual(["catalog", "stream"]);
    expect(m.catalogs[0]).toMatchObject({ supportsSearch: true, searchRequired: false, genreRequired: true, genres: ["Drama"] });
  });
  it("reads metas and drops ones with no name", () => {
    const l = parseMetas({ metas: [{ id: "tt1", type: "movie", name: "X", poster: "p", genres: ["A"] }, { id: "tt2", type: "movie" }] });
    expect(l).toHaveLength(1); expect(l[0].poster).toBe("p");
  });
  it("reads streams, keeps torrents, and sizes and resolutions from text", () => {
    const l = parseStreams({ streams: [{ name: "[RD+] 4K", title: "Movie 2160p 12.5 GB HDR", url: "https://x/y.mkv" }, { infoHash: "abc", title: "t" }, { title: "none" }] }, "Add", "u");
    expect(l).toHaveLength(2);
    expect(l[0]).toMatchObject({ resolution: 2160, cached: true, hdr: true }); expect(l[0].sizeBytes).toBe(Math.round(12.5 * 1_073_741_824));
    expect(l[1].url).toBeUndefined();
  });
});

describe("rank", () => {
  it("reads quality out of text", () => { expect(resolution("Movie.1080p.WEB")).toBe(1080); expect(resolution("x")).toBe(0); expect(sizeBytes("700 MB")).toBe(700 * 1_048_576); });
  const s = (o: Partial<Parameters<typeof parseStreams>[0]> & Record<string, unknown>) => parseStreams({ streams: [o] }, "a", "u")[0];
  it("tells what a browser can play", () => {
    expect(playsInBrowser(s({ url: "https://x/a.mp4", title: "a" }))).toBe("yes");
    expect(playsInBrowser(s({ url: "https://x/a.mkv", title: "a" }))).toBe("maybe");
    expect(playsInBrowser(s({ infoHash: "h", title: "a" }))).toBe("no");
    expect(playsInBrowser(s({ url: "https://x/a.mp4", title: "a", behaviorHints: { notWebReady: true } }))).toBe("no");
  });
  it("puts cached first, over-cap last, unplayable at the end, and keeps the addons' own order otherwise", () => {
    const a = s({ url: "https://x/1.mp4", name: "one 1080p" }), b = s({ url: "https://x/2.mp4", name: "[RD+] 720p" }), c = s({ url: "https://x/3.mp4", name: "three 2160p" }), t = s({ infoHash: "h", name: "torrent" });
    expect(sorted([a, t, c, b], 1080).map((x) => x.name)).toEqual(["[RD+] 720p", "one 1080p", "three 2160p", "torrent"]);
  });
});
