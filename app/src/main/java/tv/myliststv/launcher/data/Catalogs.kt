package tv.myliststv.launcher.data

/** Catalog, meta and search lookups across installed addons. */
object Catalogs {
    private const val CATALOG_TTL = 2L * 60_000
    private const val META_TTL = 24L * 3600_000

    fun enabled(): List<Addon> = AddonStore.loaded.filter { it.enabled }

    /** Browse rows for Home and Discover: catalogs that do not need a search term. */
    fun browseRows(type: String?, limit: Int): List<Pair<Addon, CatalogDef>> {
        val out = ArrayList<Pair<Addon, CatalogDef>>()
        for (a in enabled()) for (c in a.manifest.catalogs) {
            if (c.searchRequired || c.genreRequired) continue
            if (type != null && c.type != type) continue
            if (AddonChannels.hiddenFromHome(a)) continue
            if (c.type != "movie" && c.type != "series" && !AddonChannels.homeRow(a, c)) continue
            out += a to c
            if (out.size >= limit) return out
        }
        return out
    }

    /** Title of a browse row; also the key the owner's order and hidden lists use. */
    fun rowTitle(cat: CatalogDef): String {
        val label = when (cat.type) { "movie" -> "Movies"; "series" -> "Series"; else -> cat.type.replaceFirstChar { it.uppercase() } }
        return if (!cat.name.contains(label, true)) "${cat.name} \u00b7 $label" else cat.name
    }

    /** [cb] may run twice: once from the cache, once with fresh data. */
    fun load(addon: Addon, cat: CatalogDef, cb: (List<Meta>?, Boolean) -> Unit) {
        val url = Urls.catalog(addon.baseUrl, cat.type, cat.id)
        Http.get(url, CATALOG_TTL) { body, fromCache, _ ->
            cb(body?.let { try { Json.parseMetas(it) } catch (_: Exception) { null } }, fromCache)
        }
    }

    /** A catalog that can be filtered by genre: the addon's folder and the catalog. */
    data class GenreSource(val base: String, val cat: CatalogDef)

    /** Cinemeta's own genre lists, used for Discover and More like this when none of the addons turned on offers genres. */
    private val cinemetaGenres = listOf("Action", "Adventure", "Animation", "Biography", "Comedy", "Crime", "Documentary", "Drama", "Family", "Fantasy", "History", "Horror", "Mystery", "Romance", "Sci-Fi", "Sport", "Thriller", "War", "Western")
    private val fallbackSources = listOf(
        GenreSource(CINEMETA, CatalogDef("movie", "top", "Popular", false, true, cinemetaGenres)),
        GenreSource(CINEMETA, CatalogDef("series", "top", "Popular", false, true, cinemetaGenres + listOf("Reality-TV", "Talk-Show", "Game-Show"))),
    )

    /** The catalogs of [type] that can be filtered by genre (a list of years is not a genre list), else Cinemeta's. */
    fun genreSources(type: String): List<GenreSource> {
        val own = enabled().flatMap { a -> a.manifest.catalogs.filter { it.type == type && it.genres.isNotEmpty() && !it.searchRequired && !it.genres.all { g -> g.all(Char::isDigit) } }.map { GenreSource(a.baseUrl, it) } }
        return own.ifEmpty { fallbackSources.filter { it.cat.type == type } }
    }

    /** The genres Discover offers for [type]: those of the first catalog that has any, else every catalog's, each once. */
    fun genres(type: String): List<String> = genreSources(type).flatMap { it.cat.genres }.distinct()

    /** The catalog to ask for [genre] of [type]: the first that lists it (ignoring case). */
    fun sourceFor(type: String, genre: String): GenreSource? =
        genreSources(type).firstOrNull { it.cat.genres.any { g -> g.equals(genre, true) } }

    /** A page of [type] titles in [genre] (skipping [skip]). [cb] gets null when no catalog offers the genre or it did not answer. */
    fun byGenre(type: String, genre: String, skip: Int = 0, cb: (List<Meta>?) -> Unit) {
        val src = sourceFor(type, genre) ?: run { cb(null); return }
        val c = src.cat
        val g = c.genres.first { it.equals(genre, true) }
        Http.get(Urls.catalog(src.base, c.type, c.id, skip = skip, genre = g), CATALOG_TTL) { body, fromCache, _ ->
            if (fromCache && skip == 0 && body != null) { /* a fresh copy follows */ }
            cb(body?.let { try { Json.parseMetas(it) } catch (_: Exception) { null } })
        }
    }

