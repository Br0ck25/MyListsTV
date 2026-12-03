import { useEffect, useState } from "preact/hooks";

/** Routes are hash paths (#/details/movie/tt123), so the app is static files that need no server rules. */
export const parse = (hash: string): string[] => hash.replace(/^#\/?/, "").split("/").filter(Boolean).map(decodeURIComponent);
export const href = (...parts: string[]) => "#/" + parts.map(encodeURIComponent).join("/");

export function useRoute(): string[] {
  const [route, setRoute] = useState(() => parse(location.hash));
  useEffect(() => {
    const on = () => setRoute(parse(location.hash));
    addEventListener("hashchange", on);
    return () => removeEventListener("hashchange", on);
  }, []);
  return route;
}
