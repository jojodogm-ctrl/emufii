package eu.emufii.app.ui.screens.finder

import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import eu.emufii.app.library.Console
import eu.emufii.app.library.Rom
import eu.emufii.app.network.OpenSession
import eu.emufii.app.network.RemoteSession

/**
 * An open room as the page shows it: the game found in the player's library, if any, and whether a friend hosts it.
 * [fit] says, for a room that runs on the host's exact file, whether [rom] is that file.
 */
internal data class FinderRoom(
    val session: OpenSession, val rom: Rom?, val friend: Boolean, val fit: eu.emufii.app.library.CopyFit? = null,
    val singlePak: Boolean = false,
) {
    val console: Console? get() = if (session.transport in setOf("ds-hle", "ds-local")) Console.DS else session.console ?: rom?.console
}

/** What the counter knows about the six boxes. */
internal sealed interface CodeMatch {
    data object Typing : CodeMatch
    data object Looking : CodeMatch

    /** [private]: the room is not in the public list, only its code reaches it. [detail] once the coordinator answered. */
    data class Found(val room: FinderRoom, val private: Boolean, val detail: RemoteSession?) : CodeMatch
    data object Nobody : CodeMatch
    data object Offline : CodeMatch
}

/**
 * The Sessions page, shared by the tickets on the top screen and the counter on the panel (or its plate on one
 * screen). The screen owns the loading and the lookups; the two halves only read this and call its actions.
 */
@Stable
internal class FinderState {
    /** Every open room, friends' first; [rooms] is the part the search keeps. */
    var all by mutableStateOf<List<FinderRoom>>(emptyList())
    var query by mutableStateOf("")
    val rooms: List<FinderRoom> by derivedStateOf {
        val words = query.trim().lowercase().split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) all
        else all.filter { r ->
            val hay = listOfNotNull(r.session.romTitle, r.session.hostName, r.session.code, r.console?.label).joinToString(" ").lowercase()
            words.all { it in hay }
        }
    }

    /** By code, not by index: a refresh that reorders the list keeps the same ticket chosen. */
    var chosenCode by mutableStateOf<String?>(null)
    val chosen: Int by derivedStateOf { rooms.indexOfFirst { it.session.code == chosenCode }.takeIf { it >= 0 } ?: 0 }
    val room: FinderRoom? by derivedStateOf { rooms.getOrNull(chosen) }

    /** The chosen room as the coordinator details it (region, members); null until it answers, or for another room. */
    var detail by mutableStateOf<RemoteSession?>(null)

    /** True before the first answer. */
    var loading by mutableStateOf(true)
    var refreshing by mutableStateOf(false)
    /** The coordinator stopped answering; the last list stays shown, dimmed. */
    var offline by mutableStateOf(false)
    /** `SystemClock.elapsedRealtime()` of the last list received, for "list from 40 s ago". */
    var listedAt by mutableLongStateOf(0L)

    /** Up to six characters of the code alphabet, no hyphen. */
    var code by mutableStateOf("")
    var match by mutableStateOf<CodeMatch>(CodeMatch.Typing)
    var joining by mutableStateOf(false)

    /** The ticket whose code was put on the counter with A; its stub reads "at the counter" while the code is unchanged. */
    var presented by mutableStateOf<String?>(null)
    /** Bumped each time a ticket is presented: the counter's boxes play the fall of the characters on it. */
    var presentTick by mutableIntStateOf(0)

    /** One screen: the counter's plate is up over the tickets. */
    var counterOpen by mutableStateOf(false)

    /** Round trip from this device to each relay region, by region id; null where it was not measured. */
    var rtts by mutableStateOf<Map<String, Double?>>(emptyMap())

    /** The ping a room plays at: the round trip to the relay its region runs on. */
    fun rtt(region: String?): Double? = region?.let { rtts[it] }

    /** Set by the screen. */
    var onPresent: (FinderRoom) -> Unit = {}
    var onJoin: () -> Unit = {}
    var onRefresh: () -> Unit = {}
    var onHost: () -> Unit = {}
    var onSearch: () -> Unit = {}
    var onCodeChange: (String) -> Unit = {}

    fun choose(index: Int) {
        rooms.getOrNull(index)?.let { chosenCode = it.session.code }
    }
}

/** The code alphabet, in the counter's rows: three letters first, then three digits. */
internal const val CODE_LETTERS = "ABCDEFGHJKLMNPQRSTUVWXYZ"
internal const val CODE_DIGITS = "23456789"
internal const val CODE_SPLIT = 3
