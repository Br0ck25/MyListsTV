import { useState } from "preact/hooks";
import type { Addon } from "../addons/types";
import { Accounts } from "./Account";
import * as profiles from "../lib/profiles";
import { WhoIsWatching } from "./Profiles";
import { Icon } from "./Icon";
import { anySignedIn } from "../accounts";
import { LiveSettings } from "./LiveSettings";
import { playlists } from "../live/store";
import { installAddon, installedUrls, removeAddon, setEnabled } from "../addons/client";

const GROUPS: [string, [string, string, string][]][] = [
  ["You", [["account", "Account", "person"], ["profiles", "Profiles", "people"]]],
  ["Home", [["addons", "Addons", "compass"], ["live", "Live TV", "tv"]]],
  ["This device", [["about", "About", "info"]]],
];

export function Settings({ addons, reload, open = "" }: { addons: Addon[]; reload: () => void; open?: string }) {
  const [group, setGroup] = useState(open);
  const value = (id: string) => id === "account" ? (anySignedIn() ? "Signed in" : "") : id === "profiles" ? profiles.active().name : id === "addons" ? `${installedUrls().length} addons` : id === "live" ? (playlists().length ? `${playlists().length} playlist${playlists().length === 1 ? "" : "s"}` : "") : id === "about" ? "Web" : "";
  const title = GROUPS.flatMap((g) => g[1]).find((r) => r[0] === group)?.[1] ?? "Settings";
  return (
    <main class="settings">
      <header class="shead">{group && <button class="sback" onClick={() => setGroup("")} aria-label="Back"><Icon name="back" /></button>}<h1>{title}</h1></header>
      {!group ? GROUPS.map(([label, rows]) => (
        <section key={label}><div class="slabel">{label}</div>
          {rows.map(([id, name, icon]) => <button key={id} class="mrow" onClick={() => setGroup(id)}><span class="tile"><Icon name={icon} size={22} /></span><b>{name}</b><span class="val">{value(id)}</span><Icon name="chevron" size={18} /></button>)}
        </section>))
        : group === "account" ? <Accounts changed={reload} />
        : group === "profiles" ? <ProfilesSection />
        : group === "live" ? <LiveSettings />
        : group === "addons" ? <AddonsSection addons={addons} reload={reload} />
        : <p class="note">My Lists TV on the web. Your addons, Library and progress come from the accounts you sign in to, so they match the app.</p>}
    </main>
  );
}

function AddonsSection({ addons, reload }: { addons: Addon[]; reload: () => void }) {
  const [link, setLink] = useState("");
  const [msg, setMsg] = useState("");
  const saved = installedUrls();
  const add = async () => {
    if (!link.trim()) return;
    setMsg("Installing…");
    try { const m = await installAddon(link); setMsg(`Installed ${m.name}`); setLink(""); reload(); } catch (e) { setMsg("Could not install: " + (e as Error).message); }
  };
  return (
    <>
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
    </>
  );
}

function ProfilesSection() {
  const [open, setOpen] = useState(false);
  const [, tick] = useState(0);
  const many = profiles.all().length > 1;
  return (
    <section>
      <p class="note">Each profile keeps its own addons, Library, history and sign-ins.</p>
      <div class="install"><button onClick={() => setOpen(true)}>Manage profiles</button></div>
      {many && (
        <label class="switch pad">Ask who is watching after
          <select value={profiles.timeoutMin()} onChange={(e) => { profiles.setTimeoutMin(Number((e.target as HTMLSelectElement).value)); tick((n) => n + 1); }}>
            {[0, 5, 15, 30, 60, 120, 240].map((m) => <option key={m} value={m}>{m === 0 ? "Never" : m < 60 ? m + " min" : m / 60 + " h"}</option>)}
          </select>
        </label>
      )}
      {open && <div class="sheet"><div class="panel"><WhoIsWatching done={() => setOpen(false)} /><button class="ghost" onClick={() => { setOpen(false); location.reload(); }}>Close</button></div></div>}
    </section>
  );
}
