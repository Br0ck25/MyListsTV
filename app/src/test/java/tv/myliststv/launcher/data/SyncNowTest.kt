package tv.myliststv.launcher.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncNowTest {
    @Test fun anAnswerThatWorkedSaysNothing() = assertEquals("", SyncNow.said("Shares", 200, JSONObject().put("ok", true)))

    @Test fun aRejectedSignInSaysToSignInAgain() {
        assertTrue(SyncNow.said("Shares", 404, JSONObject().put("error", "Target not found")).contains("Sign out and in again"))
        assertTrue(SyncNow.said("Addons", 401, null).startsWith("Addons:"))
    }

    @Test fun otherFailuresGiveTheServersReasonOrTheCode() {
        assertEquals("Library: Too many requests.", SyncNow.said("Library", 429, JSONObject().put("error", "Too many requests.")))
        assertEquals("Shares: no answer (HTTP 502)", SyncNow.said("Shares", 502, null))
    }
}
