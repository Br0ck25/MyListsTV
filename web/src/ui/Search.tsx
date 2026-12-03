import { useEffect, useState } from "preact/hooks";
import type { Addon, Meta } from "../addons/types";
import { catalog } from "../addons/client";
import { Card } from "./Card";
import { allows } from "../lib/profiles";

export function Search({ addons }: { addons: Addon[] }) {
  const [q, setQ] = useState("");
  const [found, setFound] = useState<{ title: string; items: Meta[] }[]>([]);
  const [busy, setBusy] = useState(false);
  useEffect(() => {
    const text = q.trim();
    if (text.length < 2) { setFound([]); return; }
    let live = true;
    const t = setTimeout(async () => {
      setBusy(true);
      const targets = addons.filter((a) => a.enabled).flatMap((a) => a.manifest.catalogs.filter((c) => c.supportsSearch && (c.type === "movie" || c.type === "series")).map((c) => ({ a, c })));
      const results: { title: string; items: Meta[] }[] = [];
      await Promise.all(targets.map(async ({ a, c }) => {
        try { const items = (await catalog(a, c.type, c.id, { search: text })).filter(allows); if (live && items.length) { results.push({ title: `${c.name} · ${a.manifest.name}`, items }); setFound([...results]); } } catch { /* no answer */ }
      }));
      if (live) setBusy(false);
    }, 350);
    return () => { live = false; clearTimeout(t); };
  }, [q, addons]);
  return (
    <main>
      <input class="search" type="search" placeholder="Search movies and shows" value={q} onInput={(e) => setQ((e.target as HTMLInputElement).value)} autofocus />
      {found.map((f) => (
        <section class="row" key={f.title}><h2>{f.title}</h2><div class="strip">{f.items.slice(0, 30).map((m) => <Card m={m} key={m.id} />)}</div></section>
      ))}
      {!busy && q.trim().length >= 2 && found.length === 0 && <p class="note">Nothing found.</p>}
    </main>
  );
}
