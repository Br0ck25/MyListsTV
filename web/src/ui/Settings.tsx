import { useState } from "preact/hooks";
import type { Addon } from "../addons/types";
import { Accounts } from "./Account";
import { installAddon, installedUrls, removeAddon, setEnabled } from "../addons/client";

export function Settings({ addons, reload }: { addons: Addon[]; reload: () => void }) {
  const [link, setLink] = useState("");
  const [msg, setMsg] = useState("");
  const saved = installedUrls();
  const add = async () => {
    if (!link.trim()) return;
    setMsg("Installing…");
    try { const m = await installAddon(link); setMsg(`Installed ${m.name}`); setLink(""); reload(); } catch (e) { setMsg("Could not install: " + (e as Error).message); }
  };
  return (
    <main>
      <Accounts changed={reload} />
      <h1>Addons</h1>
      <div class="install">
        <input type="url" placeholder="Paste an addon link (manifest.json)" value={link} onInput={(e) => setLink((e.target as HTMLInputElement).value)} onKeyDown={(e) => e.key === "Enter" && add()} />
        <button onClick={add}>Install</button>
      </div>
      {msg && <p class="note">{msg}</p>}
      <ul class="list">
        {saved.map((s) => {
          const a = addons.find((x) => x.url === s.url);
          return (
            <li key={s.url}>
              <div><b>{a?.manifest.name ?? "Not loading"}</b><small>{a ? `${a.manifest.catalogs.length} catalogs · ${a.manifest.resources.join(", ")}` : s.url}</small></div>
              <label class="switch"><input type="checkbox" checked={s.enabled} onChange={(e) => { setEnabled(s.url, (e.target as HTMLInputElement).checked); reload(); }} /><span>{s.enabled ? "On" : "Off"}</span></label>
              <button class="ghost" onClick={() => { removeAddon(s.url); reload(); }}>Remove</button>
            </li>
          );
        })}
      </ul>
    </main>
  );
}
