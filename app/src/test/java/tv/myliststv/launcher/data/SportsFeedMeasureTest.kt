package tv.myliststv.launcher.data

import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Measures the parser on real feed files. Skips itself unless SPORTS_FEED_DIR points at a folder of downloaded league files from the feed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SportsFeedMeasureTest {
    @Test fun parseRealLeagueFiles() {
        val dir = System.getenv("SPORTS_FEED_DIR")?.let(::File)?.takeIf { it.isDirectory }
        assumeTrue("set SPORTS_FEED_DIR to measure", dir != null)
        val files = dir!!.listFiles { f -> f.name.endsWith(".json") }!!.sortedBy { it.name }
        val rt = Runtime.getRuntime()
        System.gc(); val before = rt.totalMemory() - rt.freeMemory()
        var peak = 0L; var games = 0; var bytes = 0L; val t0 = System.nanoTime(); var slowest = "" to 0L
        val kept = ArrayList<List<SportsGame>>()
        for (f in files) {
            val t = System.nanoTime()
            val r = f.reader().use { SportsParse.espn(f.nameWithoutExtension.replaceFirst('_', '/'), it) }
            val ms = (System.nanoTime() - t) / 1_000_000
            if (ms > slowest.second) slowest = f.name to ms
            kept += r.games; games += r.games.size; bytes += f.length()
            peak = maxOf(peak, rt.totalMemory() - rt.freeMemory() - before)
        }
        println("SPORTS MEASURE: ${files.size} leagues, ${bytes / 1024} KB read, $games games, total ${(System.nanoTime() - t0) / 1_000_000} ms, slowest ${slowest.first} ${slowest.second} ms, heap growth at most ${peak / 1024} KB (kept models ${kept.sumOf { it.size }})")
        val cache = ArrayList<String>(); kept.forEach { l -> cache += l.joinToString(",") { it.json().toString() } }
        println("SPORTS MEASURE: summary cache for these leagues ${cache.sumOf { it.length } / 1024} KB")
    }
}
