package tv.myliststv.launcher.data

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Live content from addons whose catalogs are not movies or shows (a type such as "sport", "tv" or "channel"). Their event lists are rows on Home (unless the addon is
 * hidden from Home); their 24/7 channel lists are channels in Live TV, each addon under a tab of its own that can be hidden like any other category. A channel has no
 * direct link until it is played: its address here is "addon://<type>/<id>", and [resolve] asks the stream addons for the real one.
 */
object AddonChannels {
    private val LIVE_TYPES = setOf("tv", "sport", "sports", "event", "events", "channel", "live")
    private const val SCHEME = "addon://"
    private const val MAX_HOME_ROWS = 6

    fun isLiveType(type: String) = type.lowercase() in LIVE_TYPES

    /** A catalog of channels (24/7), as opposed to one of events. */
    fun isChannels(c: CatalogDef) = c.type.lowercase().let { it == "tv" || it == "channel" } || c.id.contains("channel", true) || c.name.contains("channel", true)

    fun hiddenFromHome(a: Addon) = a.manifestUrl in Prefs.homeHiddenAddons
    fun hasLive(a: Addon) = a.manifest.catalogs.any { !it.searchRequired && !it.genreRequired && isLiveType(it.type) && !isChannels(it) }

    /** Whether Home shows [c] of [a]: a live event list, a few per addon, when the addon is not hidden from Home. */
    fun homeRow(a: Addon, c: CatalogDef): Boolean {
        if (hiddenFromHome(a) || !isLiveType(c.type) || isChannels(c)) return false
        val eligible = a.manifest.catalogs.filter { !it.searchRequired && !it.genreRequired && isLiveType(it.type) && !isChannels(it) }
        return eligible.indexOf(c) in 0 until MAX_HOME_ROWS
    }

    private fun catalogs(): List<Pair<Addon, CatalogDef>> =
        Catalogs.enabled().flatMap { a -> a.manifest.catalogs.filter { !it.searchRequired && !it.genreRequired && isLiveType(it.type) && isChannels(it) }.take(2).map { a to it } }

    /** True when an installed addon lists 24/7 channels (so Live TV has something even with no playlist). */
    fun available() = catalogs().isNotEmpty()

    fun addressOf(type: String, id: String) = SCHEME + type + "/" + URLEncoder.encode(id, "UTF-8")
    fun isAddress(url: String) = url.startsWith(SCHEME)
    private fun parts(url: String): Pair<String, String> = url.removePrefix(SCHEME).let { it.substringBefore('/') to URLDecoder.decode(it.substringAfter('/'), "UTF-8") }

    /** Every channel the addons list, each under its addon's name. Asks every addon at once and blocks until all answer: call it off the main thread. */
    fun channels(firstNumber: Int): List<LiveTv.Channel> {
        val cats = catalogs()
        val answers = arrayOfNulls<List<Meta>>(cats.size)
        val threads = cats.mapIndexed { i, (a, c) ->
            Thread { answers[i] = try { Http.send("GET", Urls.catalog(a.baseUrl, c.type, c.id), null).second.let { Json.parseMetas(it) } } catch (_: Exception) { emptyList() } }.also { it.start() }
        }
        threads.forEach { it.join(15_000) }
        val found = ArrayList<LiveTv.Channel>(); var n = firstNumber; val seen = HashSet<String>()
        cats.forEachIndexed { i, (a, c) ->
            for (m in answers[i].orEmpty()) {
                val url = addressOf(m.type.ifEmpty { c.type }, m.id)
                if (!seen.add(url)) continue
                found += LiveTv.Channel(key = "addon:" + a.manifestUrl.hashCode() + ":" + m.id, number = n++, name = m.name, logo = m.logo ?: m.poster, group = a.manifest.name, url = url, epgId = "")
            }
        }
        return found
    }

    /** The first stream with a direct link for a channel address, or null. [cb] runs on the main thread. */
    fun resolve(url: String, cb: (StreamItem?) -> Unit) {
        val (type, id) = parts(url)
        StreamResolver.resolve(type, id, StreamResolver.DEFAULT_TIMEOUT_MS, StreamResolver.Session({ _, _ -> }, { items, _ -> cb(items.firstOrNull { Downloads.saveable(it) }) }))
    }
}
