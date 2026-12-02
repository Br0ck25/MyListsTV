package tv.myliststv.launcher.data

import android.content.Context
import org.json.JSONObject

/**
 * The teams of the big leagues, for the Follow page, so a team can be picked before any game of it has been seen. It is a data file shipped with the
 * app (assets/sports_teams.json: ids are the feed's, names are the short names the feed uses in games); it is not fetched at run time. A team the file
 * does not know (a new club) still appears once the feed shows a game of it. Call off the main thread.
 */
object SportsTeamBook {
    fun load(c: Context): Map<String, List<SportsTeam>> = try {
        c.assets.open("sports_teams.json").use { s ->
            val o = JSONObject(s.readBytes().toString(Charsets.UTF_8))
            o.keys().asSequence().associateWith { k ->
                val a = o.getJSONArray(k)
                (0 until a.length()).map { i -> val r = a.getJSONArray(i); SportsTeam(r.getString(0), r.getString(1), r.optString(2), r.optString(3).ifEmpty { null }, 0, null) }
            }
        }
    } catch (_: Exception) { emptyMap() }
}
