package tv.myliststv.launcher.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RecStatusTest {
    private val now = 1_000_000_000_000L
    private fun rec(id: String, state: String, start: Long, stop: Long, kind: String = "rec") = Rec(id, kind, "Game $id", "ESPN", "https://img/p.png", source = "https://iptv/KEY/1.ts", startMs = start, stopMs = stop, state = state, createdAt = start)

    @Test fun onlyRecordingsThatAreWaitingGoingOrJustEndedAreShared() {
        val list = listOf(
            rec("a", Rec.SCHEDULED, now + 3_600_000, now + 7_200_000), rec("b", Rec.RECORDING, now - 600_000, now + 600_000),
            rec("c", Rec.DONE, now - 7_200_000, now - 3_600_000), rec("d", Rec.DONE, now - 3 * 86_400_000, now - 3 * 86_400_000 + 1000),
            rec("e", Rec.DOWNLOADING, now, now, kind = "dl"), rec("f", Rec.FAILED, now - 3_600_000, now - 1_800_000),
        )
        val a = RecStatus.itemsOf(list, now) { "Movies on nas" }
        assertEquals(listOf("c", "f", "b", "a"), (0 until a.length()).map { a.getJSONObject(it).getString("id") })   // oldest first; the downloads and the three-day-old one are left out
    }

    @Test fun theStreamLinkIsNeverShared() {
        val a = RecStatus.itemsOf(listOf(rec("a", Rec.SCHEDULED, now + 1000, now + 5000)), now) { "x" }
        assertFalse(a.toString().contains("KEY") || a.toString().contains("iptv"))
    }

    @Test fun otherBoxesAreListedWithoutThisOne() {
        val o = JSONObject("""{"devices":[
            {"id":"tv-1","name":"Living Room","items":[{"id":"r1","title":"Game","state":"RECORDING","startMs":${now - 1000},"stopMs":${now + 1000}},{"id":"r2","title":"Old","state":"DONE","startMs":1,"stopMs":2},{"id":"r3","title":"Missed","state":"SCHEDULED","startMs":1,"stopMs":2}]},
            {"id":"me","name":"Pixel","items":[{"id":"x","title":"Mine","state":"SCHEDULED","startMs":${now + 1000},"stopMs":${now + 2000}}]},
            {"id":"tv-2","name":"Empty","items":[]}]}""")
        val l = RecStatus.othersFrom(o, "me", now)
        assertEquals(1, l.size); assertEquals("Living Room", l[0].name); assertEquals(listOf("r1"), l[0].items.map { it.id })
        assertTrue(RecStatus.othersFrom(null, "me", now).isEmpty())
    }
}
