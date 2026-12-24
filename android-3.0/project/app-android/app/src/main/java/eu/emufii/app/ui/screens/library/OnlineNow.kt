package eu.emufii.app.ui.screens.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import eu.emufii.app.library.JoinCopy
import eu.emufii.app.library.Rom
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.network.OpenSession
import eu.emufii.app.settings.EmufiiOnline
import eu.emufii.app.ui.screens.hostOf
import eu.emufii.app.ui.sky.OpenSessions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The player's game the most people are in a room for right now, and how many they are. */
internal data class OnlineNow(val rom: Rom, val players: Int)

/** Everyone in [rooms] counted by the game [gameOf] finds for each, and the busiest one: the first listed between equals. */
internal fun <T : Any> busiest(rooms: List<OpenSession>, gameOf: (OpenSession) -> T?): Pair<T, Int>? {
    val players = LinkedHashMap<T, Int>()
    for (room in rooms) {
        if (room.players < 1) continue
        val game = gameOf(room) ?: continue
        players[game] = players.getOrDefault(game, 0) + room.players
    }
    return players.maxByOrNull { it.value }?.toPair()
}

/** Asked again while the page is [live] on screen, never behind a game. */
@Composable
internal fun rememberOnlineNow(live: Boolean, games: List<Rom>): OnlineNow? {
    val online by EmufiiOnline.enabled.collectAsStateWithLifecycle()
    val rooms by OpenSessions.rooms.collectAsStateWithLifecycle()
    val client = remember { CoordinatorClient() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(live, online, lifecycle) {
        if (live && online) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                OpenSessions.refreshIfStale(client)
                delay(OpenSessions.STALE_MS)
            }
        }
    }
    val now by produceState<OnlineNow?>(null, online, rooms, games) {
        val open = rooms.orEmpty()
        value = if (!online || open.isEmpty()) null else withContext(Dispatchers.Default) {
            val dumps = games.flatMap { it.dumps }
            busiest(open) { room -> JoinCopy.known(dumps, null, hostOf(room, null)).rom?.let { games.pinned(it.preferenceKey) } }
                ?.let { (rom, players) -> OnlineNow(rom, players) }
        }
    }
    return now
}
