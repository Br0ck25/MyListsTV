package tv.myliststv.launcher.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import tv.myliststv.launcher.services.RecService

/**
 * "Record every episode": a show on a channel that is recorded each time the guide lists it. The guide is looked at when the app loads it and every few hours in the
 * background; each airing that is not scheduled yet is scheduled with the rule's early start, late end and place. A show that airs again the same day is not recorded
 * twice, an airing the viewer cancelled is not put back, and a rule can keep only the last few recordings.
 */
class RecRule(
    val id: String,
    val title: String,
    val channelKey: String,
    val channelName: String,
    var target: String,
    var pre: Int,
    var post: Int,
    /** 0 keeps every recording; otherwise only this many of the newest. */
    var keepLast: Int = 0,
    val logo: String? = null,
    var skipped: Set<Long> = emptySet(),
) {
    fun json(): JSONObject = JSONObject().put("id", id).put("title", title).put("ch", channelKey).put("chName", channelName).put("target", target).put("pre", pre).put("post", post)
        .put("keep", keepLast).put("logo", logo ?: "").put("skipped", JSONArray(skipped.toList()))
}

object RecRules {
    private lateinit var sp: SharedPreferences
    private val list = java.util.concurrent.CopyOnWriteArrayList<RecRule>()
    private const val ONCE_PER_MS = 20 * 3600_000L

    fun init(c: Context) {
        sp = c.getSharedPreferences("recrules", Context.MODE_PRIVATE)
        list.clear()
        try {
            val a = JSONArray(sp.getString("list", "[]"))
            for (i in 0 until a.length()) a.getJSONObject(i).let { o ->
                val sk = o.optJSONArray("skipped")?.let { j -> (0 until j.length()).map { j.optLong(it) }.toSet() } ?: emptySet()
                list += RecRule(o.getString("id"), o.optString("title"), o.optString("ch"), o.optString("chName"), o.optString("target", Rec.DEVICE), o.optInt("pre"), o.optInt("post"), o.optInt("keep"), o.optString("logo").ifEmpty { null }, sk)
            }
        } catch (_: Exception) { }
    }

    fun all(): List<RecRule> = list.toList()
    fun forShow(title: String, channelKey: String) = list.firstOrNull { it.channelKey == channelKey && key(it.title) == key(title) }
    private fun save() { sp.edit().putString("list", JSONArray().also { a -> list.forEach { a.put(it.json()) } }.toString()).apply(); Recs.changed() }
    fun add(r: RecRule) { list.removeAll { it.id == r.id }; list += r; save() }
    fun remove(id: String) { list.removeAll { it.id == id }; save() }
    fun skip(ruleId: String, progStart: Long) { list.firstOrNull { it.id == ruleId }?.let { it.skipped = it.skipped + progStart; save() } }

    /** A guide title as a key: no marks in brackets (a year, S5E2), no case, no punctuation. */
    fun key(title: String) = title.lowercase().replace(Regex("""[(\[][^)\]]*[)\]]"""), "").filter { it.isLetterOrDigit() }

    /** Schedules what the guide now lists for every rule, then trims each rule to the recordings it keeps. Safe to call often. */
    @Synchronized fun scan(c: Context) {
        if (list.isEmpty() || LiveTv.channels.isEmpty()) return
        val now = System.currentTimeMillis()
        var added = false
        for (rule in list) {
            val ch = LiveTv.channels.firstOrNull { it.key == rule.channelKey } ?: continue
            val mine = Recs.all().filter { it.seriesId == rule.id }
            for (p in LiveTv.programmes(ch)) {
                if (p.stop <= now || key(p.title) != key(rule.title)) continue
                if (p.start in rule.skipped) continue
                if (mine.any { it.progStartMs == p.start }) continue
                if (mine.any { it.state != Rec.FAILED && Math.abs(it.progStartMs - p.start) < ONCE_PER_MS }) continue   // a repeat the same day
                val r = Rec(Recs.newId("r"), "rec", p.title, ch.name, ch.logo, source = ch.url, userAgent = ch.userAgent, target = rule.target, seriesId = rule.id,
                    startMs = maxOf(p.start - rule.pre * 60_000L, now), stopMs = p.stop + rule.post * 60_000L, progStartMs = p.start, progStopMs = p.stop, state = Rec.SCHEDULED)
                Recs.add(r); added = true
            }
            if (rule.keepLast > 0) Recs.all().filter { it.seriesId == rule.id && it.done }.sortedByDescending { it.progStartMs }.drop(rule.keepLast).forEach { RecService.delete(c, it) }
        }
        if (added) { Recs.flush(); RecService.arm(c); if (Recs.all().any { it.state == Rec.SCHEDULED && it.startMs <= now + 5_000L }) RecService.kick(c) }
    }
}
