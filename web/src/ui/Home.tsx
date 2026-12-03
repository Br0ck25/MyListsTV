import { useEffect, useState } from "preact/hooks";
import type { Addon } from "../addons/types";
import { loadRows, type Row } from "../addons/home";
import { continueWatching } from "../lib/library";
import { href } from "../lib/router";
import { Card, Strip } from "./Card";
import { airing, collections, type Collection } from "../accounts/mylistsHome";

export function Home({ addons }: { addons: Addon[] }) {
  const [rows, setRows] = useState<Row[]>([]);
  const [done, setDone] = useState(false);
  useEffect(() => { setDone(false); loadRows(addons, setRows).then(() => setDone(true)); }, [addons]);
  const cont = continueWatching();
  const [colls, setColls] = useState<Collection[]>([]);
  useEffect(() => { collections().then(setColls).catch(() => {}); }, [addons]);
  const soon = airing().filter((a) => !cont.some((p) => p.id === a.id));   // a show already in Continue Watching is left out of Airing Next
  return (
    <main>
      {cont.length > 0 && (
        <Strip title="Continue Watching" sub="This device">
          {cont.map((p) => {
            const next = p.durationSec === 0, left = Math.max(1, Math.round((p.durationSec - p.positionSec) / 60)), ep = p.season >= 0 && p.episode >= 0;
            return (
              <a class="card wide cw" href={href("details", p.type, p.id)} key={p.id} aria-label={p.name}>
                {p.background || p.poster ? <img src={p.background ?? p.poster} alt="" loading="lazy" /> : <span class="noimg">{p.name}</span>}
                {!next && <span class="badge">{left >= 60 ? `${Math.floor(left / 60)} h ${left % 60} min` : `${left} min`}</span>}
                <span class="cap"><b>{p.name}</b><small>{`${next ? "Next up · " : ""}${ep ? `S${p.season} · E${p.episode}` : "Resume"}`}</small></span>
                {!next && <i class="bar"><b style={{ width: Math.round((p.positionSec / p.durationSec) * 100) + "%" }} /></i>}
              </a>
            );
          })}
        </Strip>
      )}
      {soon.length > 0 && (
        <Strip title="Airing Next" sub="From your account">
          {soon.map((a) => (
            <a class="card wide cw" href={href("details", "series", a.id)} key={a.id} aria-label={a.name}>
              {a.still || a.poster ? <img src={a.still ?? a.poster} alt="" loading="lazy" /> : <span class="noimg">{a.name}</span>}
              <span class="cap"><b>{a.name}</b><small>{`S${a.season} · E${a.episode} · ${new Date(a.airDate + "T12:00:00").toLocaleDateString(undefined, { weekday: "short", month: "short", day: "numeric" })}`}{a.premiere ? " · Premiere" : a.finale ? " · Finale" : ""}</small></span>
            </a>
          ))}
        </Strip>
      )}
      {colls.map((c) => (
        <Strip title={c.title} key={c.id}>
          {c.folders.map((f) => (
            <a class="card wide tile" href={href("folder", c.id, f.id)} key={f.id} aria-label={f.title}>
              {f.cover ? <img src={f.cover} alt="" loading="lazy" /> : <span class="noimg">{f.title}</span>}
              {!f.cover && null}
            </a>
          ))}
        </Strip>
      ))}
      {rows.map((r) => <Strip title={r.title} sub={`via ${r.addon.manifest.name}`} key={r.key}>{r.items.map((m) => <Card m={m} key={m.id} />)}</Strip>)}
      {!done && rows.length === 0 && <p class="note">Loading your lists…</p>}
      {done && rows.length === 0 && <p class="note">No lists yet. Add an addon in Settings.</p>}
    </main>
  );
}
