import { useEffect, useRef, useState } from "preact/hooks";
import { mylists, nuvio, stremio, signOut, syncAll } from "../accounts";
import type { Start } from "../accounts/mylists";

/** Sign-in for the three accounts, and what each has brought. [changed] runs when addons or the Library may have changed. */
export function Accounts({ changed }: { changed: () => void }) {
  const [, tick] = useState(0);
  const [msg, setMsg] = useState("");
  const refresh = () => { tick((n) => n + 1); changed(); };
  const sync = async () => { setMsg("Syncing…"); const lines = await syncAll(); setMsg(lines.join(" · ") || "Nothing to sync."); refresh(); };
  const any = stremio.signedIn() || nuvio.signedIn() || mylists.signedIn();
  return (
    <section>
      <h1>Accounts</h1>
      <p class="note">Sign in to bring your addons, Library and Continue Watching here, and keep them in step with your other devices.</p>
      <MyLists refresh={refresh} />
      <Stremio refresh={refresh} />
      <Nuvio refresh={refresh} />
      {any && <div class="install"><button onClick={sync}>Sync now</button></div>}
      {msg && <p class="note">{msg}</p>}
    </section>
  );
}

function Card({ title, who, children }: { title: string; who: string; children: preact.ComponentChildren }) {
  return <div class="acct"><div class="acct-h"><b>{title}</b><small>{who}</small></div>{children}</div>;
}

function Login({ label, onSubmit }: { label: string; onSubmit: (email: string, password: string) => Promise<void> }) {
  const [email, setEmail] = useState(""), [pw, setPw] = useState(""), [busy, setBusy] = useState(false), [err, setErr] = useState("");
  const go = async () => { setBusy(true); setErr(""); try { await onSubmit(email, pw); setPw(""); } catch (e) { setErr((e as Error).message); } setBusy(false); };
  return (
    <form class="login" onSubmit={(e) => { e.preventDefault(); go(); }}>
      <input type="email" placeholder="Email" autocomplete="username" value={email} onInput={(e) => setEmail((e.target as HTMLInputElement).value)} />
      <input type="password" placeholder="Password" autocomplete="current-password" value={pw} onInput={(e) => setPw((e.target as HTMLInputElement).value)} />
      <button class="primary" disabled={busy || !email || !pw}>{busy ? "Signing in…" : label}</button>
      {err && <p class="note bad">{err}</p>}
    </form>
  );
}

function SignOut({ which, refresh }: { which: "stremio" | "nuvio"; refresh: () => void }) {
  const [ask, setAsk] = useState(false);
  if (!ask) return <button class="ghost" onClick={() => setAsk(true)}>Sign out</button>;
  return (
    <div class="actions">
      <button class="ghost" onClick={() => { signOut(which, true); refresh(); }}>Sign out and clear what came from it</button>
      <button class="ghost" onClick={() => { signOut(which, false); refresh(); }}>Sign out and keep it</button>
      <button class="ghost" onClick={() => setAsk(false)}>Cancel</button>
    </div>
  );
}

function Stremio({ refresh }: { refresh: () => void }) {
  const [note, setNote] = useState("");
  if (stremio.signedIn()) return <Card title="Stremio" who={stremio.email()}><SignOut which="stremio" refresh={refresh} /></Card>;
  return (
    <Card title="Stremio" who="Not signed in">
      <Login label="Sign in to Stremio" onSubmit={async (e, p) => { await stremio.signIn(e, p); setNote("Bringing your account in…"); try { setNote(await stremio.pull()); } catch (x) { setNote((x as Error).message); } refresh(); }} />
      {note && <p class="note">{note}</p>}
    </Card>
  );
}

function Nuvio({ refresh }: { refresh: () => void }) {
  const [choices, setChoices] = useState<[number, string][] | null>(null);
  const [note, setNote] = useState("");
  const choose = async (i: number) => { nuvio.setProfile(i); setChoices(null); setNote("Bringing your account in…"); try { setNote(await nuvio.pull()); } catch (x) { setNote((x as Error).message); } refresh(); };
  if (nuvio.signedIn()) {
    return (
      <Card title="Nuvio" who={nuvio.email() + (nuvio.profile() ? ` · profile ${nuvio.profile()}` : "")}>
        {(choices || !nuvio.profile()) && <ProfilePick choices={choices} load={async () => setChoices(await nuvio.profiles())} choose={choose} />}
        <div class="actions">
          {nuvio.profile() > 0 && <button class="ghost" onClick={async () => setChoices(await nuvio.profiles())}>Change profile</button>}
          <SignOut which="nuvio" refresh={refresh} />
        </div>
        {note && <p class="note">{note}</p>}
      </Card>
    );
  }
  return (
    <Card title="Nuvio" who="Not signed in">
      <Login label="Sign in to Nuvio" onSubmit={async (e, p) => { await nuvio.signIn(e, p); const list = await nuvio.profiles(); if (list.length === 1) await choose(list[0][0]); else setChoices(list); refresh(); }} />
    </Card>
  );
}

function ProfilePick({ choices, load, choose }: { choices: [number, string][] | null; load: () => Promise<void>; choose: (i: number) => void }) {
  useEffect(() => { if (!choices) load().catch(() => {}); }, []);
  return (
    <div>
      <p class="note">Which Nuvio profile?</p>
      <div class="actions">{(choices ?? []).map(([i, n]) => <button key={i} class="ghost" onClick={() => choose(i)}>{n}</button>)}</div>
    </div>
  );
}

function MyLists({ refresh }: { refresh: () => void }) {
  const [s, setS] = useState<Start | null>(null);
  const [err, setErr] = useState(""), [user, setUser] = useState(""), [key, setKey] = useState("");
  const stop = useRef(false);
  useEffect(() => () => { stop.current = true; }, []);
  if (mylists.signedIn()) {
    return (
      <Card title="My Lists" who={mylists.name()}>
        <button class="ghost" onClick={() => { mylists.signOut(); refresh(); }}>Sign out</button>
      </Card>
    );
  }
  const begin = async () => {
    setErr(""); stop.current = false;
    try {
      const st = await mylists.start(); setS(st);
      const r = await mylists.poll(st, () => stop.current);
      if (r) { await mylists.signIn(r.link, r.user); setS(null); refresh(); } else if (!stop.current) { setS(null); setErr("That code ran out. Try again."); }
    } catch (e) { setErr((e as Error).message); }
  };
  const claim = async () => { if (!s) return; try { await mylists.claim(s, user, key); setKey(""); } catch (e) { setErr((e as Error).message); } };
  return (
    <Card title="My Lists" who="Not signed in">
      {!s ? <button class="primary" onClick={begin}>Sign in to My Lists</button> : (
        <div>
          <p>Open <a href={mylists.linkFor(s)} target="_blank" rel="noopener"><b>mylistsaddon.com/link</b></a> on any device, sign in, and enter this code:</p>
          <p class="code">{s.userCode}</p>
          <p class="note">Waiting for approval… or sign in right here:</p>
          <form class="login" onSubmit={(e) => { e.preventDefault(); claim(); }}>
            <input placeholder="My Lists username" value={user} onInput={(e) => setUser((e.target as HTMLInputElement).value)} autocomplete="username" />
            <input type="password" placeholder="Key or password" value={key} onInput={(e) => setKey((e.target as HTMLInputElement).value)} autocomplete="current-password" />
            <button disabled={!user || !key}>Sign in</button>
          </form>
          <button class="ghost" onClick={() => { stop.current = true; setS(null); }}>Cancel</button>
        </div>
      )}
      {err && <p class="note bad">{err}</p>}
    </Card>
  );
}
