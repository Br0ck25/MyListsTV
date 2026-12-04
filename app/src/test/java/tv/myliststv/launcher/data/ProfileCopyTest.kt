package tv.myliststv.launcher.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.myliststv.launcher.App

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = App::class)
class ProfileCopyTest {
    private val made = ArrayList<String>()
    private fun newProfile(): String = Profiles.add("Copy", false).also { made += it }
    @After fun clean() { made.forEach { Profiles.remove(it) }; Prefs.sportsTeams = emptyList(); Prefs.liveFavs = "" }

    private fun teamsOf(id: String) = App.instance.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE).getString(Profiles.key("sportsTeams", id), "")

    @Test fun nothingIsCopiedUnlessSwitchedOn() {
        Prefs.sportsTeams = listOf("Clemson"); Prefs.liveFavs = "abc"
        val n = newProfile()
        assertEquals("", teamsOf(n)); assertNull(ProfileCopy.link(n))
        ProfileCopy.start("p1", n, emptySet(), true)
        assertEquals("", teamsOf(n)); assertNull(ProfileCopy.link(n))
    }

    @Test fun onlyTheChosenPartsAreCopied() {
        Prefs.sportsTeams = listOf("Clemson"); Prefs.liveFavs = "abc"
        val n = newProfile()
        ProfileCopy.start("p1", n, setOf(ProfileCopy.Part.SPORTS), false)
        assertEquals("Clemson", teamsOf(n))
        assertEquals("Live TV was not chosen", null, App.instance.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE).getString(Profiles.key("liveFavs", n), null))
        assertNull("no sync asked, nothing followed", ProfileCopy.link(n))
    }

    @Test fun aSyncedCopyGetsTheSourcesLaterChangesButNotOtherParts() {
        Prefs.sportsTeams = listOf("Clemson")
        val n = newProfile()
        ProfileCopy.start("p1", n, setOf(ProfileCopy.Part.SPORTS), true)
        assertEquals("p1", ProfileCopy.link(n)!!.from)
        Prefs.sportsTeams = listOf("Clemson", "Kentucky"); Prefs.liveFavs = "xyz"
        ProfileCopy.changed(ProfileCopy.Part.SPORTS); ProfileCopy.changed(ProfileCopy.Part.LIVE)
        assertEquals("Clemson\nKentucky", teamsOf(n))
        assertEquals("Live TV is not followed", null, App.instance.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE).getString(Profiles.key("liveFavs", n), null))
    }

    @Test fun libraryAndAddonsCopyAcross() {
        Library.toggle(Meta("tt1", "movie", "One", null))
        AddonStore.setFor("p1", listOf(AddonStore.Saved("https://a.example/manifest.json", true), AddonStore.Saved(AddonStore.DEFAULT_URL, true)))
        val n = newProfile()
        ProfileCopy.start("p1", n, setOf(ProfileCopy.Part.LIBRARY, ProfileCopy.Part.ADDONS), true)
        assertTrue(AddonStore.ownSaved(n).any { it.url == "https://a.example/manifest.json" })
        Library.remove("tt1")
        ProfileCopy.changed(ProfileCopy.Part.LIBRARY)
        val lib = App.instance.getSharedPreferences("library_$n", android.content.Context.MODE_PRIVATE).getString("items", "")
        assertEquals("[]", lib)
    }

    @Test fun removingTheSourceOrTheCopyEndsTheFollowing() {
        val a = newProfile(); val b = newProfile()
        ProfileCopy.start(a, b, setOf(ProfileCopy.Part.SPORTS), true)
        assertEquals(a, ProfileCopy.link(b)!!.from)
        Profiles.remove(a); made.remove(a)
        assertNull(ProfileCopy.link(b))
    }

    @Test fun theSavedFormRoundTrips() {
        val l = ProfileCopy.Link("p9", setOf(ProfileCopy.Part.LIVE, ProfileCopy.Part.ADDONS))
        val back = ProfileCopy.parse(ProfileCopy.format(l))!!
        assertEquals("p9", back.from); assertEquals(l.parts, back.parts)
        assertNull(ProfileCopy.parse("p9|")); assertNull(ProfileCopy.parse("junk"))
    }
}
