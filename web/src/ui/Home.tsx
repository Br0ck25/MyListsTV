import { useEffect, useState } from "preact/hooks";
import type { Addon } from "../addons/types";
import { loadRows, type Row } from "../addons/home";
import { continueWatching } from "../lib/library";
import { href } from "../lib/router";
import { Card, Strip } from "./Card";

export function Home({ addons }: { addons: Addon[] }) {
  const [rows, setRows] = useState<Row[]>([]);
  const [done, setDone] = useState(false);
  useEffect(() => { setDone(false); loadRows(addons, setRows).then(() => setDone(true)); }, [addons]);
  const cont = continueWatching();
  return (
    <main>
      {cont.length > 0 && (
        <Strip title="Continue Watching" sub="This device">
          {cont.map((p) => {
            const left = Math.max(1, Math.round((p.durationSec - p.positionSec) / 60)), ep = p.season >= 0 && p.episode >= 0;
            return (
              <a class="card wide cw" href={href("details", p.type, p.id)} key={p.id} aria-label={p.name}>
                {p.background || p.poster ? <img src={p.background ?? p.poster} alt="" loading="lazy" /> : <span class="noimg">{p.name}</span>}
                <span class="badge">{left >= 60 ? `${Math.floor(left / 60)} h ${left % 60} min` : `${left} min`}</span>
                <span class="cap"><b>{p.name}</b><small>{ep ? `S${p.season} · E${p.episode}` : "Resume"}</small></span>
                <i class="bar"><b style={{ width: Math.round((p.positionSec / p.durationSec) * 100) + "%" }} /></i>
              </a>
            );
          })}
        </Strip>
      )}
      {rows.map((r) => <Strip title={r.title} sub={`via ${r.addon.manifest.name}`} key={r.key}>{r.items.map((m) => <Card m={m} key={m.id} />)}</Strip>)}
      {!done && rows.length === 0 && <p class="note">Loading your lists…</p>}
      {done && rows.length === 0 && <p class="note">No lists yet. Add an addon in Settings.</p>}
    </main>
  );
}
