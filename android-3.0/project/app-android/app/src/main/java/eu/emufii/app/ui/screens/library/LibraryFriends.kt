package eu.emufii.app.ui.screens.library

import androidx.compose.runtime.Immutable
import eu.emufii.app.library.Rom
import eu.emufii.app.library.compatKeys
import java.io.File

/** One friend as the library sees them: who they are, and which game they last played or play now. */
@Immutable
data class LibraryFriend(
    val code: String,
    val name: String,
    val avatar: File? = null,
    val lastTitleId: String? = null,
    val playingTitleId: String? = null,
)

internal data class FriendsOnGame(
    val friends: List<LibraryFriend>,
    val playingNow: List<LibraryFriend>,
)

/** A friend announces `compatKeys(...).first()` as last game and the session id while playing: both are matched by key. */
internal fun Rom.isSameGame(titleId: String?): Boolean {
    if (titleId.isNullOrBlank()) return false
    val id = titleId.trim().uppercase()
    val mine = compatKeys()
    if (sessionId?.uppercase() == id || productCode?.uppercase() == id || id in mine) return true
    val theirs = eu.emufii.app.library.compatKeys(console, id, id)
    return mine.any { it in theirs }
}

internal fun friendsOn(rom: Rom, friends: List<LibraryFriend>): FriendsOnGame {
    val playing = friends.filter { rom.isSameGame(it.playingTitleId) }
    val played = friends.filter { it in playing || rom.isSameGame(it.lastTitleId) }
    return FriendsOnGame(played, playing)
}
