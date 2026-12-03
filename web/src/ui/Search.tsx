import { useEffect, useState } from "preact/hooks";
import type { Addon, Meta } from "../addons/types";
import { catalog } from "../addons/client";
import { Card } from "./Card";
import { allows } from "../lib/profiles";

/** What the app shows under the search box when it is empty: Discover, with Movies / Series and a genre chip row over a grid. */
function Discover({ addons }: { addons: Addon[] }) {
  const [type, setType] = useState("movie");
  const [genre, setGenre] = useState("");
  const [items, setItems] = useState<Meta[]>([]);
  const cat = addons.filter((a) => a.enabled).flatMap((a) => a.manifest.catalogs.filter((c) => c.type === type && !c.searchRequired && !c.genreRequired).map((c) => ({ a, c })))
    .sort((x, y) => y.c.genres.length - x.c.genres.length)[0];   // the catalog with the most genres first
  useEffect(() => {
    let live = true; setItems([]);
    if (cat) catalog(cat.a, type, cat.c.id, genre ? { genre } : {}).then((r) => { if (live) setItems(r.filter(allows)); }).catch(() => {});
    return () => { live = false; };
  }, [type, genre, cat?.a.url, cat?.c.id]);
  return (<>
    <div class="chips"><b class="lead">Discover</b>{[["movie", "Movies"], ["series", "Series"]].map(([k, l]) => <button key={k} class={"pillb" + (type === k ? " on" : "")} onClick={() => { setType(k); setGenre(""); }}>{l}</button>)}</div>
    {cat && <div class="chips">{["", ...cat.c.genres].map((g) => <button key={g} class={"pillb" + (genre === g ? " on" : "")} onClick={() => setGenre(g)}>{g || "All"}</button>)}</div>}
    <div class="grid">{items.map((m) => <Card m={m} key={m.id} />)}</div>
  </>);
}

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
      <input class="search" type="search" placeholder="Search titles" value={q} onInput={(e) => setQ((e.target as HTMLInputElement).value)} />
      {q.trim().length < 2 && <Discover addons={addons} />}
      {found.map((f) => (
        <section class="row" key={f.title}><h2>{f.title}</h2><div class="strip">{f.items.slice(0, 30).map((m) => <Card m={m} key={m.id} />)}</div></section>
      ))}
      {!busy && q.trim().length >= 2 && found.length === 0 && <p class="note">Nothing found.</p>}
    </main>
  );
}
