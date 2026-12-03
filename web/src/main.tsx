import { render } from "preact";
import { useEffect, useState } from "preact/hooks";
import "./style.css";
import type { Addon } from "./addons/types";
import { loadAddons } from "./addons/client";
import { href, useRoute } from "./lib/router";
import { Home } from "./ui/Home";
import { Details } from "./ui/Details";
import { Search } from "./ui/Search";
import { Library } from "./ui/Library";
import { Settings } from "./ui/Settings";
import { Player } from "./ui/Player";
import { anySignedIn, syncAll } from "./accounts";
import * as profiles from "./lib/profiles";
import { activeProfile } from "./lib/storage";
import { Avatar, WhoIsWatching } from "./ui/Profiles";

const TABS: [string, string, string][] = [["home", "Home", "⌂"], ["search", "Search", "⌕"], ["library", "Library", "▤"], ["settings", "Settings", "⚙"]];

function App() {
  const route = useRoute();
  const [addons, setAddons] = useState<Addon[]>([]);
  const [ready, setReady] = useState(false);
  const reload = () => loadAddons().then((a) => { setAddons(a); setReady(true); });
  const [asking, setAsking] = useState(() => profiles.all().length > 1);   // more than one profile: asked at every start
  const [who, setWho] = useState(activeProfile());
  const load = () => reload().then(() => { if (anySignedIn()) syncAll().then(reload); });   // signed in: the accounts are pulled at start
  useEffect(() => { load(); }, []);
  useEffect(() => {
    // Left for longer than the timeout: the next person chooses who they are (settings: "Ask who is watching after").
    const on = () => { if (document.hidden) profiles.markLeft(); else if (profiles.idleExpired()) { setAsking(true); if (location.hash.startsWith("#/watch")) location.hash = "#/"; } };
    document.addEventListener("visibilitychange", on); addEventListener("pagehide", profiles.markLeft);
    return () => { document.removeEventListener("visibilitychange", on); removeEventListener("pagehide", profiles.markLeft); };
  }, []);
  const choose = (id: string) => { profiles.switchTo(id); setWho(id); setAsking(false); setReady(false); location.hash = "#/"; load(); };

  const [page, a, b] = route;
  if (asking) return <WhoIsWatching done={choose} />;
  if (page === "watch") return <Player />;
  const tab = page === "details" ? "" : page || "home";
  const me = profiles.active();
  return (
    <div key={who}>
      {profiles.all().length > 1 && page !== "details" && <button class="chip" onClick={() => setAsking(true)} aria-label="Switch profile"><Avatar p={me} size={28} />{me.name}</button>}
      {!ready ? <main><p class="note">Loading…</p></main>
        : page === "details" ? <Details addons={addons} type={a} id={b} key={a + b} />
        : page === "search" ? <Search addons={addons} />
        : page === "library" ? <Library />
        : page === "settings" ? <Settings addons={addons} reload={reload} />
        : <Home addons={addons} />}
      {page === "details" && <a class="backbtn" href="#/" onClick={(e) => { e.preventDefault(); history.length > 1 ? history.back() : (location.hash = "#/"); }} aria-label="Back">←</a>}
      <nav class="tabs">{TABS.map(([id, label, icon]) => <a key={id} href={href(id)} class={tab === id ? "on" : ""}><span>{icon}</span>{label}</a>)}</nav>
    </div>
  );
}

render(<App />, document.getElementById("app")!);
if ("serviceWorker" in navigator && import.meta.env.PROD) navigator.serviceWorker.register("./sw.js").catch(() => { /* installable without it */ });
