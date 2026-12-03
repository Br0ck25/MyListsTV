export interface Delta { localAdd: Set<string>; localRemove: Set<string>; remoteAdd: Set<string>; remoteRemove: Set<string> }
const minus = (a: Iterable<string>, b: Set<string>) => new Set([...a].filter((x) => !b.has(x)));

/**
 * The rule Stremio and Nuvio both use to keep a set (the watched marks of a title) the same here and in the account, as on Android.
 * [local] is what this device holds, [remote] what the account holds, [last] what both held after the last sync (null the first time: the two are joined, nothing removed).
 * What was added or removed on one side since [last] is done on the other.
 */
export function delta(local: Set<string>, remote: Set<string>, last: Set<string> | null): Delta {
  if (last == null) return { localAdd: minus(remote, local), localRemove: new Set(), remoteAdd: minus(local, remote), remoteRemove: new Set() };
  const addedLocal = minus(local, last), removedLocal = minus(last, local), addedRemote = minus(remote, last), removedRemote = minus(last, remote);
  return {
    localAdd: minus(addedRemote, local),
    localRemove: new Set([...removedRemote].filter((x) => local.has(x) && !addedLocal.has(x))),
    remoteAdd: minus(addedLocal, remote),
    remoteRemove: new Set([...removedLocal].filter((x) => remote.has(x) && !addedRemote.has(x))),
  };
}
/** What both sides hold once [d] is done: the set to remember as "last". */
export const after = (local: Set<string>, d: Delta): Set<string> => new Set([...local, ...d.localAdd].filter((x) => !d.localRemove.has(x)));
export const none = (d: Delta) => !d.localAdd.size && !d.localRemove.size && !d.remoteAdd.size && !d.remoteRemove.size;
