package eu.emufii.app.audio

import eu.emufii.app.audio.JukeboxController.Mode
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JukeboxControllerTest {
    private fun album(game: String, console: String) = (1..3).map {
        BedTrack(game, console, "content://games/$game", "audio.sdat", it, "$game$it")
    }

    private val a = album("A", "DS")
    private val b = album("B", "PSP")
    private val songs = a + b
    private val local = BedTrack("local", "", "content://music/one")
    private val favorites = songs.take(4).mapTo(mutableSetOf()) { it.key }

    private fun controller(seed: Int = 7) = JukeboxController(Random(seed)).apply {
        update(songs + local, favorites, setOf(local.key))
    }

    private fun JukeboxController.playNext(): BedTrack {
        val pick = checkNotNull(next())
        assertTrue(heard(pick))
        assertFalse(heard(pick))
        return pick.track
    }

    @Test fun ambientPlaybackCyclesThroughEveryEligibleSubsong() {
        val background = SoundtrackQueue(Random(31))
        var previous: BedTrack? = null
        repeat(10) {
            val cycle = mutableSetOf<BedTrack>()
            repeat(songs.size) {
                val track = checkNotNull(background.next(songs + a))
                assertNotEquals(previous, track)
                assertTrue(cycle.add(track))
                background.heard(track)
                previous = track
            }
            assertEquals(songs.toSet(), cycle)
        }
    }

    @Test fun anUnheardPreloadDoesNotResetTheShuffleWhenTheCatalogGrows() {
        val background = SoundtrackQueue(Random(31))
        repeat(songs.size) { background.heard(checkNotNull(background.next(songs))) }
        assertTrue(background.next(songs) in songs)
        assertEquals(local, background.next(songs + local))
        background.heard(local)
        assertTrue(background.next(songs + local) in songs)
    }

    @Test fun everySubsongAndFileParticipatesExactlyOncePerCycle() {
        val extra = a.first().copy(file = "another.sdat")
        val tracks = songs + extra + local + local.copy(title = "Duplicate")
        val keys = tracks.mapTo(mutableSetOf()) { it.key }
        assertEquals(8, keys.size)
        repeat(100) { seed ->
            val queue = controller(seed)
            queue.update(tracks, emptySet(), emptySet())
            queue.select(Mode.All, null)
            var previous: BedTrack? = null
            repeat(10) {
                val preview = queue.state().upcoming
                assertEquals(keys, preview.map { it.key }.toSet())
                assertEquals(keys.size, preview.size)
                assertNotEquals(previous, preview.first())
                for (track in preview) assertEquals(track, queue.playNext())
                previous = preview.last()
            }
        }
    }

    @Test fun anyPairCanOpenIncludingTwoSongsFromTheSameGame() {
        val pairs = mutableSetOf<Pair<String, String>>()
        repeat(512) { seed ->
            val queue = controller(seed)
            queue.update(songs, emptySet(), emptySet())
            queue.select(Mode.All, null)
            pairs += queue.playNext().title to queue.playNext().title
        }
        assertEquals(30, pairs.size)
    }

    @Test fun interruptedDrawsResumeIndependentlyAndFavoritesNeverStop() {
        val queue = controller()
        queue.add(local)
        queue.select(Mode.All, a[1])
        val preview = queue.state().upcoming
        assertFalse(a[1] in preview)
        val stale = checkNotNull(queue.next())
        queue.select(Mode.Favorites, local)
        assertFalse(queue.heard(stale))
        var previous: BedTrack? = null
        repeat(12) {
            val order = queue.state().upcoming
            assertEquals(songs.take(4).toSet(), order.toSet())
            assertNotEquals(previous, order.first())
            for (track in order) {
                val prepared = checkNotNull(queue.next())
                queue.select(Mode.Manual, null)
                assertFalse(queue.heard(prepared))
                queue.select(Mode.Favorites, null)
                assertEquals(track, queue.playNext())
            }
            previous = order.last()
        }
        queue.select(Mode.Personal, null)
        repeat(4) { assertEquals(local, queue.playNext()) }
        queue.select(Mode.All, null)
        assertEquals(preview, queue.state().upcoming)
        queue.select(Mode.Manual, null)
        assertEquals(local, queue.playNext())
    }

    @Test fun editsInvalidateOnlyAffectedReservationsAndKeepDuplicateIdentity() {
        val queue = controller()
        assertTrue(queue.play(a, 0))
        assertEquals(a[0], queue.playNext())
        val abandoned = checkNotNull(queue.next())
        queue.add(a[2])
        assertFalse(queue.heard(abandoned))
        val first = checkNotNull(queue.next())
        queue.add(a[2])
        queue.add(b[1])
        val ids = queue.state().manual.map { it.id }
        assertEquals(3, ids.toSet().size)
        assertEquals(listOf(a[2], a[2], b[1], a[1]), queue.state().upcoming)
        assertTrue(first === queue.next())
        queue.move(ids[1], -1)
        assertFalse(queue.heard(first))
        val second = checkNotNull(queue.next())
        assertEquals(ids[1], second.entryId)
        queue.cancel(second)
        val retry = checkNotNull(queue.next())
        queue.cancel(second)
        assertFalse(queue.heard(second))
        assertTrue(queue.heard(retry))
        assertTrue(queue.take(ids[2]))
        assertEquals(b[1], queue.playNext())
        assertEquals(ids.take(1), queue.state().manual.map { it.id })
        queue.remove(ids[0])
        assertEquals(listOf(a[1]), queue.state().upcoming)
        queue.add(a[0])
        val cleared = checkNotNull(queue.next())
        queue.clear()
        assertFalse(queue.heard(cleared))
        assertEquals(a[1], queue.playNext())
    }

    @Test fun addingLeavesShuffleAndRestoresTheAlbumTail() {
        val queue = controller()
        queue.play(a, 0)
        val current = queue.playNext()
        queue.add(b[0])
        queue.select(Mode.All, current)
        assertTrue(queue.jump(a[1]))
        assertEquals(a[1], queue.playNext())
        assertFalse(a[1] in queue.state().upcoming)
        val stale = checkNotNull(queue.next())
        queue.add(b[2], a[1])
        assertFalse(queue.heard(stale))
        assertEquals(Mode.Manual, queue.state().mode)
        assertEquals(listOf(b[0], b[2], a[2]), queue.state().upcoming)
        assertTrue(queue.jump(a[2]))
        assertEquals(a[2], queue.playNext())
        assertEquals(b[0], queue.playNext())
    }

    @Test fun previousIsCommittedOnlyWhenPlaybackStarts() {
        val queue = controller()
        queue.select(Mode.All, null)
        val first = queue.playNext()
        val second = queue.playNext()
        val third = queue.playNext()
        assertTrue(queue.previous(third))
        val abandoned = checkNotNull(queue.next())
        queue.cancel(abandoned)
        assertTrue(queue.previous(third))
        assertFalse(queue.heard(abandoned))
        assertEquals(second, queue.playNext())
        assertTrue(queue.previous(second))
        assertEquals(first, queue.playNext())
    }

    @Test fun removalsCannotPlayStalePreloadsOrLoseUnrelatedManualTracks() {
        val queue = controller()
        queue.add(a[0])
        queue.add(b[1])
        queue.add(a[0])
        val removed = checkNotNull(queue.next())
        queue.update(songs - a[0], favorites, emptySet())
        assertFalse(queue.heard(removed))
        assertEquals(listOf(b[1]), queue.state().upcoming)
        queue.select(Mode.Favorites, null)
        val unfavorited = checkNotNull(queue.next())
        queue.update(songs, emptySet(), emptySet())
        assertFalse(queue.heard(unfavorited))
        assertNull(queue.next())
        queue.select(Mode.Manual, null)
        assertEquals(b[1], queue.playNext())
        queue.update(emptyList(), emptySet(), emptySet())
        assertNull(queue.next())
        assertFalse(queue.add(a[0]))
    }

    @Test fun changingShelvesDoesNotChangeThePlayingSelection() {
        val queue = controller()
        assertTrue(queue.playFavorite(a[1].key))
        assertEquals(a[1], queue.playNext())
        val pending = checkNotNull(queue.next())
        repeat(5) {
            queue.update(songs + local, favorites, setOf(local.key))
            assertTrue(queue.valid(pending))
            assertTrue(queue.orderedFavorites)
            assertEquals(listOf(a[2], b[0]), queue.state().upcoming)
        }
        assertEquals(a[2], queue.playNext())
        assertTrue(queue.play(listOf(local), 0))
        assertEquals(local, queue.playNext())
        queue.update(songs + local, emptySet(), setOf(local.key))
        assertEquals(local, queue.playNext())
    }

    @Test fun emptyOrderedOrShuffledSelectionsNeverFallBackToAmbient() {
        for (group in listOf(Mode.Favorites, Mode.Personal, Mode.All, Mode.Manual)) {
            val queue = controller()
            assertTrue(queue.ambient)
            if (group == Mode.Manual) queue.playFavorite(a[0].key) else queue.select(group)
            queue.playNext()
            val old = checkNotNull(queue.next())
            queue.update(if (group == Mode.All) emptyList() else b, emptySet(), emptySet())
            assertFalse(queue.heard(old))
            assertNull(queue.next())
            assertFalse(queue.ambient)
            assertTrue(queue.state().upcoming.isEmpty())
        }
        val single = controller()
        single.add(local)
        single.playNext()
        assertNull(single.next())
        assertFalse(single.ambient)
    }

    @Test fun togglingDoesNotRestartAPlayingTrackOrSkipTheFirstManualAddition() {
        val queue = controller()
        queue.play(a, 0)
        val current = queue.playNext()
        queue.add(b[2], current)
        val manual = checkNotNull(queue.next())
        assertFalse(queue.toggleShuffle(Mode.All, current))
        assertFalse(queue.heard(manual))
        assertFalse(current in queue.state().upcoming)
        val shuffled = checkNotNull(queue.next())
        assertFalse(queue.toggleShuffle(Mode.All, current))
        assertFalse(queue.heard(shuffled))
        assertEquals(b[2], queue.playNext())
        assertEquals(a[1], queue.playNext())
        assertTrue(queue.toggleShuffle(Mode.Personal, a[1]))
        assertEquals(local, queue.playNext())
        assertFalse(queue.toggleShuffle(Mode.Personal, local))
        assertEquals(a[2], queue.playNext())
    }

    @Test fun refreshingMetadataKeepsThePreviewAndInvalidatesTheOldDecoder() {
        val queue = controller()
        queue.select(Mode.All)
        val first = queue.playNext()
        val preview = queue.state().upcoming
        val old = checkNotNull(queue.next())
        val updated = old.track.copy(title = "Updated", gain = 0.75f)
        queue.update((songs + local).map { if (it.key == updated.key) updated else it }, favorites, setOf(local.key))
        assertFalse(queue.heard(old))
        assertEquals(preview.map { it.key }, queue.state().upcoming.map { it.key })
        assertEquals(updated, queue.playNext())
        assertFalse(queue.state().upcoming.any { it.key == first.key || it.key == updated.key })
    }

    @Test fun reorderingTheCatalogKeepsTheShuffleAndItsPreload() {
        val queue = controller()
        queue.select(Mode.All)
        queue.playNext()
        val preview = queue.state().upcoming
        val pending = checkNotNull(queue.next())
        queue.update((songs + local).reversed(), favorites, setOf(local.key))
        assertTrue(queue.valid(pending))
        assertEquals(preview, queue.state().upcoming)
        for (track in preview) assertEquals(track, queue.playNext())
    }

    @Test fun indexingNewTracksKeepsAnExplicitSelectionButDroppingItCancelsPlayback() {
        val queue = controller()
        queue.select(Mode.Favorites)
        assertTrue(queue.jump(a[1]))
        val pending = checkNotNull(queue.next())
        queue.update(songs + local, favorites + b[1].key, setOf(local.key))
        assertTrue(queue.valid(pending))
        queue.update(songs + local, favorites - a[1].key, setOf(local.key))
        assertFalse(queue.heard(pending))
    }

    @Test fun previewingTheNextCycleDoesNotConsumeItAcrossModes() {
        val queue = controller()
        queue.select(Mode.Favorites)
        repeat(favorites.size) { queue.playNext() }
        val preview = queue.state().upcoming
        val pending = checkNotNull(queue.next())
        queue.add(local)
        assertFalse(queue.heard(pending))
        assertEquals(local, queue.playNext())
        queue.select(Mode.Favorites, local)
        assertEquals(preview, queue.state().upcoming)
        assertEquals(preview.first(), queue.playNext())
        assertEquals(preview.drop(1), queue.state().upcoming)
    }
}
