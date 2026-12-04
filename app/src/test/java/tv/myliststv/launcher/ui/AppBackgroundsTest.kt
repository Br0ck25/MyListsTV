package tv.myliststv.launcher.ui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.myliststv.launcher.App

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = App::class)
class AppBackgroundsTest {
    @After fun clean() { AppBackgrounds.set("a.b", null); AppBackgrounds.set("c.d", null) }

    @Test fun eachAppKeepsItsOwnColourAndCanGoBack() {
        assertNull(AppBackgrounds.of("a.b"))
        AppBackgrounds.set("a.b", 0xFF112233.toInt()); AppBackgrounds.set("c.d", 0xFF445566.toInt())
        assertEquals(0xFF112233.toInt(), AppBackgrounds.of("a.b")); assertEquals(0xFF445566.toInt(), AppBackgrounds.of("c.d"))
        AppBackgrounds.set("a.b", null)
        assertNull(AppBackgrounds.of("a.b")); assertEquals(0xFF445566.toInt(), AppBackgrounds.of("c.d"))
    }

    @Test fun theSavedFormRoundTrips() {
        val m = mapOf("x.y" to -123, "z" to 7)
        assertEquals(m, AppBackgrounds.parse(AppBackgrounds.format(m)))
        assertEquals(emptyMap<String, Int>(), AppBackgrounds.parse("junk\nonly\ttwo\tthree\nk\tnotnumber"))
    }

    @Test fun aPictureIsReadBackAndAColourChoiceDropsIt() {
        val c = App.instance; val f = AppBackgrounds.file(c, "a.b"); f.parentFile!!.mkdirs()
        val bmp = android.graphics.Bitmap.createBitmap(8, 4, android.graphics.Bitmap.Config.ARGB_8888)
        f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        assertEquals(8, AppBackgrounds.picture(c, "a.b")!!.width)
        AppBackgrounds.set("a.b", 0xFF112233.toInt())
        assertNull(AppBackgrounds.picture(c, "a.b"))
    }
}
