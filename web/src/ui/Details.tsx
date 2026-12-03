import { useEffect, useMemo, useState } from "preact/hooks";
import type { Addon, Meta, StreamItem, Video } from "../addons/types";
import { meta as loadMeta, streams as loadStreams } from "../addons/client";
import { playsInBrowser, sorted } from "../addons/rank";
import { inLibrary, progressFor, setWatched, toggleLibrary, watchedOf } from "../lib/library";
import { cache, setPlay } from "../lib/session";
import { load } from "../lib/storage";
import { Icon } from "./Icon";

const released = (v: Video) => !v.released || Date.parse(v.released) <= Date.now();

export function Details({ addons, type, id }: { addons: Addon[]; type: string; id: string }) {
  const [m, setM] = useState<Meta | null>(cache.get(type + "/" + id) ?? null);
  const [season, setSeason] = useState<number | null>(null);
  const [saved, setSaved] = useState(inLibrary(id));
  const [picking, setPicking] = useState<{ v: Video | null; list: StreamItem[]; done: boolean } | null>(null);
  const [trailer, setTrailer] = useState(false);
  const [, bump] = useState(0);

  useEffect(() => { let live = true; loadMeta(addons, type, id, cache.get(type + "/" + id)).then((x) => live && x && setM(x)); return () => { live = false; }; }, [addons, type, id]);

  const episodes = useMemo(() => (m?.videos ?? []).filter((v) => v.season > 0 || m?.type === "series").sort((a, b) => a.season - b.season || a.episode - b.episode), [m]);
  const seasons = useMemo(() => [...new Set(episodes.map((v) => v.season))], [episodes]);
  const seen = progressFor(id);
  const next = useMemo(() => {
    if (!episodes.length) return null;
    const i = seen ? episodes.findIndex((v) => v.id === seen.videoId) : -1;
    const cur = i >= 0 ? (seen!.positionSec / Math.max(1, seen!.durationSec) > 0.93 ? episodes[i + 1] : episodes[i]) : episodes.find((v) => v.season > 0 && released(v) && !watchedOf(v.id));
    return cur ?? episodes[0];
  }, [episodes, seen]);
  useEffect(() => { if (season == null && seasons.length) setSeason(next?.season ?? seasons.find((s) => s > 0) ?? seasons[0]); }, [seasons, next]);

  /** Asks every addon for sources; as they answer the list grows. With Auto-pick on, the best source starts once all have answered. */
  const start = async (v: Video | null) => {
    if (!m) return;
    const vid = v?.id ?? m.id;
    const state = { v, list: [] as StreamItem[], done: false };
    setPicking({ ...state });
    const maxRes = load<number>("maxResolution", 0, true);
    const auto = load<boolean>("autoPick", true, true);
    const all = await loadStreams(addons, m.type, vid, (list) => setPicking({ v, list: sorted(list, maxRes), done: false }));
    const list = sorted(all, maxRes);
    setPicking({ v, list, done: true });
    const best = list.findIndex((s) => playsInBrowser(s) !== "no");
    if (auto && best >= 0) go(v, list, best);
  };
  const go = (v: Video | null, list: StreamItem[], index: number) => {
    if (!m) return;
    const p = progressFor(m.id);
    const vid = v?.id ?? m.id;
    setPlay({ meta: m, videoId: vid, season: v?.season ?? -1, episode: v?.episode ?? -1, episodeTitle: v?.title, streams: list, index, resumeSec: p && p.videoId === vid && p.positionSec / Math.max(1, p.durationSec) < 0.93 ? p.positionSec : 0 });
    location.hash = "#/watch";
  };

  if (!m) return <main><p class="note">Loading…</p></main>;
  const shown = episodes.filter((v) => v.season === season);
  return (
    <div class="details" style={m.background ? { backgroundImage: `linear-gradient(90deg,rgba(0,0,0,.55),transparent 65%),linear-gradient(180deg,transparent 20%,#000 78%),url(${m.background})` } : undefined}>
      <div class="hero">
        {m.logo ? <img class="logo" src={m.logo} alt={m.name} /> : <h1>{m.name}</h1>}
        <div class="actions">
          <button class="primary" onClick={() => start(next)}>{next && seen ? `Resume${next.season > 0 ? ` S${next.season} E${next.episode}` : ""}` : next && next.season > 0 ? `Play S${next.season} E${next.episode}` : "Play"}</button>
          <button class="round" title="Library" aria-label="Library" onClick={() => setSaved(toggleLibrary(m))}><Icon name={saved ? "check" : "add"} size={28} /></button>
          {m.trailers[0] && <button class="round" title="Trailer" aria-label="Trailer" onClick={() => setTrailer(true)}><Icon name="trailer" size={28} /></button>}
          {m.type === "movie" && <button class={"round" + (watchedOf(m.id) ? " lit" : "")} title="Watched" aria-label="Watched" onClick={() => { setWatched(m.id, !watchedOf(m.id)); bump((n) => n + 1); }}><Icon name="check" size={28} /></button>}
        </div>
        <p class="meta">{[m.type === "series" ? "Series" : "Movie", m.genres.slice(0, 3).join(", "), m.runtime, m.year].filter(Boolean).join("  ·  ")}</p>
        {m.rating && <p><span class="pill imdb">★ {m.rating}  IMDb</span></p>}
        {(m.directors.length > 0 || m.writers.length > 0) && <p class="dim crew">{m.directors.length > 0 && <span>Director: {m.directors.slice(0, 2).join(", ")}</span>}{m.writers.length > 0 && <span>Writers: {m.writers.slice(0, 2).join(", ")}</span>}</p>}
        {m.description && <p class="desc">{m.description}</p>}
      </div>
      {(m.cast.length > 0 || m.directors.length > 0) && (
        <section class="castrow"><h2>Cast & Crew</h2>
          <div class="strip">{[...m.directors.slice(0, 2).map((n) => [n, "Director"]), ...m.cast.slice(0, 12).map((n) => [n, "Cast"])].map(([n, r]) => <div class="person2" key={n + r}><span class="avatar" style={{ width: "76px", height: "76px", background: "var(--elev)", fontSize: "26px" }}>{n.split(" ").map((w) => w[0]).slice(0, 2).join("")}</span><b>{n}</b><small>{r}</small></div>)}</div>
        </section>
      )}
      {seasons.length > 0 && (
        <section class="episodes">
          <div class="seasons">{seasons.map((s) => <button key={s} class={"pillb" + (s === season ? " on" : "")} onClick={() => setSeason(s)}>{s === 0 ? "Specials" : `Season ${s}`}</button>)}</div>
          {shown.map((v) => (
            <div class={"ep" + (watchedOf(v.id) ? " seen" : "")} key={v.id}>
              <button class="epmain" onClick={() => start(v)} disabled={!released(v)}>
                {v.thumbnail && <img src={v.thumbnail} alt="" loading="lazy" />}
                <span><b>{v.episode}. {v.title}</b><small>{released(v) ? v.released?.slice(0, 10) : `Airs ${v.released?.slice(0, 10)}`}</small>{v.overview && <em>{v.overview}</em>}</span>
              </button>
              <button class="mark" aria-label={watchedOf(v.id) ? "Mark as not watched" : "Mark as watched"} title={watchedOf(v.id) ? "Watched" : "Not watched"} onClick={() => { setWatched(v.id, !watchedOf(v.id)); bump((n) => n + 1); }}>{watchedOf(v.id) ? "✓" : "○"}</button>
            </div>
          ))}
        </section>
      )}
      {picking && (
        <div class="sheet" onClick={(e) => e.target === e.currentTarget && setPicking(null)}>
          <div class="panel">
            <h3>{picking.v ? `S${picking.v.season} E${picking.v.episode}` : m.name} · Sources</h3>
            {picking.list.length === 0 && <p class="note">{picking.done ? "No sources found. Add a stream addon in Settings." : "Finding sources…"}</p>}
            <ul class="list">
              {picking.list.map((s, i) => {
                const ok = playsInBrowser(s);
                return (
                  <li key={i}>
                    <button class="source" disabled={ok === "no"} onClick={() => go(picking.v, picking.list, i)}>
                      <b>{s.name || s.addonName}</b>
                      <small>{(s.title || s.filename || "").split("\n")[0]}</small>
                      <small>{s.addonName}{s.resolution ? ` · ${s.resolution}p` : ""}{s.cached ? " · cached" : ""}{ok === "maybe" ? " · may not play in a browser" : ""}{ok === "no" ? " · cannot play in a browser" : ""}</small>
                    </button>
                  </li>
                );
              })}
            </ul>
            <button class="ghost" onClick={() => { setPicking(null); bump((n) => n + 1); }}>Close</button>
          </div>
        </div>
      )}
      {trailer && m.trailers[0] && (
        <div class="sheet" onClick={() => setTrailer(false)}>
          <iframe class="trailer" src={`https://www.youtube.com/embed/${m.trailers[0]}?autoplay=1`} allow="autoplay; encrypted-media; fullscreen" allowFullScreen />
        </div>
      )}
    </div>
  );
}
