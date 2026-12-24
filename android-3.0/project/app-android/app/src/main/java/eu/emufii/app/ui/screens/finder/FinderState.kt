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
import eu.emufii.app.meet.MeetEvent
import eu.emufii.app.meet.gameKey
import eu.emufii.app.network.OpenSession
import eu.emufii.app.network.RemoteSession

internal sealed interface FinderTicket {
    val id: String
    val rom: Rom?
    val title: String?
    val host: String?
    val platform: String?
}

/**
 * An open room as the page shows it: the game found in the player's library, if any, and whether a friend hosts it.
 * [fit] says, for a room that runs on the host's exact file, whether [rom] is that file.
 */
internal data class FinderRoom(
    val session: OpenSession, override val rom: Rom?, val friend: Boolean, val fit: eu.emufii.app.library.CopyFit? = null,
) : FinderTicket {
    val console: Console? get() = if (session.transport in setOf("ds-hle", "ds-local")) Console.DS else session.console ?: rom?.console
    override val id get() = session.code
    override val title get() = session.romTitle
    override val host get() = session.hostName
    override val platform get() = console?.label
}

internal data class FinderEvent(val event: MeetEvent, override val rom: Rom?) : FinderTicket {
    override val id get() = event.id
    override val title get() = event.title
    override val host get() = event.host
    override val platform = Console.entries.firstOrNull { it.wireName == event.platform }?.label ?: event.platform.uppercase()
}

internal val roomOrder = compareByDescending<FinderRoom> { it.rom != null }.thenByDescending { it.friend }

internal fun scheduledTickets(events: List<MeetEvent>, library: List<Rom>): List<FinderEvent> {
    val copies = library.asSequence().flatMap { it.dumps }.associateBy {
        gameKey(it.console.wireName, it.sessionId, it.displayName)
    }
    return events.map { FinderEvent(it, copies[gameKey(it.platform, it.titleId, it.title)]) }
        .sortedWith(compareByDescending<FinderEvent> { it.rom != null }.thenBy { it.event.start })
}

private fun <T : FinderTicket> List<T>.matching(query: String): List<T> {
    val words = query.trim().lowercase().split(' ').filter { it.isNotBlank() }
    if (words.isEmpty()) return this
    return filter { ticket ->
        val code = (ticket as? FinderRoom)?.session?.code
        val hay = listOfNotNull(ticket.title, ticket.rom?.displayName, ticket.host, code, ticket.platform).joinToString(" ").lowercase()
        words.all { it in hay }
    }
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
    var all by mutableStateOf<List<FinderRoom>>(emptyList())
    var events by mutableStateOf<List<FinderEvent>>(emptyList())
    var scheduleLoading by mutableStateOf(true)
    var scheduleOffline by mutableStateOf(false)
    /** The coordinator runs Meet: the page has its second row, the planned games. */
    var meets by mutableStateOf(false)
    var planned by mutableStateOf(false)
    var query by mutableStateOf("")
    val rooms by derivedStateOf { all.matching(query) }
    val upcoming by derivedStateOf { events.matching(query) }
    val tickets by derivedStateOf { if (planned) upcoming else rooms }

    private var chosenCode by mutableStateOf<String?>(null)
    private var chosenEvent by mutableStateOf<String?>(null)
    fun index(planned: Boolean): Int {
        val id = if (planned) chosenEvent else chosenCode
        return (if (planned) upcoming else rooms).indexOfFirst { it.id == id }.coerceAtLeast(0)
    }
    val chosen by derivedStateOf { index(planned) }
    val ticket by derivedStateOf { tickets.getOrNull(chosen) }
    val room by derivedStateOf { ticket as? FinderRoom }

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
    var onPlan: () -> Unit = {}
    var onSection: (Boolean) -> Unit = {}
    var onSearch: () -> Unit = {}
    var onCodeChange: (String) -> Unit = {}

    fun showPublished(id: String) {
        query = ""
        chosenEvent = id
    }

    fun choose(index: Int) {
        val id = tickets.getOrNull(index)?.id ?: return
        if (planned) chosenEvent = id else chosenCode = id
    }

    fun present(ticket: FinderTicket) {
        when (ticket) {
            is FinderRoom -> onPresent(ticket)
            is FinderEvent -> eu.emufii.app.meet.Meet.details(ticket.id)
        }
    }
}

/** The code alphabet, in the counter's rows: three letters first, then three digits. */
internal const val CODE_LETTERS = "ABCDEFGHJKLMNPQRSTUVWXYZ"
internal const val CODE_DIGITS = "23456789"
internal const val CODE_SPLIT = 3
