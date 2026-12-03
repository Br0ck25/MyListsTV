import { beforeEach, expect, it, vi } from "vitest";
import { parse, headerGuides } from "./m3u";
import { playlists, epgs, webAddress, xtream } from "./store";
import { put } from "../accounts/state";
import { pullSetup } from "../accounts/mylists";
// @ts-expect-error the proxy is plain JavaScript run by Cloudflare
import { onRequest } from "../../functions/api/proxy.js";

const M3U = `#EXTM3U url-tvg="http://g.example/guide.xml.gz, http://h.example/g.xml"
#EXTINF:-1 tvg-id="bbc1.uk" tvg-chno="101" tvg-logo="http://l/x.png" group-title="News",BBC One
#EXTVLCOPT:http-user-agent=Special/1.0
http://s.example/bbc1.m3u8
#EXTINF:-1,Plain Channel
#EXTGRP:Misc
https://s.example/plain.ts
`;

const withUrl = (r: Response, url: string) => Object.defineProperty(r, "url", { value: url });

beforeEach(() => { localStorage.clear(); vi.restoreAllMocks(); });

it("reads an M3U playlist like the app", () => {
  const c = parse(M3U, "P");
  expect(c).toHaveLength(2);
  expect(c[0]).toMatchObject({ name: "BBC One", number: 101, group: "News", epgId: "bbc1.uk", logo: "http://l/x.png", userAgent: "Special/1.0", url: "http://s.example/bbc1.m3u8" });
  expect(c[1]).toMatchObject({ name: "Plain Channel", number: 2, group: "Misc", url: "https://s.example/plain.ts" });
  expect(headerGuides(M3U)).toEqual(["http://g.example/guide.xml.gz", "http://h.example/g.xml"]);
});

it("turns an Xtream .ts channel into the .m3u8 a browser plays, and Xtream logins add a playlist and a guide", () => {
  expect(webAddress("http://h:8080/live/u/p/123.ts")).toBe("http://h:8080/live/u/p/123.m3u8");
  expect(webAddress("http://h:8080/u/p/123.ts")).toBe("http://h:8080/u/p/123.m3u8");
  expect(webAddress("http://x/y.m3u8")).toBe("http://x/y.m3u8");
  xtream("host:8080", "u", "p w");
  expect(playlists()[0].url).toBe("http://host:8080/get.php?username=u&password=p%20w&type=m3u_plus&output=ts");
  expect(epgs()[0]).toBe("http://host:8080/xmltv.php?username=u&password=p%20w");
});

it("brings the account's Live TV lists in", async () => {
  put("mylistsLink", "https://mylistsaddon.com/james/tv/manifest.json");
  vi.stubGlobal("fetch", vi.fn(async () => new Response(JSON.stringify({ updatedAt: 2, addons: [], live: { playlists: [{ name: "Mine", url: "http://p.example/a.m3u" }], epgs: ["http://p.example/g.xml"] } }))));
  expect(await pullSetup()).toContain("1 playlist");
  expect(playlists()).toEqual([{ name: "Mine", url: "http://p.example/a.m3u" }]); expect(epgs()).toEqual(["http://p.example/g.xml"]);
});

it("the proxy refuses other sites and private addresses, and rewrites HLS playlists to come back through it", async () => {
  const req = (url: string, h: Record<string, string> = {}) => new Request("https://tv.example/api/proxy?url=" + encodeURIComponent(url), { headers: h });
  expect((await onRequest({ request: req("http://s/x.m3u8", { Origin: "https://evil.example" }) })).status).toBe(403);
  expect((await onRequest({ request: req("http://192.168.1.5/x.m3u8") })).status).toBe(400);
  expect((await onRequest({ request: req("http://localhost/x") })).status).toBe(400);
  expect((await onRequest({ request: req("file:///etc/passwd") })).status).toBe(400);
  vi.stubGlobal("fetch", vi.fn(async () => withUrl(new Response("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"k.key\"\n#EXTINF:4,\nseg1.ts\nhttp://other/seg2.ts\n", { headers: { "Content-Type": "application/vnd.apple.mpegurl" } }), "http://s.example/live/a.m3u8")));
  const r = await onRequest({ request: req("http://s.example/live/a.m3u8", { Origin: "https://tv.example" }) });
  const t = await r.text();
  expect(t).toContain("https://tv.example/api/proxy?url=" + encodeURIComponent("http://s.example/live/seg1.ts"));
  expect(t).toContain("https://tv.example/api/proxy?url=" + encodeURIComponent("http://other/seg2.ts"));
  expect(t).toContain(`URI="https://tv.example/api/proxy?url=${encodeURIComponent("http://s.example/live/k.key")}"`);
});
