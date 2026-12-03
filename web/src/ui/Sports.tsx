import { useEffect, useMemo, useState } from "preact/hooks";
import { GROUPS, LEAGUES } from "../sports/leagues";
import { loadLeague, type Game, type Team } from "../sports/feed";
import { involves, isOn, isTeam, scope, setLeague, teams, toggleTeam, leagues } from "../sports/follow";

const day = (t: number) => new Date(t).toLocaleDateString(undefined, { weekday: "long", month: "short", day: "numeric" });
const clock = (t: number) => new Date(t).toLocaleTimeString([], { hour: "numeric", minute: "2-digit" });
const sameDay = (a: number, b: number) => new Date(a).toDateString() === new Date(b).toDateString();

function Side({ t, g, onFollow, starred }: { t?: Team; g: Game; onFollow: () => void; starred: boolean }) {
  const done = g.state === "final", lead = t?.score != null && done;
  return (
    <div class="side" style={t?.color ? { background: `linear-gradient(90deg, ${t.color}66, transparent 85%)` } : undefined}>
      {t?.logo ? <img src={t.logo} alt="" loading="lazy" referrerpolicy="no-referrer" /> : <span class="nologo" />}
      <b>{t?.name ?? "TBD"}</b>
      <button class={"star" + (starred ? " on" : "")} aria-label={starred ? "Stop following" : "Follow this team"} onClick={onFollow}>{starred ? "★" : "☆"}</button>
      <span class={"score" + (lead ? " fin" : "")}>{t?.score ?? t?.record ?? ""}</span>
    </div>
  );
}

function GameCard({ g, bump }: { g: Game; bump: () => void }) {
  const follow = (t?: Team) => () => { if (t?.id) { toggleTeam(g.league, t.id, t.name); bump(); } };
  return (
    <article class={"game " + g.state}>
      <header><span>{g.leagueName}</span><span class={g.state === "live" ? "livetag" : ""}>{g.state === "live" ? `● ${g.status}` : g.state === "final" ? g.status || "Final" : `${sameDay(g.start, Date.now()) ? "Today" : new Date(g.start).toLocaleDateString(undefined, { weekday: "short" })} ${clock(g.start)}`}</span></header>
      <Side t={g.away} g={g} onFollow={follow(g.away)} starred={isTeam(g.league, g.away?.id ?? "")} />
      <Side t={g.home} g={g} onFollow={follow(g.home)} starred={isTeam(g.league, g.home?.id ?? "")} />
      <footer><span>{[g.venue, g.round].filter(Boolean).join(" · ")}</span>{g.networks[0] && <span class="net">{g.networks[0]}</span>}</footer>
    </article>
  );
}

/** The Sports page: My Sports (what is followed), All events (by day, filtered by sport), and a place to choose leagues. */
export function Sports() {
  const [tab, setTab] = useState("my");
  const [games, setGames] = useState<Game[]>([]);
  const [busy, setBusy] = useState(true);
  const [, tick] = useState(0); const bump = () => tick((n) => n + 1);
  const wanted = scope();
  useEffect(() => {
    let live = true; setBusy(true);
    const run = async (force = false) => {
      const lists = await Promise.all(wanted.map((l) => loadLeague(l, force)));
      if (live) { setGames(lists.flat()); setBusy(false); }
    };
    run();
    const t = setInterval(() => run(), 30_000);
    return () => { live = false; clearInterval(t); };
  }, [wanted.join(",")]);

  const now = Date.now();
  const upcoming = useMemo(() => games.filter((g) => g.state === "live" || (g.state === "upcoming" && g.start < now + 7 * 86400_000) || (g.state === "final" && g.start > now - 18 * 3600_000)), [games]);
  const mine = upcoming.filter((g) => involves(g) || isOn(g.league)).sort((a, b) => Number(b.state === "live") - Number(a.state === "live") || a.start - b.start);
  const sport = GROUPS.includes(tab) ? tab : "";
  const everything = upcoming.filter((g) => !sport || LEAGUES.find((l) => l.key === g.league)?.group === sport).sort((a, b) => Number(b.state === "live") - Number(a.state === "live") || a.start - b.start);
  const liveNow = everything.filter((g) => g.state === "live"), rest = everything.filter((g) => g.state !== "live");
  const days = [...new Set(rest.map((g) => day(g.start)))];

  return (
    <main>
      <div class="chips">
        {[["my", "My Sports"], ["all", "All events"], ["leagues", "Leagues"], ...GROUPS.map((g) => [g, g])].map(([k, l]) => <button key={k} class={"pillb" + (tab === k ? " on" : "")} onClick={() => setTab(k)}>{l}</button>)}
      </div>
      {tab === "leagues" ? (
        <>
          <p class="note">Pick the leagues to follow. They are kept on your My Lists account, so the app shows the same ones.</p>
          {GROUPS.map((g) => <section key={g}><div class="slabel">{g}</div><div class="chips wrap">{LEAGUES.filter((l) => l.group === g).map((l) => <button key={l.key} class={"pillb" + (isOn(l.key) ? " on" : "")} onClick={() => { setLeague(l.key, !isOn(l.key)); bump(); }}>{l.name}</button>)}</div></section>)}
        </>
      ) : tab === "my" ? (
        <>
          {teams().length === 0 && leagues().length === 0 && <p class="note">Nothing followed yet. Star a team on any game, or choose leagues under Leagues. Meanwhile, All events shows the usual leagues for your country.</p>}
          {busy && mine.length === 0 && <p class="note">Loading games…</p>}
          {mine.length > 0 && <h2>Live &amp; Upcoming<small>everything you follow, soonest first</small></h2>}
          <div class="games">{mine.map((g) => <GameCard g={g} key={g.id} bump={bump} />)}</div>
          {!busy && mine.length === 0 && (teams().length > 0 || leagues().length > 0) && <p class="note">No games coming up for what you follow.</p>}
        </>
      ) : (
        <>
          {busy && everything.length === 0 && <p class="note">Loading games…</p>}
          {liveNow.length > 0 && <><h2><span class="livetag">● Live now</span></h2><div class="games">{liveNow.map((g) => <GameCard g={g} key={g.id} bump={bump} />)}</div></>}
          {days.map((d) => <section key={d}><h2>{d}</h2><div class="games">{rest.filter((g) => day(g.start) === d).map((g) => <GameCard g={g} key={g.id} bump={bump} />)}</div></section>)}
          {!busy && everything.length === 0 && <p class="note">No games found.</p>}
        </>
      )}
    </main>
  );
}
