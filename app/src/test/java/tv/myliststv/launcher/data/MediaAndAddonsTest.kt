package tv.myliststv.launcher.data

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.myliststv.launcher.App

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = App::class)
class MediaAndAddonsTest {
    private fun cat(type: String, id: String, name: String) = CatalogDef(type, id, name, false, false)

    @Test fun channelCatalogsAreToldFromEventCatalogs() {
        assertTrue(AddonChannels.isChannels(cat("sport", "sports_channels", "Live Channels")))
        assertTrue(AddonChannels.isChannels(cat("tv", "x", "Anything")))
        assertFalse(AddonChannels.isChannels(cat("sport", "sports_live", "Live Now")))
        assertTrue(AddonChannels.isLiveType("Sport")); assertFalse(AddonChannels.isLiveType("movie"))
    }

    @Test fun channelAddressesRoundTrip() {
        val a = AddonChannels.addressOf("sport", "ch:1/ä b")
        assertTrue(AddonChannels.isAddress(a)); assertFalse(AddonChannels.isAddress("https://x/y.m3u8"))
    }

    @Test fun showFoldersAreNamedForTheShowNotTheSeason() {
        assertEquals("Breaking Bad", FileMeta.showTitle("Breaking Bad"))
        assertNull(FileMeta.showTitle("Season 2")); assertNull(FileMeta.showTitle("S01")); assertNull(FileMeta.showTitle("Specials"))
        assertNull("an episode file is not a show", FileMeta.showTitle("Show.S01E02.mkv"))
    }

    @Test fun anEpisodeFileIsRecordedUnderTheShowAndPlayedFromThere() {
        val f = FileItem("Show.Name.S02E05.1080p.mkv", false, 10, uri = "content://v/1")
        assertTrue(LocalMedia.record("tt1", f, false))
        assertEquals("content://v/1", LocalMedia.find(LocalMedia.episodeId("tt1", 2, 5))?.uri)
        assertTrue(LocalMedia.has("tt1")); assertFalse(LocalMedia.has("tt2"))
        assertFalse("a name with no episode says nothing", LocalMedia.record("tt1", FileItem("Extras.mkv", false, 1, uri = "u"), false))
        assertTrue(LocalMedia.record("tt9", FileItem("Film.2010.mkv", false, 1, uri = "content://v/2"), true))
        assertEquals("content://v/2", LocalMedia.find("tt9")?.uri)
    }
}

class EmojiTest {
    @org.junit.Test fun emojiAreTakenOutOfNames() {
        org.junit.Assert.assertEquals("Nuvio Live Sports", Emoji.strip("\uD83C\uDFC6 Nuvio Live Sports"))
        org.junit.Assert.assertEquals("Canal+ 9 Dk", Emoji.strip("\uD83D\uDCFA Canal+ 9 Dk"))
        org.junit.Assert.assertEquals("Sky Sports 1", Emoji.strip("Sky Sports \u26BD 1"))
        org.junit.Assert.assertEquals("Amélie", Emoji.strip("Amélie"))
        org.junit.Assert.assertEquals("\uD83C\uDFC6", Emoji.strip("\uD83C\uDFC6"))
    }
}
