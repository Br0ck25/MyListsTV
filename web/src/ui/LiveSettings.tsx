import { useState } from "preact/hooks";
import { playlists, epgs, savePlaylists, saveEpgs, xtream } from "../live/store";

/** Live TV settings: playlists (M3U links or an Xtream login) and guide links, kept on the My Lists account like the app's. */
export function LiveSettings() {
  const [, tick] = useState(0); const again = () => tick((n) => n + 1);
  const [name, setName] = useState(""), [url, setUrl] = useState(""), [guide, setGuide] = useState("");
  const [x, setX] = useState({ server: "", user: "", pass: "" }), [msg, setMsg] = useState("");
  const addList = () => {
    if (!/^https?:\/\//i.test(url.trim())) { setMsg("Paste the playlist's full link (it starts with http)."); return; }
    savePlaylists([...playlists().filter((s) => s.url !== url.trim()), { name: name.trim() || new URL(url.trim()).host, url: url.trim() }]); setName(""); setUrl(""); setMsg("Playlist added."); again();
  };
  const addGuide = () => { if (!/^https?:\/\//i.test(guide.trim())) { setMsg("Paste the guide's full link (it starts with http)."); return; } saveEpgs([...new Set([...epgs(), guide.trim()])]); setGuide(""); setMsg("Guide added."); again(); };
  const addX = () => { if (!x.server.trim() || !x.user.trim()) { setMsg("Enter the server and the user name."); return; } xtream(x.server, x.user, x.pass); setX({ server: "", user: "", pass: "" }); setMsg("Playlist and guide added."); again(); };
  return (
    <>
      {msg && <p class="note">{msg}</p>}
      <div class="slabel">Playlists</div>
      <ul class="list">{playlists().map((s) => <li key={s.url}><div><b>{s.name}</b><small>{s.url.replace(/(password|pass|token)=[^&]+/gi, "$1=•••")}</small></div><button class="ghost" onClick={() => { savePlaylists(playlists().filter((p) => p.url !== s.url)); again(); }}>Remove</button></li>)}</ul>
      <div class="stack"><input placeholder="Name (optional)" value={name} onInput={(e) => setName((e.target as HTMLInputElement).value)} /><input type="url" placeholder="Playlist link (.m3u)" value={url} onInput={(e) => setUrl((e.target as HTMLInputElement).value)} /><button class="primary" onClick={addList}>Add playlist</button></div>
      <div class="slabel">Xtream login</div>
      <div class="stack"><input placeholder="Server (http://host:port)" value={x.server} onInput={(e) => setX({ ...x, server: (e.target as HTMLInputElement).value })} /><input placeholder="User name" value={x.user} onInput={(e) => setX({ ...x, user: (e.target as HTMLInputElement).value })} /><input type="password" placeholder="Password" value={x.pass} onInput={(e) => setX({ ...x, pass: (e.target as HTMLInputElement).value })} /><button onClick={addX}>Add</button></div>
      <div class="slabel">Guides (XMLTV)</div>
      <ul class="list">{epgs().map((g) => <li key={g}><div><small>{g.replace(/(password|pass|token)=[^&]+/gi, "$1=•••")}</small></div><button class="ghost" onClick={() => { saveEpgs(epgs().filter((e) => e !== g)); again(); }}>Remove</button></li>)}</ul>
      <div class="stack"><input type="url" placeholder="Guide link (.xml or .xml.gz)" value={guide} onInput={(e) => setGuide((e.target as HTMLInputElement).value)} /><button onClick={addGuide}>Add guide</button></div>
    </>
  );
}
