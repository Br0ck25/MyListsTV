import { library } from "../lib/library";
import { Card } from "./Card";

export function Library() {
  const items = library();
  return (
    <main>
      <h1>Library</h1>
      {items.length === 0 ? <p class="note">Nothing saved yet. Open a title and tap +.</p> : <div class="grid">{items.map((m) => <Card m={m} key={m.id} />)}</div>}
    </main>
  );
}
