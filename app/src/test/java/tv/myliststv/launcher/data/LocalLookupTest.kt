package tv.myliststv.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalLookupTest {
    private fun m(path: String, title: String, year: Int? = null, s: Int? = null, e: Int? = null) = LocalLookup.matches(path, title, year, s, e)
    private fun file(name: String, size: Long) = FileItem(name, false, size, path = name, uri = "smb://nas/x/$name")
    private fun dir(name: String) = FileItem(name, true, path = name)

    @Test fun aFilmIsFoundByItsFileNameOrByTheFolderItIsIn() {
        assertTrue(m("Movies/Inception.2010.1080p.BluRay.x264.mkv", "Inception", 2010))
        assertTrue(m("Movies/Inception (2010)/movie.mkv", "Inception", 2010))
        assertTrue(m("Movies/Inception (2010)/Inception.mkv", "Inception", 2011))
    }

    @Test fun aFilmOfAnotherYearOrTitleIsNotIt() {
        assertFalse(m("Movies/Dune.1984.mkv", "Dune", 2021))
        assertFalse(m("Movies/Inception (2010)/movie.mkv", "Interstellar", 2014))
        assertFalse(m("Movies/Inception Part Two (2014)/movie.mkv", "Inception", 2010))
    }

    @Test fun aSampleATrailerAndAnEpisodeAreNotAFilm() {
        assertFalse(m("Movies/Inception (2010)/Inception.2010.sample.mkv", "Inception", 2010))
        assertFalse(m("Movies/Inception (2010)/Inception-trailer.mp4", "Inception", 2010))
        assertFalse(m("TV/Inception/Inception.S01E01.mkv", "Inception", 2010))
        assertFalse(m("Movies/Inception (2010)/notes.txt", "Inception", 2010))
    }

    @Test fun anEpisodeIsFoundBySeasonAndEpisodeAndTheShowsName() {
        assertTrue(m("TV/Breaking Bad/Season 1/Breaking.Bad.S01E02.720p.mkv", "Breaking Bad", null, 1, 2))
        assertTrue(m("TV/Breaking Bad (2008)/Season 1/S01E02.mkv", "Breaking Bad", null, 1, 2))
        assertTrue(m("TV/Breaking Bad/Season 01/Breaking Bad - 1x02 - Cat's in the Bag.mkv", "Breaking Bad", null, 1, 2))
    }

    @Test fun anotherEpisodeOrAnotherShowIsNotIt() {
        assertFalse(m("TV/Breaking Bad/Season 1/Breaking.Bad.S01E03.mkv", "Breaking Bad", null, 1, 2))
        assertFalse(m("TV/Better Call Saul/Season 1/Better.Call.Saul.S01E02.mkv", "Breaking Bad", null, 1, 2))
        assertFalse(m("Movies/Breaking Bad (2008)/movie.mkv", "Breaking Bad", null, 1, 2))
    }

    @Test fun theIdOfAnEpisodeNamesItsSeasonAndEpisode() {
        assertEquals(2 to 3, LocalLookup.episodeOf("tt0903747:2:3"))
        assertNull(LocalLookup.episodeOf("tt0903747")); assertNull(LocalLookup.episodeOf("tt1:x:y"))
    }

    @Test fun aFolderWithOneFilmGivesThatFilmEvenWithASampleAndSubtitles() {
        val items = listOf(file("Inception.2010.mkv", 8_000), file("sample.mkv", 100), dir("Subs"))
        assertEquals("Inception.2010.mkv", LocalLookup.movieFile(items)?.name)
        assertEquals("a.mkv", LocalLookup.movieFile(listOf(file("a.mkv", 0)))?.name)
    }

    @Test fun aFolderOfSeveralFilmsOrEpisodesOrFoldersIsNotOneFilm() {
        assertNull(LocalLookup.movieFile(listOf(file("A.2010.mkv", 8_000), file("B.2011.mkv", 7_000))))
        assertNull(LocalLookup.movieFile(listOf(file("Show.S01E01.mkv", 800), file("Show.S01E02.mkv", 100))))
        assertNull(LocalLookup.movieFile(listOf(file("Movie.mkv", 8_000), dir("Season 1"))))
        assertNull(LocalLookup.movieFile(listOf(dir("A (2010)"), dir("B (2011)"))))
        assertNull(LocalLookup.movieFile(emptyList()))
    }

    @Test fun filesOnThisBoxComeBeforeTheOnesOnAShare() {
        val local = FileItem("a.mkv", false, 1, uri = "content://x/1"); val big = file("b.mkv", 9_000); val small = file("c.mkv", 10)
        assertEquals(listOf("a.mkv", "b.mkv", "c.mkv"), LocalLookup.ordered(listOf(small, big, local)).map { it.name })
    }
}
