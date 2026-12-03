export interface Merge { library: string[]; addRemote: Set<string>; removeRemote: Set<string> }

/**
 * Joins this device's list [local], the account's [remote] and what both held after the last sync [last] (null the first time), as the Android app does.
 * The first time the two are joined and nothing is removed. After that, what was added or removed on one side since [last] is done on the other,
 * and a title taken off here is not brought back by the account (nor the other way round).
 */
export function merge(local: string[], remote: string[], last: Set<string> | null): Merge {
  const l = new Set(local), r = new Set(remote);
  if (last == null) return { library: [...remote.filter((x) => !l.has(x)), ...local], addRemote: diff(l, r), removeRemote: new Set() };
  const addedRemote = remote.filter((x) => !last.has(x)), removedRemote = diff(last, r);
  const addedLocal = diff(l, last), removedLocal = diff(last, l);
  return {
    library: [...addedRemote.filter((x) => !l.has(x)), ...local.filter((x) => !removedRemote.has(x) || addedLocal.has(x))],
    addRemote: diff(addedLocal, r),
    removeRemote: new Set([...removedLocal].filter((x) => r.has(x))),
  };
}
const diff = (a: Iterable<string>, b: Set<string>) => new Set([...a].filter((x) => !b.has(x)));
