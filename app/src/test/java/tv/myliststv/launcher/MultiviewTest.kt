package tv.myliststv.launcher

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.myliststv.launcher.data.SportsMultiview
import tv.myliststv.launcher.screens.MultiviewActivity

/** Multiview: channels go into the first free pane and grow to four; the page opens with its panes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = App::class)
class MultiviewTest {
    @Before @After fun clean() { SportsMultiview.reset() }

    private fun box(memoryMb: Int, lowRam: Boolean = false) {
        val am = ApplicationProvider.getApplicationContext<android.content.Context>().getSystemService(android.app.ActivityManager::class.java)
        org.robolectric.Shadows.shadowOf(am).apply { setMemoryClass(memoryMb); setIsLowRamDevice(lowRam) }
    }

    @Test fun channelsFillThePanesInOrderAndTheLayoutGrowsToFour() {
        box(256)
        assertEquals(0, SportsMultiview.add("a")); assertEquals(1, SportsMultiview.add("b"))
        assertEquals(2, SportsMultiview.count)
        assertEquals("two are full: four panes", 2, SportsMultiview.add("c")); assertEquals(4, SportsMultiview.count)
        assertEquals(3, SportsMultiview.add("d")); assertEquals("all taken", -1, SportsMultiview.add("e"))
        SportsMultiview.clear(1); assertEquals("a freed pane is used first", 1, SportsMultiview.add("f"))
        SportsMultiview.toggleLayout(); assertEquals(2, SportsMultiview.count); assertEquals(2, SportsMultiview.filled())
    }

    @Test fun aLowMemoryBoxKeepsToTwoPanes() {
        box(128)
        assertEquals(2, SportsMultiview.most())
        SportsMultiview.add("a"); SportsMultiview.add("b")
        assertEquals("both taken: no third pane on a 1 GB box", -1, SportsMultiview.add("c")); assertEquals(2, SportsMultiview.count)
        SportsMultiview.toggleLayout(); assertEquals(2, SportsMultiview.count)
        box(512, lowRam = true); assertEquals(2, SportsMultiview.most())
    }

    @Test fun aPaneKeepsASmallBufferAndNothingToRewind() {
        val l = tv.myliststv.launcher.ui.PlayerEngine.liveLoadControl(pane = true)
        assertEquals(0L, l.getBackBufferDurationUs(androidx.media3.exoplayer.analytics.PlayerId.UNSET))
        assertTrue(tv.myliststv.launcher.ui.PlayerEngine.PANE_BYTES <= 16 * 1024 * 1024)
    }

    @Test fun thePageOpensWithAPanePerSlot() {
        ApplicationProvider.getApplicationContext<android.content.Context>()
        val a = Robolectric.buildActivity(MultiviewActivity::class.java, Intent(ApplicationProvider.getApplicationContext<android.content.Context>(), MultiviewActivity::class.java)).setup().get()
        fun texts(v: View, out: MutableList<String> = ArrayList()): List<String> { if (v is TextView) out += v.text.toString(); if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out); return out }
        assertEquals("two panes, each saying what to do", 2, texts(a.window.decorView).count { it.contains("playlist") || it.contains("choose a channel") })
    }
}
