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

const TABS: [string, string, string][] = [["home", "Home", "⌂"], ["search", "Search", "⌕"], ["library", "Library", "▤"], ["settings", "Settings", "⚙"]];

function App() {
  const route = useRoute();
  const [addons, setAddons] = useState<Addon[]>([]);
  const [ready, setReady] = useState(false);
  const reload = () => loadAddons().then((a) => { setAddons(a); setReady(true); });
  useEffect(() => { reload().then(() => { if (anySignedIn()) syncAll().then(reload); }); }, []);   // signed in: the accounts are pulled at start

  const [page, a, b] = route;
  if (page === "watch") return <Player />;
  const tab = page === "details" ? "" : page || "home";
  return (
    <>
      {!ready ? <main><p class="note">Loading…</p></main>
        : page === "details" ? <Details addons={addons} type={a} id={b} key={a + b} />
        : page === "search" ? <Search addons={addons} />
        : page === "library" ? <Library />
        : page === "settings" ? <Settings addons={addons} reload={reload} />
        : <Home addons={addons} />}
      {page === "details" && <a class="backbtn" href="#/" onClick={(e) => { e.preventDefault(); history.length > 1 ? history.back() : (location.hash = "#/"); }} aria-label="Back">←</a>}
      <nav class="tabs">{TABS.map(([id, label, icon]) => <a key={id} href={href(id)} class={tab === id ? "on" : ""}><span>{icon}</span>{label}</a>)}</nav>
    </>
  );
}

render(<App />, document.getElementById("app")!);
if ("serviceWorker" in navigator && import.meta.env.PROD) navigator.serviceWorker.register("./sw.js").catch(() => { /* installable without it */ });
