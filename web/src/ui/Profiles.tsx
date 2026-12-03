import { useState } from "preact/hooks";
import * as profiles from "../lib/profiles";
import { activeProfile } from "../lib/storage";
import { AVATARS, avatarById, avatarFor, avatarSvg } from "./avatars";

/** The profile's picture (its own choice, or a stable one for its id), drawn like the app's. */
export function Avatar({ p, size = 96, pick }: { p: { id: string; avatar?: string }; size?: number; pick?: string }) {
  const av = avatarById(pick ?? p.avatar) ?? avatarFor(p.id);
  return <span class="avatar" style={{ width: size, height: size }} dangerouslySetInnerHTML={{ __html: avatarSvg(av) }} />;
}

/** "Who's watching?": a whole screen of round avatars; choosing one switches to it. */
export function WhoIsWatching({ done }: { done: (id: string) => void }) {
  const [manage, setManage] = useState(false);
  const [edit, setEdit] = useState<profiles.Profile | "new" | null>(null);
  const [, tick] = useState(0);
  const list = profiles.all();
  if (edit) return <Edit p={edit} close={() => { setEdit(null); tick((n) => n + 1); }} />;
  return (
    <div class="who">
      <h1>{manage ? "Manage profiles" : "Who's watching?"}</h1>
      <p class="note sub">{manage ? "Select a profile to edit or remove it" : "Select a profile to continue"}</p>
      <div class="people">
        {list.map((p) => (
          <button key={p.id} class={"person" + (p.id === activeProfile() ? " on" : "")} onClick={() => (manage ? setEdit(p) : done(p.id))}>
            <Avatar p={p} size={124} /><b>{p.name}</b>{p.id === activeProfile() ? <small class="inuse">In use</small> : p.kids ? <small>Kids</small> : null}
          </button>
        ))}
        {list.length < 8 && <button class="person" onClick={() => setEdit("new")}><span class="avatar add" style={{ width: 124, height: 124 }}>+</span><b>Add profile</b></button>}
      </div>
      <button class="linkb" onClick={() => setManage(!manage)}>{manage ? "Done" : "Manage profiles"}</button>
    </div>
  );
}

function Edit({ p, close }: { p: profiles.Profile | "new"; close: () => void }) {
  const mine = p === "new" ? null : p;
  const [name, setName] = useState(mine?.name ?? ""), [kids, setKids] = useState(mine?.kids ?? false);
  const [face, setFace] = useState(mine?.avatar || avatarFor(mine?.id ?? "new").id);
  const save = () => { if (mine) profiles.update(mine.id, name, kids, face); else profiles.add(name, kids, face); close(); };
  return (
    <div class="who">
      <h1>{mine ? "Edit profile" : "Add profile"}</h1>
      <Avatar p={{ id: mine?.id ?? "new" }} pick={face} size={120} />
      {["Animals", "Characters"].map((g) => <div key={g} class="faces"><div class="slabel">{g}</div><div class="facegrid">{AVATARS.filter((x) => x.group === g).map((x) => <button type="button" key={x.id} class={"face" + (face === x.id ? " on" : "")} aria-label={x.name} title={x.name} onClick={() => setFace(x.id)}><Avatar p={{ id: x.id }} pick={x.id} size={56} /></button>)}</div></div>)}
      <form class="login" onSubmit={(e) => { e.preventDefault(); save(); }}>
        <input placeholder="Name" value={name} onInput={(e) => setName((e.target as HTMLInputElement).value)} autofocus />
        <label class="switch"><input type="checkbox" checked={kids} onChange={(e) => setKids((e.target as HTMLInputElement).checked)} /><span>Kids profile: hides titles rated or labelled for adults</span></label>
        <button class="primary">Save</button>
        {mine && mine.id !== "p1" && <button type="button" class="ghost" onClick={() => { if (confirm(`Remove ${mine.name} and everything it kept?`)) { profiles.remove(mine.id); close(); } }}>Remove this profile</button>}
        <button type="button" class="ghost" onClick={close}>Cancel</button>
      </form>
    </div>
  );
}
