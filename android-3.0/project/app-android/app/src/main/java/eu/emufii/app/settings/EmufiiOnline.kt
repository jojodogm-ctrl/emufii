package eu.emufii.app.settings

import android.content.Context
import eu.emufii.app.notify.AppForeground
import eu.emufii.app.notify.FriendWatchJob
import eu.emufii.app.profile.DeviceSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The master switch; off until the player has chosen, so a fresh install sends nothing before the mode page. */
object EmufiiOnline {
    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    /** From Application.onCreate, ahead of anything that may reach the coordinator. */
    fun init(context: Context) {
        _enabled.value = SettingsStore.get(context).onlineChoice == true
        if (_enabled.value) DeviceSession.install(context.applicationContext)
        else FriendWatchJob.cancel(context)
    }

    fun chosen(context: Context): Boolean = SettingsStore.get(context).onlineChoice != null

    /** Turning on goes through the online pages first when the player never went through them. */
    fun needsOnlinePages(context: Context): Boolean =
        !SettingsStore.get(context).onboardingOnlineDone ||
            eu.emufii.app.profile.DiscordAccount.get(context).choice.value == null

    enum class Busy { SESSION, WFC }

    /** Turning off under a live tunnel would strand the other players; the tunnel goes first. */
    fun busy(): Busy? = when {
        eu.emufii.app.wg.EmufiiWgManager.state.value.let { it !is eu.emufii.app.wg.WgState.Idle && it !is eu.emufii.app.wg.WgState.Error } -> Busy.SESSION
        eu.emufii.app.wfc.WfcManager.state.value.let { it is eu.emufii.app.wfc.WfcState.Active || it is eu.emufii.app.wfc.WfcState.Unreachable } -> Busy.WFC
        else -> null
    }

    fun set(context: Context, on: Boolean) {
        val app = context.applicationContext
        val settings = SettingsStore.get(app)
        settings.storeOnline(on)
        if (_enabled.value == on) return
        _enabled.value = on
        if (on) {
            DeviceSession.install(app)
            if (AppForeground.visible.value) DeviceSession.activate()
            FriendWatchJob.sync(app, settings.notifyFriends.value)
        } else {
            DeviceSession.stop(app)
            FriendWatchJob.cancel(app)
        }
    }
}
