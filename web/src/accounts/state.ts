import { load, remove, save } from "../lib/storage";

/** What each account remembers between visits, per profile: the sign-in, the titles both sides held after the last sync, and the addons already offered. */
export const get = <T>(key: string, fallback: T): T => load<T>("acct_" + key, fallback);
export const put = (key: string, value: unknown) => save("acct_" + key, value);
export const drop = (...keys: string[]) => keys.forEach((k) => remove("acct_" + k));
export const asSet = (a: string[] | null | undefined): Set<string> | null => (a ? new Set(a) : null);
