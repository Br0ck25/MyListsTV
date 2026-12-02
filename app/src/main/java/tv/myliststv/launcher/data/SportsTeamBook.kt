package tv.myliststv.launcher.data

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken

/**
 * The teams of the big leagues, for the Follow page, so a team can be picked before any game of it has been seen, with its colour and place
 * ("Kentucky", "Lexington"). It is a data file shipped with the app (assets/sports_teams.json: ids are the feed's, names are the short names the feed uses in games);
 * it is not fetched at run time, and is read as a stream. A team the file does not know (a new club) still appears once the feed shows a game of it. Call off the main thread.
 */
object SportsTeamBook {
    /** Every team's colour by "league|id", filled when the file is read (small: a number for each team), so a card can use it when the feed gave none. */
    @Volatile private var colors: Map<String, Int> = emptyMap()
    fun colorOf(league: String, id: String): Int = colors["$league|$id"] ?: 0

    /** A league's own logo (assets/sports_leagues.json, made once from ESPN's league pictures), by its key. Filled when the file is read. */
    @Volatile private var logos: Map<String, String> = emptyMap()
    fun leagueLogo(league: String): String? = logos[league]

    private fun loadLogos(c: Context) {
        try {
            JsonReader(java.io.InputStreamReader(c.assets.open("sports_leagues.json"), Charsets.UTF_8)).use { r ->
                val m = HashMap<String, String>(); r.beginObject(); while (r.hasNext()) { val k = r.nextName(); m[k] = r.nextString() }; r.endObject(); logos = m
            }
        } catch (_: Exception) { }
    }

    fun load(c: Context): Map<String, List<SportsTeam>> = try {
        val out = LinkedHashMap<String, List<SportsTeam>>()
        loadLogos(c)
        JsonReader(java.io.InputStreamReader(c.assets.open("sports_teams.json"), Charsets.UTF_8)).use { r ->
            r.beginObject()
            while (r.hasNext()) {
                val key = r.nextName(); val list = ArrayList<SportsTeam>()
                r.beginArray()
                while (r.hasNext()) {
                    r.beginArray()
                    fun s(): String = if (r.peek() == JsonToken.NULL) { r.nextNull(); "" } else r.nextString()
                    val id = s(); val name = s(); val abbr = s(); val logo = s(); val hex = s(); val place = s()
                    while (r.hasNext()) r.skipValue()
                    r.endArray()
                    list += SportsTeam(id, name, abbr, logo.ifEmpty { null }, if (hex.length == 6) hex.toIntOrNull(16)?.let { it or (0xFF shl 24) } ?: 0 else 0, null, place)
                }
                r.endArray(); out[key] = list
            }
            r.endObject()
        }
        colors = out.flatMap { (k, l) -> l.filter { it.color != 0 }.map { "$k|${it.id}" to it.color } }.toMap()
        out
    } catch (_: Exception) { emptyMap() }
}
