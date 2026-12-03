import { ICONS } from "./icons-data";

/** One of the Android app's own icons (same shapes), drawn in the current text colour. */
export function Icon({ name, size = 24 }: { name: string; size?: number }) {
  const [vp, ...paths] = (ICONS[name] ?? "24|").split("|");
  return <svg class="ic" width={size} height={size} viewBox={`0 0 ${vp} ${vp}`} fill="currentColor" aria-hidden="true">{paths.map((d, i) => <path key={i} d={d} />)}</svg>;
}
