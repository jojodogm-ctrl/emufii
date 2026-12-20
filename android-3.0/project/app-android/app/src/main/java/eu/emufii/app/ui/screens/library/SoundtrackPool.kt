package eu.emufii.app.ui.screens.library

import android.content.Context
import eu.emufii.app.artwork.GameJingles
import eu.emufii.app.audio.BedTrack
import eu.emufii.app.library.GameOverrides
import eu.emufii.app.library.Rom
import eu.emufii.app.music.GameAlbums
import eu.emufii.app.music.TrackTitles
import eu.emufii.app.music.albumTrack

/**
 * A game's own pick first; then its album's looping tracks, the ones that are music rather than a fanfare; then its
 * catalog track. A game with none of these stays out of the shuffle.
 */
internal fun soundtrackTracks(context: Context, games: List<Rom>): List<BedTrack> = games.flatMap { rom ->
    GameOverrides.music(rom)?.let { return@flatMap listOf(BedTrack(rom.libraryKey, rom.console.name, it.toString())) }
    // An album listed while its keys were there stays cached once they are gone, and its tracks no longer open.
    val listed = if (GameAlbums.supports(rom)) GameAlbums.cached(context, rom).orEmpty() else emptyList()
    val album = listed.filter { it.loops && it.seconds >= SHUFFLE_MIN_SECONDS }
    if (album.isNotEmpty()) return@flatMap album.map { albumTrack(rom, it, TrackTitles.title(rom, it, context)) }
    listOfNotNull(GameJingles.local(context, rom)?.community?.let { BedTrack(rom.libraryKey, rom.console.name, it.toString()) })
}

private const val SHUFFLE_MIN_SECONDS = 45.0
