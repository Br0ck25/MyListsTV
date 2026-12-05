package tv.myliststv.launcher

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.myliststv.launcher.ui.SportsHostUi
import java.time.Duration

/** The sports check runs while one of the app's screens is in front, and stops once none is, instead of waking the box every 20 seconds for nothing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = App::class)
class SportsTimerTest {
    private fun running() = field("running").getBoolean(SportsHostUi)

    private fun field(n: String) = SportsHostUi::class.java.getDeclaredField(n).apply { isAccessible = true }

    @Test fun theTimerStopsWhenNoScreenIsOpen() {
        field("started").setInt(SportsHostUi, 0); field("running").setBoolean(SportsHostUi, false)   // screens other tests left open in this process
        val c = Robolectric.buildActivity(android.app.Activity::class.java).setup()
        assertTrue(running())
        c.pause().stop()
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMinutes(2))
        assertFalse("nothing in front: no more wake-ups", running())
        c.start().resume(); assertTrue("back in front: it runs again", running())
        c.pause().stop().destroy()
    }
}
