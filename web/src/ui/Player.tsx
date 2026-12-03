import { useEffect, useRef, useState } from "preact/hooks";
import { play, setPlay } from "../lib/session";
import { markWatched, reportProgress, saveProgress } from "../lib/library";
import { playsInBrowser } from "../addons/rank";
import { Icon } from "./Icon";

const clock = (t: number) => { if (!isFinite(t) || t < 0) t = 0; const h = Math.floor(t / 3600), m = Math.floor((t % 3600) / 60), s = Math.floor(t % 60); return (h ? h + ":" + String(m).padStart(2, "0") : m) + ":" + String(s).padStart(2, "0"); };

/** Plays the chosen source in the browser's own player. Direct files play natively; HLS uses hls.js where the browser has no HLS of its own. A source that fails is replaced by the next playable one. */
export function Player() {
  const info = play;
  const video = useRef<HTMLVideoElement>(null);
  const [index, setIndex] = useState(info?.index ?? 0);
  const [note, setNote] = useState("");
  const [lastSave, setLastSave] = useState(0);
  const [shown, setShown] = useState(true);       // the controls fade out while playing, and any tap brings them back
  const [playing, setPlaying] = useState(false);
  const [pos, setPos] = useState({ t: 0, d: 0 });
  const hide = useRef(0);
  const wake = () => { setShown(true); clearTimeout(hide.current); hide.current = window.setTimeout(() => { if (video.current && !video.current.paused) setShown(false); }, 3500); };
  const toggle = () => { const v = video.current!; v.paused ? v.play().catch(() => {}) : v.pause(); wake(); };
  const skip = (by: number) => { const v = video.current!; v.currentTime = Math.max(0, Math.min(v.duration || 1e9, v.currentTime + by)); wake(); };

  useEffect(() => {
    if (!info) { history.back(); return; }
    const v = video.current!, s = info.streams[index];
    if (!s?.url) return;
    let hls: { destroy(): void } | null = null; let gone = false;
    setNote("Loading…");
    const isHls = /\.m3u8(\?|$)/i.test(s.url);
    if (isHls && !v.canPlayType("application/vnd.apple.mpegurl")) {
      import("hls.js").then(({ default: Hls }) => {   // loaded only when a live stream needs it
        if (gone) return;
        if (!Hls.isSupported()) { fail(); return; }
        const h = new Hls(); hls = h;
        h.loadSource(s.url!); h.attachMedia(v);
        h.on(Hls.Events.ERROR, (_: unknown, d: { fatal?: boolean }) => { if (d.fatal) fail(); });
      });
    } else v.src = s.url;
    const fail = () => {
      const nextOk = info.streams.findIndex((x, i) => i > index && playsInBrowser(x) !== "no");
      if (nextOk >= 0) { setNote("That source would not play. Trying the next one…"); setIndex(nextOk); } else setNote("None of the sources would play in this browser.");
    };
    const onErr = () => fail();
    const onMeta = () => { setNote(""); if (info.resumeSec > 5 && index === info.index) v.currentTime = info.resumeSec; v.play().catch(() => { /* the viewer taps play */ }); };
    v.addEventListener("error", onErr); v.addEventListener("loadedmetadata", onMeta);
    return () => { gone = true; v.removeEventListener("error", onErr); v.removeEventListener("loadedmetadata", onMeta); hls?.destroy(); v.removeAttribute("src"); v.load(); };
  }, [index]);

  const save = (done = false) => {
    const v = video.current;
    if (!info || !v || !v.duration || !isFinite(v.duration)) return;
    const m = info.meta;
    if (m.id.startsWith("live:")) return;   // a live channel has no place to resume
    const p = { id: m.id, type: m.type, name: m.name, poster: m.poster, background: m.background, videoId: info.videoId, season: info.season, episode: info.episode, episodeTitle: info.episodeTitle, positionSec: done ? v.duration : v.currentTime, durationSec: v.duration, at: Date.now() };
    saveProgress(p); reportProgress(p);
    if (done || v.currentTime / v.duration > 0.9) markWatched(info.videoId);
  };

  if (!info) return null;
  const s = info.streams[index];
  return (
    <div class="player">
      <video ref={video} autoplay playsInline onClick={() => (shown ? setShown(false) : wake())}
        onPlay={() => { setPlaying(true); wake(); }} onPlaying={() => setPlaying(true)} onPause={() => { setPlaying(false); setShown(true); save(); }}
        onTimeUpdate={() => { const v = video.current!; setPos({ t: v.currentTime, d: v.duration }); const t = Date.now(); if (t - lastSave > 5000) { setLastSave(t); save(); } }}
        onEnded={() => save(true)} />
      <div class={"ui" + (shown ? "" : " off")}>
        <button class="back" aria-label="Back" onClick={() => { save(); setPlay(null); history.back(); }}><Icon name="back" /></button>
        <div class="top"><b>{info.meta.name}</b><small>{info.season > 0 ? `S${info.season} · E${info.episode}${info.episodeTitle ? ` · ${info.episodeTitle}` : ""}` : ""}</small></div>
        <div class="mid">
          <button class="pc" aria-label="Back 10 seconds" onClick={() => skip(-10)}><Icon name="rewind" size={36} /></button>
          <button class="pc big" aria-label={playing ? "Pause" : "Play"} onClick={toggle}><Icon name={playing ? "pause" : "play"} size={48} /></button>
          <button class="pc" aria-label="Forward 10 seconds" onClick={() => skip(10)}><Icon name="forward" size={36} /></button>
        </div>
        {!info.meta.id.startsWith("live:") ? <div class="bottom">
          <input type="range" class="seek" min={0} max={pos.d || 0} step={1} value={pos.t} aria-label="Seek" onInput={(e) => { video.current!.currentTime = Number((e.target as HTMLInputElement).value); wake(); }} style={{ "--p": pos.d ? (pos.t / pos.d) * 100 + "%" : "0%" } as preact.JSX.CSSProperties} />
          <div class="times"><span>{clock(pos.t)}</span><span class="src">{s?.addonName}{s?.resolution ? ` · ${s.resolution}p` : ""}</span><span>{clock(pos.d)}</span></div>
        </div> : <div class="bottom"><div class="times"><span class="live">● Live</span><span class="src">{s?.addonName}</span></div></div>}
      </div>
      {note && <p class="toast">{note}</p>}
    </div>
  );
}
