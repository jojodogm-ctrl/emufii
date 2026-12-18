package eu.emufii.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Rect
import eu.emufii.app.library.RomsRepository
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.profile.FriendStore
import eu.emufii.app.profile.Profile
import eu.emufii.app.social.FriendsHub

/** What the friends popup needs from the app, wherever it opens. */
class FriendsData(
    val hub: FriendsHub,
    val profile: Profile,
    val friendStore: FriendStore,
    val client: CoordinatorClient,
    val romsRepo: RomsRepository,
)

val LocalFriendsData = staticCompositionLocalOf<FriendsData?> { null }

/** The friends popup's one switch: the rail, a friend alert, a notification all open it. */
object FriendsPopup {
    var open by mutableStateOf(false)
        private set

    /** The rail's Friends tab in root pixels: the popup grows out of it and folds back into it. */
    var anchor: Rect? = null

    fun show() {
        if (eu.emufii.app.settings.EmufiiOnline.enabled.value) open = true
    }

    fun close() {
        open = false
    }
}
