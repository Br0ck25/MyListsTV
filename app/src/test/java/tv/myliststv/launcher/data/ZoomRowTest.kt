package tv.myliststv.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ZoomRowTest {
    @Test fun theZoomRowMovesBothSidesTogether() {
        val z = Zoom().zoomedBy(10)
        assertEquals(110, z.w); assertEquals(110, z.h); assertEquals(110, z.overall)
        assertEquals("position is left alone", 0, z.x)
    }

    @Test fun itKeepsAWidthAndHeightThatWereSetApart() {
        val z = Zoom(w = 120, h = 100).zoomedBy(5)
        assertEquals(125, z.w); assertEquals(105, z.h)
    }

    @Test fun itStopsAtTheLimits() {
        assertEquals(Zoom.MAX, Zoom(w = 249, h = 249).zoomedBy(10).w)
        assertEquals(Zoom.MIN, Zoom(w = 52, h = 52).zoomedBy(-10).h)
    }
}
