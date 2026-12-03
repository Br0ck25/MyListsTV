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
        <Strip title="Continue Watching">
          {cont.map((p) => (
            <a class="card wide" href={href("details", p.type, p.id)} key={p.id} aria-label={p.name}>
              {p.background || p.poster ? <img src={p.background ?? p.poster} alt="" loading="lazy" /> : <span class="noimg">{p.name}</span>}
              <i class="bar"><b style={{ width: Math.round((p.positionSec / p.durationSec) * 100) + "%" }} /></i>
            </a>
          ))}
        </Strip>
      )}
      {rows.map((r) => <Strip title={r.title} key={r.key}>{r.items.map((m) => <Card m={m} key={m.id} />)}</Strip>)}
      {!done && rows.length === 0 && <p class="note">Loading your lists…</p>}
      {done && rows.length === 0 && <p class="note">No lists yet. Add an addon in Settings.</p>}
    </main>
  );
}
