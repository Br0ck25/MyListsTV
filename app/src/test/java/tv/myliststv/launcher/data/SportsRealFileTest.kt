package tv.myliststv.launcher.data

import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Reads the real wrestling file when SPORTS_FEED_DIR points at a folder holding it. Skips itself otherwise. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SportsRealFileTest {
    @Test fun wrestlingFile() {
        val f = System.getenv("SPORTS_FEED_DIR")?.let { File(it, "../wrestling.json") }?.takeIf { it.exists() }
        assumeTrue(f != null)
        val g = SportsParse.wrestling(f!!.readText())
        println("WRESTLING PARSED ${g.size} of the file's events; first ${g.firstOrNull()?.start} ${g.firstOrNull()?.title}")
        org.junit.Assert.assertTrue(g.size > 20)
    }
}
