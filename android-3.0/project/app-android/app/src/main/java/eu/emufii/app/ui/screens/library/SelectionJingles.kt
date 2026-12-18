package eu.emufii.app.ui.screens.library

import eu.emufii.app.artwork.GameJingles.Tracks
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** One settled visit to a game. The selection owns both the capture and the player. */
internal suspend fun playSelectionJingles(
    cachedTracks: Flow<Tracks?>,
    prepareNative: suspend () -> Unit,
    play: suspend (Tracks) -> Unit,
) = coroutineScope {
    val cached = cachedTracks.first()
    if (cached?.native == null) {
        if (cached?.community == null) {
            prepareNative()
        } else {
            val capture = launch { prepareNative() }
            withTimeoutOrNull(COMMUNITY_WAIT_MS) { capture.join() }
        }
    }

    cachedTracks.distinctUntilChanged { previous, current ->
        // Publishing the native after community playback starts takes effect on the next visit.
        previous == current || (previous?.community != null && previous.native == null &&
            current?.native != null && current.community == previous.community)
    }.collectLatest { tracks -> tracks?.let { play(it) } }
}

private const val COMMUNITY_WAIT_MS = 500L
