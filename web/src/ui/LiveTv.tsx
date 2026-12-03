import { useEffect, useMemo, useState } from "preact/hooks";
import type { Meta, StreamItem } from "../addons/types";
import { loadChannels, loadGuide, playlists, favourites, toggleFavourite, proxied, webAddress, type Loaded } from "../live/store";
import type { Channel } from "../live/m3u";
import { setPlay } from "../lib/session";
import { Icon } from "./Icon";
import { nowOf, nextOf, type Programme } from "../live/xmltv";

const stream = (c: Channel, url: string, label: string): StreamItem => ({ addonName: label, addonUrl: "", url, name: c.name, title: c.name, filename: url.split("?")[0], resolution: 0, sizeBytes: 0, cached: false, hdr: false, headers: {}, notWebReady: false });

/** Plays a channel: its own address first when a page may use it (https), then through our proxy, which handles plain http and servers without CORS. */
export function playChannel(c: Channel, all: Channel[]) {
  const web = webAddress(c.url);
  const streams = [...(/^https:/i.test(web) ? [stream(c, web, c.playlist)] : []), stream(c, proxied(web, c.userAgent), c.playlist)];
  const meta = { id: "live:" + c.key, type: "tv", name: c.name, poster: c.logo, genres: [], cast: [], directors: [], writers: [], trailers: [], videos: [] } as unknown as Meta;
  setPlay({ meta, videoId: meta.id, season: -1, episode: -1, streams, index: 0, resumeSec: 0 });
  void all;
  location.hash = "#/watch";
}

export function LiveTv() {
  const [data, setData] = useState<Loaded | null>(null);
  const [group, setGroup] = useState("");
  const [q, setQ] = useState("");
  const [favs, setFavs] = useState(favourites());
  const [guide, setGuide] = useState<Map<string, Programme[]>>(new Map());
  useEffect(() => { loadChannels().then((d) => { setData(d); void loadGuide(d, setGuide); }); }, []);
  const clock = (t: number) => new Date(t).toLocaleTimeString([], { hour: "numeric", minute: "2-digit" });
  const groups = useMemo(() => [...new Set((data?.channels ?? []).map((c) => c.group).filter(Boolean))], [data]);
  const shown = useMemo(() => (data?.channels ?? []).filter((c) => (group === "★" ? favs.has(c.key) : !group || c.group === group) && (!q.trim() || c.name.toLowerCase().includes(q.trim().toLowerCase()))), [data, group, q, favs]);

  if (playlists().length === 0) return <main><div class="empty"><Icon name="tv" size={48} /><h1>Live TV</h1><p class="note">Add a playlist to watch live channels.</p><a class="pillb on" href="#/settings/live">Add a playlist</a></div></main>;
  if (!data) return <main><p class="note">Loading channels…</p></main>;
  return (
    <main>
      <input class="search" type="search" placeholder="Search channels" value={q} onInput={(e) => setQ((e.target as HTMLInputElement).value)} />
      {data.errors.map((e) => <p class="note bad" key={e}>{e}</p>)}
      <div class="chips">
        {["", ...(favs.size ? ["★"] : []), ...groups].map((g) => <button key={g} class={"pillb" + (group === g ? " on" : "")} onClick={() => setGroup(g)}>{g === "" ? "All" : g === "★" ? "Favourites" : g}</button>)}
      </div>
      {data.channels.length === 0 && data.errors.length === 0 && <p class="note">The playlist has no channels.</p>}
      <ul class="chlist">
        {shown.slice(0, 400).map((c) => (
          <li key={c.key}>
            <button class="ch" onClick={() => playChannel(c, shown)}>
              <span class="logo">{c.logo ? <img src={c.logo} alt="" loading="lazy" referrerpolicy="no-referrer" /> : <Icon name="tv" size={24} />}</span>
              <span class="chname"><b>{c.name}</b>{(() => { const l = guide.get(c.key), n = nowOf(l), x = nextOf(l); return n ? <><small class="now">{n.title}</small><i class="prog"><b style={{ width: Math.min(100, Math.round(((Date.now() - n.start) / (n.stop - n.start)) * 100)) + "%" }} /></i>{x && <small>{clock(x.start)} · {x.title}</small>}</> : <small>{c.group || c.playlist}</small>; })()}</span>
              <span class="chno">{c.number}</span>
            </button>
            <button class="fav" aria-label={favs.has(c.key) ? "Remove from favourites" : "Add to favourites"} onClick={() => { toggleFavourite(c.key); setFavs(favourites()); }}><Icon name={favs.has(c.key) ? "bookmark" : "add"} size={22} /></button>
          </li>
        ))}
      </ul>
      {shown.length > 400 && <p class="note">Showing the first 400 of {shown.length}. Search or pick a group to narrow it down.</p>}
    </main>
  );
}
