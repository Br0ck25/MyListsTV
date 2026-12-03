import { useEffect, useState } from "preact/hooks";
import type { Addon, Meta } from "../addons/types";
import { catalog } from "../addons/client";
import { folderOf, rowName, type Folder as F, type Source } from "../accounts/mylistsHome";
import { allows } from "../lib/profiles";
import { Card, Strip } from "./Card";
import { Icon } from "./Icon";

/** The addon that holds a folder's list: the one with that id if installed, else My Lists. */
const baseFor = (s: Source, addons: Addon[]) => {
  const on = addons.filter((a) => a.enabled);
  return (on.find((a) => a.manifest.id === s.addonId) ?? on.find((a) => a.manifest.id.startsWith("app.my-list")) ?? on.find((a) => a.manifest.name.startsWith("My Lists")))?.base ?? "https://mylistsaddon.com/nuvio-default";
};

export function Folder({ addons, coll, id }: { addons: Addon[]; coll: string; id: string }) {
  const [f, setF] = useState<F | null | undefined>(undefined);
  const [rows, setRows] = useState<Record<string, Meta[]>>({});
  useEffect(() => { folderOf(coll, id).then((x) => setF(x ?? null)); }, [coll, id]);
  useEffect(() => {
    if (!f) return; let live = true;
    f.sources.forEach((s) => catalog({ base: baseFor(s, addons) } as Addon, s.type, s.catalogId).then((items) => { if (live) setRows((r) => ({ ...r, [s.type + s.catalogId]: items.filter(allows) })); }).catch(() => {}));
    return () => { live = false; };
  }, [f, addons]);
  if (f === undefined) return <main><p class="note">Loading…</p></main>;
  if (!f) return <main><p class="note">That folder is not available.</p></main>;
  return (
    <main>
      <header class="shead"><a class="sback" href="#/" aria-label="Back"><Icon name="back" /></a><h1>{f.title}</h1></header>
      {f.sources.map((s) => { const items = rows[s.type + s.catalogId]; return items?.length ? <Strip title={rowName(s, f.sources)} key={s.type + s.catalogId}>{items.slice(0, 40).map((m) => <Card m={m} key={m.id} />)}</Strip> : null; })}
    </main>
  );
}
