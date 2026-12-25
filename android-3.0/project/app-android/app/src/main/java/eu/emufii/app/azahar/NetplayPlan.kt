package eu.emufii.app.azahar

import android.net.Uri
import eu.emufii.app.dolphin.DolphinAttempt
import eu.emufii.app.dolphin.DolphinTarget
import eu.emufii.app.netplay.NetplayUi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AzaharLaunch internal constructor(val uri: Uri, val displayId: Int?) {
    internal var retried = false
    internal var result: NetplayProgress? = null
}

data class NetplayPlan(
    val role: Role,
    val ip: String,
    val port: Int = NetplayUi.DEFAULT_PORT,
    val roomName: String? = null,
    val username: String? = null,
    val usernameOverDefaultOnly: Boolean = false,
    /** Eden makes this mandatory when hosting, its own dropdown; Azahar has no equivalent. */
    val preferredGame: String? = null,
    val password: String? = null,
    val targetPackage: String? = null,
    val azaharCartridge: AzaharCartridge? = null,
    val forceAzaharRejoin: Boolean = false,
    val azaharLaunch: AzaharLaunch? = null,
    // A one-time choice in a live lobby. It must not be restored from PlanStore.
    val dolphinBuffer: Int? = null,
    val dolphinTunnel: Long? = null,
    val dolphinAttempt: DolphinAttempt? = null,
) {
    enum class Role { Host, Guest }
}

internal enum class AzaharRoomAction { Refresh, Ready, Wait, Leave }

internal fun NetplayPlan.azaharRoomAction(
    shownRoomName: String?,
    lobbyOpened: Boolean,
    formSubmitted: Boolean,
): AzaharRoomAction = when {
    !formSubmitted && !lobbyOpened -> AzaharRoomAction.Refresh
    shownRoomName == null -> AzaharRoomAction.Wait
    forceAzaharRejoin && !formSubmitted -> AzaharRoomAction.Leave
    shownRoomName == roomName -> AzaharRoomAction.Ready
    formSubmitted -> AzaharRoomAction.Wait
    else -> AzaharRoomAction.Leave
}

sealed class NetplayProgress {
    data object Idle : NetplayProgress()
    data object OpeningMenu : NetplayProgress()
    data object PreparingCartridge : NetplayProgress()
    data object ChoosingMode : NetplayProgress()
    data object FillingForm : NetplayProgress()
    data object Confirming : NetplayProgress()
    data object Done : NetplayProgress()

    /** [reason] is user-facing: the fallback is always "do it by hand", so it says what to type. */
    data class Failed(val reason: String, val retryManually: Boolean = false) : NetplayProgress()
}

/** Global single slot: the accessibility service is system-instantiated, so there is no constructor to pass it. */
object NetplayAutomation {

    private var armedAtMs = 0L

    private val _plan = MutableStateFlow<NetplayPlan?>(null)
    val plan: StateFlow<NetplayPlan?> = _plan.asStateFlow()

    private val _progress = MutableStateFlow<NetplayProgress>(NetplayProgress.Idle)
    val progress: StateFlow<NetplayProgress> = _progress.asStateFlow()

    fun arm(plan: NetplayPlan, store: PlanStore? = null) {
        _plan.value = plan
        _progress.value = NetplayProgress.OpeningMenu
        armedAtMs = System.currentTimeMillis()
        if (plan.azaharLaunch == null) store?.save(plan) else store?.clear()
    }

    fun clear(store: PlanStore? = null) {
        _plan.value = null
        _progress.value = NetplayProgress.Idle
        armedAtMs = 0L
        store?.clear()
    }

    /** The system restarts the service after killing us; without this it forgets the plan. */
    fun restore(store: PlanStore) {
        if (_plan.value != null) return
        store.load()?.let {
            if (DolphinTarget.owns(it.targetPackage.orEmpty())) {
                store.clear()
                return
            }
            _plan.value = it
            _progress.value = NetplayProgress.OpeningMenu
            armedAtMs = System.currentTimeMillis()
        }
    }

    /** Armed but never heard from: usually a bound but mute service, as left by `install -r`. */
    fun neverStarted(now: Long = System.currentTimeMillis()): Boolean =
        _plan.value != null &&
            _progress.value == NetplayProgress.OpeningMenu &&
            armedAtMs > 0L &&
            now - armedAtMs > SILENCE_MS

    internal fun cartridgeSetupExpired(now: Long = System.currentTimeMillis()): Boolean =
        now < armedAtMs || now - armedAtMs > PlanCodec.CARTRIDGE_TTL_MS

    internal fun report(progress: NetplayProgress) {
        if (progress is NetplayProgress.Done || progress is NetplayProgress.Failed) {
            _plan.value?.azaharLaunch?.result = progress
            _plan.value?.dolphinAttempt?.result = progress
        }
        _progress.value = progress
        if (progress is NetplayProgress.Done || progress is NetplayProgress.Failed) {
            _plan.value = null
            armedAtMs = 0L
        }
    }

    private const val SILENCE_MS = 8_000L
}
