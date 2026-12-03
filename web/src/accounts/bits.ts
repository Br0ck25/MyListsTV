/**
 * How Stremio keeps which episodes of a show are watched: one text, "<anchor video id>:<anchor length>:<bits>", the bits one per video of the show
 * (in the order its details list them), eight to a byte, low bit first, zlib-compressed and written as base64. The anchor is the last watched video
 * and its place + 1, so a list that grew is lined up again by finding the anchor.
 */
const bytesOf = (b64: string) => Uint8Array.from(atob(b64), (c) => c.charCodeAt(0));
const b64Of = (b: Uint8Array) => btoa(String.fromCharCode(...b));
async function pipe(data: Uint8Array, stream: CompressionStream | DecompressionStream): Promise<Uint8Array> {
  const w = stream.writable.getWriter(); void w.write(data as BufferSource); void w.close();
  return new Uint8Array(await new Response(stream.readable).arrayBuffer());
}
const bit = (b: Uint8Array, i: number) => i >= 0 && Math.floor(i / 8) < b.length && ((b[Math.floor(i / 8)] >> (i % 8)) & 1) === 1;

/** The videos of [videoIds] that [text] says are watched. */
export async function watchedIds(text: string | null | undefined, videoIds: string[]): Promise<Set<string>> {
  if (!text || text === "null") return new Set();
  const p = text.split(":");
  if (p.length < 3) return new Set();
  const length = Number(p[p.length - 2]);
  if (!Number.isFinite(length)) return new Set();
  let bits: Uint8Array;
  try { bits = await pipe(bytesOf(p[p.length - 1]), new DecompressionStream("deflate")); } catch { return new Set(); }
  const at = videoIds.indexOf(p.slice(0, -2).join(":"));
  if (at < 0) return new Set();   // the anchor is gone from the list: nothing can be lined up
  const offset = length - at - 1, out = new Set<string>();
  videoIds.forEach((id, i) => { const old = i + offset; if (offset === 0 ? bit(bits, i) : old >= 0 && old < videoIds.length && bit(bits, old)) out.add(id); });
  return out;
}

/** The text for "these videos of [videoIds] are watched". */
export async function write(watched: Set<string>, videoIds: string[]): Promise<string> {
  const bytes = new Uint8Array(Math.ceil(videoIds.length / 8)); let last = 0;
  videoIds.forEach((id, i) => { if (watched.has(id)) { bytes[Math.floor(i / 8)] |= 1 << (i % 8); last = i; } });
  return `${videoIds[last] ?? "undefined"}:${last + 1}:${b64Of(await pipe(bytes, new CompressionStream("deflate")))}`;
}