    /** Searches every addon that supports it. [cb] runs on the main thread each time an answer arrives, with everything found so far (de-duplicated), so a slow addon never hides the quick ones. */
    fun search(query: String, cb: (List<Meta>) -> Unit) {
        val all = ArrayList<Meta>()
        val targets = enabled().flatMap { a -> a.manifest.catalogs.filter { it.supportsSearch && (it.type == "movie" || it.type == "series") }.map { a to it } }
        if (targets.isEmpty()) { cb(emptyList()); return }
        for ((a, c) in targets) Http.get(Urls.catalog(a.baseUrl, c.type, c.id, search = query), 10 * 60_000) { body, _, _ ->
            if (body == null) return@get
            val found = try { Json.parseMetas(body) } catch (_: Exception) { return@get }
            val seen = HashSet<String>()
            val merged = synchronized(all) { all += found; all.filter { seen.add(it.type + ":" + it.id) } }
            cb(merged)
        }
    }

    /** The standard Stremio metadata addon. Used only to fill in what the catalog addon lacks (logo, country, awards, writers, episodes). */
    private const val CINEMETA = "https://v3-cinemeta.strem.io"

    /** [cb] may run more than once: first with what the catalog addon knows, then again with extra details merged in. */
    fun meta(type: String, id: String, fallback: Meta?, cb: (Meta?) -> Unit) {
        var best: Meta? = fallback
        primaryMeta(type, id, fallback) { m -> best = m; cb(m) }
        if (Prefs.extraDetails && id.startsWith("tt") && (type == "movie" || type == "series"))
            Http.get(Urls.meta(CINEMETA, type, id), META_TTL) { body, _, _ ->
                val extra = body?.let { try { Json.parseMeta(it) } catch (_: Exception) { null } } ?: return@get
                best = fillGaps(best ?: extra, extra); cb(best)
            }
    }

    private fun primaryMeta(type: String, id: String, fallback: Meta?, cb: (Meta?) -> Unit) {
        val providers = enabled().filter { a ->
            val r = a.manifest.resources["meta"] ?: return@filter false
            (r.types.isEmpty() || type in r.types) && (r.idPrefixes.isEmpty() || r.idPrefixes.any { id.startsWith(it) })
        }
        if (providers.isEmpty()) { cb(fallback); return }
        var delivered = false
        Http.get(Urls.meta(providers[0].baseUrl, type, id), META_TTL) { body, _, _ ->
            if (delivered && body == null) return@get
            val m = body?.let { try { Json.parseMeta(it) } catch (_: Exception) { null } }
            if (m != null) { delivered = true; cb(mergeMeta(m, fallback)) }
            else if (!delivered) { delivered = true; channelByName(providers[0].baseUrl, type, id, fallback, cb) }
        }
    }

    /**
     * A My Lists channel's tile in a catalog can carry a different id from the one the addon answers details for, so its details come back
     * empty. The account's sync list names the channel with the id the addon does answer to: look it up by name and ask again.
     */
    private fun channelByName(base: String, type: String, id: String, fallback: Meta?, cb: (Meta?) -> Unit) {
        val link = Prefs.accountLink
        if (!id.startsWith("channel_") || fallback == null || link.isEmpty()) { cb(fallback); return }
        Http.get(ChannelIds.syncUrl(link), 10 * 60_000L) { text, _, _ ->
            val alt = text?.let { ChannelIds.byName(it, fallback.name) }
            if (alt == null || alt == id) { cb(fallback); return@get }
            Http.get(Urls.meta(base, type, alt), META_TTL) { body, _, _ ->
                body?.let { try { Json.parseMeta(it) } catch (_: Exception) { null } }?.let { cb(mergeMeta(it, fallback)) }
            }
        }
    }

    /** Keeps everything [base] has and takes from [extra] only what [base] lacks. */
    fun fillGaps(base: Meta, extra: Meta): Meta = base.copy(
        poster = base.poster ?: extra.poster, background = base.background ?: extra.background, logo = base.logo ?: extra.logo,
        description = base.description ?: extra.description, year = base.year ?: extra.year, rating = base.rating ?: extra.rating,
        runtime = base.runtime ?: extra.runtime, certification = base.certification ?: extra.certification,
        genres = base.genres.ifEmpty { extra.genres }, cast = base.cast.ifEmpty { extra.cast }, directors = base.directors.ifEmpty { extra.directors },
        writers = base.writers.ifEmpty { extra.writers }, trailers = base.trailers.ifEmpty { extra.trailers },
        country = base.country ?: extra.country, awards = base.awards ?: extra.awards, videos = base.videos.ifEmpty { extra.videos }, status = base.status ?: extra.status,
    )

    /** Detail data wins, but anything missing there (a poster, say) is kept from the catalog item. */
    fun mergeMeta(detail: Meta, base: Meta?): Meta = if (base == null) detail else fillGaps(detail, base)
}
