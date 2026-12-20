package eu.emufii.app.music

import eu.emufii.app.audio.BedTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JukeboxLibraryTest {
    private val first = BedTrack("game", "DS", "content://games/1", "album.sdat", 1, seconds = 2.0)
    private val second = first.copy(subsong = 2)
    private val song = BedTrack("content://music/9", "", "content://music/9", title = "A\nB", gameTitle = "Artist", seconds = 1.234)
    private val queues = mapOf("game" to listOf(first, second))
    private val favorites = setOf(first.key, second.key, song.key)

    @Test
    fun ambientPlaybackHonorsAlbumAndTrackExclusions() {
        val album = JukeboxSettings(hiddenAlbums = setOf(first.game))
        assertTrue(album.excludes(first))
        assertTrue(album.excludes(second))
        val track = JukeboxSettings(hiddenTracks = setOf(first.key))
        assertEquals(listOf(second, song), listOf(first, second, song).filterNot(track::excludes))
    }

    @Test
    fun restoringAnAlbumKeepsIndividualExclusionsAndFavorites() {
        val settings = JukeboxSettings(hiddenAlbums = setOf("game"), hiddenTracks = setOf(first.key), personal = listOf(song))
        val hidden = JukeboxLibrary(queues = queues, settings = settings)
        assertEquals(listOf(song), hidden.favorites(favorites))
        assertTrue(hidden.tracksByAlbum.isEmpty())
        assertTrue(hidden.hiddenTracks.isEmpty())

        val album = settings.copy(hiddenAlbums = emptySet())
        val restored = JukeboxLibrary(queues = queues, settings = album)
        assertEquals(listOf(first), restored.hiddenTracks)
        assertEquals(listOf(second), restored.tracksByAlbum["game"])
        assertEquals(listOf(second, song), restored.favorites(favorites))

        val complete = JukeboxLibrary(queues = queues, settings = album.copy(hiddenTracks = emptySet()))
        assertEquals(listOf(first, second, song), complete.favorites(favorites))
    }

    @Test
    fun partialScanKeepsImportsAndShortTracksWithoutDuplicatingSubtracks() {
        val settings = JukeboxSettings(personal = listOf(song))
        val partial = JukeboxLibrary(index = AlbumIndex(pending = 3), settings = settings)
        assertEquals(3, partial.pending)
        assertEquals(listOf(song), partial.all)
        val complete = JukeboxLibrary(queues = queues + ("duplicate" to listOf(first)), settings = settings)
        assertEquals(listOf(first, second, song), complete.all)
    }

    @Test
    fun reselectingAnUnavailableDocumentRestoresOneEntryAtItsOriginalPosition() {
        val other = song.copy(game = "content://music/10", uri = "content://music/10")
        val previous = JukeboxSettings(personal = listOf(song, other), unavailable = listOf(song))
        val library = JukeboxLibrary(settings = previous)
        assertEquals(listOf(other), library.personal)
        assertTrue(library.favorites(favorites).isEmpty())

        val updated = song.copy(title = "Updated")
        val recovered = previous.withImports(listOf(updated, updated))
        assertEquals(listOf(updated, other), recovered.personal)
        assertTrue(recovered.unavailable.isEmpty())
        assertEquals(listOf(updated), JukeboxLibrary(settings = recovered).favorites(favorites))
        assertEquals(JukeboxSettings(personal = listOf(other)), previous.withoutImport(song.key))
    }

    @Test
    fun missingImportsSurviveSavingAndRemovalDoesNotResetExclusions() {
        val exclusions = JukeboxSettings(hiddenAlbums = setOf("game"), hiddenTracks = setOf(first.key))
        val missing = exclusions.withImports(listOf(song)).copy(unavailable = listOf(song))
        val saved = decodeImports(encodeImports(missing.personal))
        assertEquals(listOf(song), saved)
        val refreshed = exclusions.copy(personal = saved, unavailable = saved)
        val recovered = refreshed.withImports(listOf(song, song))
        assertEquals(listOf(song), JukeboxLibrary(settings = recovered).personal)
        assertEquals(exclusions, recovered.withoutImport(song.key))
    }

    @Test
    fun importMetadataSurvivesRestartAndMalformedRecordsAreIgnored() {
        assertTrue(decodeImports("broken").isEmpty())
        val saved = encodeImports(listOf(song, song))
        val partial = saved.replaceFirst("[", "[null,{},")
        assertEquals(listOf(song), decodeImports(partial))
    }
}
