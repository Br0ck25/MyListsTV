import { useState } from "preact/hooks";
import { library } from "../lib/library";
import { Card } from "./Card";

export function Library() {
  const [kind, setKind] = useState("all");
  const items = library().filter((m) => kind === "all" || m.type === (kind === "movies" ? "movie" : "series"));
  return (
    <main>
      <div class="chips">{[["all", "All"], ["movies", "Movies"], ["series", "Series"]].map(([k, l]) => <button key={k} class={"pillb" + (kind === k ? " on" : "")} onClick={() => setKind(k)}>{l}</button>)}</div>
      {items.length === 0 ? <p class="note">Nothing saved yet. Open a title and tap +.</p> : <div class="grid">{items.map((m) => <Card m={m} key={m.id} />)}</div>}
    </main>
  );
}
