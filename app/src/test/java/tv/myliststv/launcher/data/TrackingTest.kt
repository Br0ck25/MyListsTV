package tv.myliststv.launcher.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TrackingTest {
    @Test fun traktTokensCarryAnEndTime() {
        val (a, r, e) = Tracking.parseTokens(Tracking.Service.TRAKT, JSONObject("""{"access_token":"A","refresh_token":"R","expires_in":7200}"""))
        assertEquals("A", a); assertEquals("R", r); assertTrue(e > System.currentTimeMillis())
    }
    @Test fun simklTokensNeverEnd() {
        val (a, r, e) = Tracking.parseTokens(Tracking.Service.SIMKL, JSONObject("""{"access_token":"A","result":"OK"}"""))
        assertEquals("A", a); assertNull(r); assertEquals(0L, e)
    }
    @Test fun aRefreshWithoutANewRefreshTokenKeepsTheOld() {
        assertEquals("OLD", Tracking.parseTokens(Tracking.Service.MDBLIST, JSONObject("""{"access_token":"A","expires_in":60}"""), "OLD").second)
    }
}
