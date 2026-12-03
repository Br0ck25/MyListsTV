// A plain in-memory localStorage, so the tests behave the same on every Node version.
const store = new Map<string, string>();
const ls = {
  getItem: (k: string) => store.get(k) ?? null, setItem: (k: string, v: string) => void store.set(k, String(v)), removeItem: (k: string) => void store.delete(k),
  clear: () => store.clear(), key: (i: number) => [...store.keys()][i] ?? null, get length() { return store.size; },
};
Object.defineProperty(globalThis, "localStorage", { value: ls, configurable: true });
export const dump = () => JSON.stringify([...store.entries()]);
