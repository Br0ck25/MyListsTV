// Live TV playlists, guides and streams come from other people's servers, which a web page cannot read directly (no CORS headers, or plain http on an https page).
// This function fetches them on the page's behalf. It only answers pages of this site, only for http(s) addresses on the public internet, and it
// rewrites HLS playlists so their segments come through here too.

const PRIVATE = /^(localhost|.*\.local|.*\.internal|0\.0\.0\.0|127\.|10\.|192\.168\.|169\.254\.|172\.(1[6-9]|2\d|3[01])\.|\[?::1?\]?$|\[?f[cd][0-9a-f]{2}:|\[?fe80:)/i;

export async function onRequest({ request }) {
  const me = new URL(request.url);
  const from = request.headers.get("Origin") || request.headers.get("Referer") || "";
  if (request.method !== "GET" && request.method !== "HEAD") return new Response("Method not allowed", { status: 405 });
  if (from && new URL(from).host !== me.host) return new Response("Not for other sites", { status: 403 });   // a page of this site, or the address typed in (no header)
  const target = me.searchParams.get("url") || "";
  let u;
  try { u = new URL(target); } catch { return new Response("Bad address", { status: 400 }); }
  if (!/^https?:$/.test(u.protocol) || PRIVATE.test(u.hostname) || u.port && !/^(80|443|8\d{2,3}|\d{4,5})$/.test(u.port)) return new Response("Address not allowed", { status: 400 });

  const headers = new Headers();
  const ua = me.searchParams.get("ua"); headers.set("User-Agent", ua || "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36");
  const range = request.headers.get("Range"); if (range) headers.set("Range", range);
  let r;
  try { r = await fetch(u.toString(), { headers, redirect: "follow" }); } catch { return new Response("Could not reach the server", { status: 502 }); }
  const final = new URL(r.url || u.toString());
  if (PRIVATE.test(final.hostname)) return new Response("Address not allowed", { status: 400 });

  const type = r.headers.get("Content-Type") || "";
  const isM3u8 = /mpegurl/i.test(type) || /\.m3u8?$/i.test(final.pathname);
  const out = new Headers();
  for (const h of ["Content-Type", "Content-Length", "Content-Range", "Accept-Ranges", "Content-Encoding", "ETag", "Last-Modified"]) { const v = r.headers.get(h); if (v) out.set(h, v); }
  out.set("Cache-Control", "no-store");
  if (!isM3u8) return new Response(request.method === "HEAD" ? null : r.body, { status: r.status, headers: out });

  // An HLS playlist: every address in it (segments, sub-playlists, keys) is made absolute and sent back through here.
  const text = await r.text();
  const via = (a) => me.origin + "/api/proxy?url=" + encodeURIComponent(new URL(a, final).toString()) + (ua ? "&ua=" + encodeURIComponent(ua) : "");
  const body = text.split(/\r?\n/).map((line) => {
    if (!line.trim()) return line;
    if (line.startsWith("#")) return line.replace(/URI="([^"]+)"/g, (_, a) => `URI="${via(a)}"`);
    return via(line.trim());
  }).join("\n");
  out.delete("Content-Length"); out.delete("Content-Encoding"); out.set("Content-Type", "application/vnd.apple.mpegurl");
  return new Response(body, { status: r.status, headers: out });
}
