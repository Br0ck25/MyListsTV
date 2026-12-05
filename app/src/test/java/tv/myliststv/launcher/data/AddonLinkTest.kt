package tv.myliststv.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AddonLinkTest {
    private fun it(k: String, on: Boolean = true) = AddonLink.Item(k, on)
    private fun keys(p: AddonLink.Plan) = p.result.map { x -> x.key }

    @Test fun theSameAddonWhateverTheSpelling() {
        assertEquals("https://a.example/x", AddonLink.key("stremio://a.example/x/manifest.json"))
        assertEquals("https://a.example/x", AddonLink.key("https://a.example/x/"))
    }

    @Test fun firstJoinKeepsBothAndSendsWhatOnlyHereHas() {
        val p = AddonLink.plan(null, listOf(it("a"), it("b")), listOf(it("c"), it("a")), false)
        assertEquals(listOf("a", "b", "c"), keys(p)); assertTrue(p.pushRemote)
    }

    @Test fun anAddonAddedOnTheAccountComesHere() {
        val p = AddonLink.plan(listOf(it("a")), listOf(it("a"), it("b")), listOf(it("a")), false)
        assertEquals(listOf("a", "b"), keys(p)); assertFalse(p.pushRemote)
    }

    @Test fun anAddonAddedHereGoesUp() {
        val p = AddonLink.plan(listOf(it("a")), listOf(it("a")), listOf(it("a"), it("b")), false)
        assertEquals(listOf("a", "b"), keys(p)); assertTrue(p.pushRemote)
    }

    @Test fun anAddonRemovedHereIsRemovedFromTheAccount() {
        val p = AddonLink.plan(listOf(it("a"), it("b")), listOf(it("a"), it("b")), listOf(it("a")), false)
        assertEquals(listOf("a"), keys(p)); assertTrue(p.pushRemote)
    }

    @Test fun anAddonRemovedOnTheAccountGoesFromHere() {
        val p = AddonLink.plan(listOf(it("a"), it("b")), listOf(it("a")), listOf(it("a"), it("b")), false)
        assertEquals(listOf("a"), keys(p)); assertFalse(p.pushRemote)
    }

    @Test fun aNewOrderOnTheAccountIsTaken() {
        val p = AddonLink.plan(listOf(it("a"), it("b")), listOf(it("b"), it("a")), listOf(it("a"), it("b")), false)
        assertEquals(listOf("b", "a"), keys(p)); assertFalse(p.pushRemote)
    }

    @Test fun aNewOrderHereIsSent() {
        val p = AddonLink.plan(listOf(it("a"), it("b")), listOf(it("a"), it("b")), listOf(it("b"), it("a")), false)
        assertEquals(listOf("b", "a"), keys(p)); assertTrue(p.pushRemote)
    }

    @Test fun theAccountsOrderWinsWhenBothMoved() {
        val p = AddonLink.plan(listOf(it("a"), it("b"), it("c")), listOf(it("c"), it("a"), it("b")), listOf(it("b"), it("a"), it("c")), false)
        assertEquals(listOf("c", "a", "b"), keys(p))
    }

    @Test fun aSwitchChangedHereGoesUpAndOneChangedThereComesDown() {
        val sent = AddonLink.plan(listOf(it("a", true)), listOf(it("a", true)), listOf(it("a", false)), true)
        assertFalse(sent.result[0].enabled); assertTrue(sent.pushRemote)
        val got = AddonLink.plan(listOf(it("a", true)), listOf(it("a", false)), listOf(it("a", true)), true)
        assertFalse(got.result[0].enabled); assertFalse(got.pushRemote)
    }

    @Test fun aServiceWithNoSwitchKeepsThisBoxsAndDoesNotResend() {
        val p = AddonLink.plan(listOf(it("a")), listOf(it("a")), listOf(it("a", false)), false)
        assertFalse(p.result[0].enabled); assertFalse(p.pushRemote)
    }
}
