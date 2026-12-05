package tv.myliststv.launcher

import android.content.Intent
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.myliststv.launcher.data.Recs
import tv.myliststv.launcher.services.Notices

/** Home is rebuilt when the highlight colour, the side bar or the pages change: the old one must not stay held by the app-wide lists it listened to. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = App::class)
class HomeLeakTest {
    @Suppress("UNCHECKED_CAST")
    private fun listening() = (Recs::class.java.getDeclaredField("listeners").apply { isAccessible = true }.get(Recs) as List<*>).size
    private fun idle() = shadowOf(android.os.Looper.getMainLooper()).idle()

    @Test fun aClosedOrRebuiltHomeLetsGoOfTheRecordingsList() {
        val before = listening()
        val c = Robolectric.buildActivity(MainActivity::class.java).setup(); idle()
        c.pause(); idle()
        assertEquals("a Home in the background does not listen", before, listening())
        c.resume(); idle()
        c.recreate(); idle()
        assertTrue("a rebuilt Home listens once at most", listening() <= before + 1)
        c.pause().stop().destroy(); idle()
        assertEquals(before, listening())
        assertNull("the bell no longer points at a closed Home", Notices.onChange)
    }

    @Test fun closingHomeOnTheMediaPageStopsThatPage() {
        val before = listening()
        val c = Robolectric.buildActivity(MainActivity::class.java, Intent().putExtra("go", "Media")).setup()
        // The pages open once the addons have loaded, which happens off the main thread.
        val until = System.currentTimeMillis() + 10_000
        while (listening() < before + 2 && System.currentTimeMillis() < until) { idle(); Thread.sleep(20) }
        assertEquals("the Media page is open and listening too", before + 2, listening())
        c.pause().stop().destroy(); idle()
        assertEquals(before, listening())
    }
}
