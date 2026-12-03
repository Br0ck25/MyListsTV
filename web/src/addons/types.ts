export interface CatalogDef { type: string; id: string; name: string; searchRequired: boolean; supportsSearch: boolean; genres: string[]; genreRequired: boolean }
export interface Manifest { id: string; name: string; version: string; logo?: string; types: string[]; idPrefixes: string[]; resources: string[]; catalogs: CatalogDef[] }
export interface Addon { url: string; base: string; manifest: Manifest; enabled: boolean }
export interface Video { id: string; title: string; season: number; episode: number; thumbnail?: string; overview?: string; released?: string }
export interface Meta {
  id: string; type: string; name: string; poster?: string; background?: string; logo?: string; description?: string; year?: string; rating?: string;
  runtime?: string; certification?: string; genres: string[]; cast: string[]; directors: string[]; writers: string[]; trailers: string[]; videos: Video[];
}
export interface StreamItem {
  addonName: string; addonUrl: string; url?: string; infoHash?: string; name: string; title: string; filename?: string;
  resolution: number; sizeBytes: number; cached: boolean; hdr: boolean; bingeGroup?: string; headers: Record<string, string>;
  /** The addon says a browser cannot play it as is (not web ready). */
  notWebReady: boolean;
}
