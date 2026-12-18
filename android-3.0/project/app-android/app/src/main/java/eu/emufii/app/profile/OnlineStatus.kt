package eu.emufii.app.profile

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What friends are shown, sent as `status` on every `POST /me`; [wire] is the coordinator's word. */
enum class OnlineStatus(val wire: String) {
    ONLINE("online"),
    AWAY("away"),
    /** Friends get exactly what an offline player gives them; sessions and parties joined still list the player. */
    INVISIBLE("invisible");

    companion object {
        fun fromWire(value: String?): OnlineStatus = entries.firstOrNull { it.wire == value } ?: ONLINE
    }
}

/** One per process: ProfileStore is built afresh by several screens, and the rail, the card and the heartbeat must agree. */
object StatusChoice {
    @Volatile
    private var state: MutableStateFlow<OnlineStatus>? = null

    fun status(context: Context): StateFlow<OnlineStatus> = flow(context).asStateFlow()

    fun set(context: Context, status: OnlineStatus) {
        prefs(context).edit { putString(KEY, status.wire) }
        flow(context).value = status
    }

    private fun flow(context: Context): MutableStateFlow<OnlineStatus> =
        state ?: synchronized(this) {
            state ?: MutableStateFlow(OnlineStatus.fromWire(prefs(context).getString(KEY, null))).also { state = it }
        }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("emufii_profile", Context.MODE_PRIVATE)

    private const val KEY = "status"
}
