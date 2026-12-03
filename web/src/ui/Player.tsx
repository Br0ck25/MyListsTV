import { useEffect, useRef, useState } from "preact/hooks";
import { play, setPlay } from "../lib/session";
import { markWatched, reportProgress, saveProgress } from "../lib/library";
import { playsInBrowser } from "../addons/rank";

/** Plays the chosen source in the browser's own player. Direct files play natively; HLS uses hls.js where the browser has no HLS of its own. A source that fails is replaced by the next playable one. */
export function Player() {
  const info = play;
  const video = useRef<HTMLVideoElement>(null);
  const [index, setIndex] = useState(info?.index ?? 0);
  const [note, setNote] = useState("");
  const [lastSave, setLastSave] = useState(0);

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
    const p = { id: m.id, type: m.type, name: m.name, poster: m.poster, background: m.background, videoId: info.videoId, season: info.season, episode: info.episode, episodeTitle: info.episodeTitle, positionSec: done ? v.duration : v.currentTime, durationSec: v.duration, at: Date.now() };
    saveProgress(p); reportProgress(p);
    if (done || v.currentTime / v.duration > 0.9) markWatched(info.videoId);
  };

  if (!info) return null;
  const s = info.streams[index];
  return (
    <div class="player">
      <video ref={video} controls autoplay playsInline
        onTimeUpdate={() => { const t = Date.now(); if (t - lastSave > 5000) { setLastSave(t); save(); } }}
        onPause={() => save()} onEnded={() => save(true)} />
      <button class="back" aria-label="Back" onClick={() => { save(); setPlay(null); history.back(); }}>←</button>
      <div class="top"><b>{info.meta.name}</b>{info.season > 0 && <small> S{info.season} E{info.episode}{info.episodeTitle ? ` · ${info.episodeTitle}` : ""}</small>}<small class="src">{s?.addonName}{s?.resolution ? ` · ${s.resolution}p` : ""}</small></div>
      {note && <p class="toast">{note}</p>}
    </div>
  );
}
