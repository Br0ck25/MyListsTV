import type { Addon, CatalogDef, Meta } from "./types";
import { catalog } from "./client";
import { allows } from "../lib/profiles";

export interface Row { key: string; title: string; type: string; addon: Addon; def: CatalogDef; items: Meta[] }

/** The rows Home shows: every addon catalog that needs no search or genre. Movies and shows only here; live types arrive with Live TV. */
export function homeCatalogs(addons: Addon[]): { addon: Addon; def: CatalogDef }[] {
  return addons.filter((a) => a.enabled).flatMap((addon) => addon.manifest.catalogs
    .filter((def) => !def.searchRequired && !def.genreRequired && (def.type === "movie" || def.type === "series"))
    .map((def) => ({ addon, def })));
}

export const rowTitle = (a: Addon, c: CatalogDef) => `${c.name}${c.type === "series" && !/series|show/i.test(c.name) ? " · Shows" : c.type === "movie" && !/movie|film/i.test(c.name) ? " · Movies" : ""}`;

/** Loads the rows, calling [onRow] as each arrives so Home fills in without waiting for the slowest addon. Rows keep the order of the addons and their catalogs. */
export async function loadRows(addons: Addon[], onRow: (rows: Row[]) => void): Promise<void> {
  const wanted = homeCatalogs(addons);
  const slots: (Row | null)[] = wanted.map(() => null);
  await Promise.all(wanted.map(async ({ addon, def }, i) => {
    try {
      const items = (await catalog(addon, def.type, def.id)).filter(allows).slice(0, 30);
      if (items.length) { slots[i] = { key: addon.url + def.type + def.id, title: rowTitle(addon, def), type: def.type, addon, def, items }; onRow(slots.filter((r): r is Row => !!r)); }
    } catch { /* a catalog that does not answer leaves no row */ }
  }));
}
