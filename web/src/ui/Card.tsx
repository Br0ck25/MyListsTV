import type { Meta } from "../addons/types";
import { href } from "../lib/router";
import { cache } from "../lib/session";

export function Card({ m, wide }: { m: Pick<Meta, "id" | "type" | "name" | "poster" | "background"> & Partial<Meta>; wide?: boolean }) {
  const img = wide ? m.background ?? m.poster : m.poster;
  return (
    <a class={"card" + (wide ? " wide" : "")} href={href("details", m.type, m.id)} onClick={() => cache.set(m.type + "/" + m.id, m as Meta)} aria-label={m.name}>
      {img ? <img src={img} alt="" loading="lazy" /> : <span class="noimg">{m.name}</span>}
    </a>
  );
}

export function Strip({ title, sub, children }: { title: string; sub?: string; children: preact.ComponentChildren }) {
  return (
    <section class="row">
      <h2>{title}{sub && <small>{sub}</small>}</h2>
      <div class="strip">{children}</div>
    </section>
  );
}
