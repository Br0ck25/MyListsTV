import { expect, it } from "vitest";
import { gzipSync } from "node:zlib";
import { readGuide, time, nowOf, nextOf } from "./xmltv";
import type { Channel } from "./m3u";

const ch = (name: string, epgId = ""): Channel => ({ key: `${epgId}|${name}`, number: 1, name, group: "", url: "u", epgId, playlist: "P" });
const stream = (bytes: Uint8Array, size = 40) => new ReadableStream<Uint8Array>({ start(c) { for (let i = 0; i < bytes.length; i += size) c.enqueue(bytes.slice(i, i + size)); c.close(); } });
const now = Date.UTC(2026, 11, 3, 12, 0, 0);
const XML = `<?xml version="1.0"?><tv><channel id="bbc1.uk"><display-name>BBC One</display-name></channel><channel id="x9"><display-name>Plain Channel</display-name></channel>
<programme start="20261203110000 +0000" stop="20261203123000 +0000" channel="bbc1.uk"><title>News &amp; Weather</title><desc>All the news</desc><category>News</category></programme>
<programme start="20261203123000 +0000" stop="20261203133000 +0000" channel="bbc1.uk"><title><![CDATA[Quiz]]></title></programme>
<programme start="20261203090000 +0100" stop="20261203130000 +0100" channel="x9"><title>By name</title></programme>
<programme start="20261201000000 +0000" stop="20261201010000 +0000" channel="bbc1.uk"><title>Long ago</title></programme>
<programme start="20261203120000 +0000" stop="20261203130000 +0000" channel="other"><title>Not mine</title></programme></tv>`;

it("reads zones", () => { expect(time("20261203110000 +0100")).toBe(Date.UTC(2026, 11, 3, 10, 0, 0)); expect(time("bad")).toBe(0); });

for (const gz of [false, true]) it(`keeps the programmes of the playlist's channels in the window${gz ? " from a gzip file" : ""}, in small pieces`, async () => {
  const raw = new TextEncoder().encode(XML), bytes = gz ? new Uint8Array(gzipSync(raw)) : raw;
  const map = await readGuide(stream(bytes), [ch("BBC One", "bbc1.uk"), ch("Plain Channel")], now - 3600_000, now + 3600_000 * 24);
  const bbc = map.get("bbc1.uk|BBC One")!;
  expect(bbc.map((p) => p.title)).toEqual(["News & Weather", "Quiz"]);
  expect(nowOf(bbc, now)?.title).toBe("News & Weather"); expect(nextOf(bbc, now)?.title).toBe("Quiz");
  expect(bbc[0]).toMatchObject({ desc: "All the news", category: "News" });
  expect(map.get("|Plain Channel")!.map((p) => p.title)).toEqual(["By name"]);   // no tvg-id: found by the guide's own name
  expect([...map.keys()].length).toBe(2);
});
