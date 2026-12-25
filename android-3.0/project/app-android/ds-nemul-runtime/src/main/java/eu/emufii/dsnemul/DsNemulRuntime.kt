package eu.emufii.dsnemul

import android.content.Context
import android.content.Intent
import eu.emufii.video.EXTRA_VIDEO_GAME
import eu.emufii.video.VideoSettings
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.security.MessageDigest

/** Embedded SILVER entry point. Admission and ROM ownership stay with Emufii. */
object DsNemulRuntime {
    enum class LaunchPhase { Starting, Syncing, Reconnecting }

    data class LaunchState(val dual: Boolean = false, val phase: LaunchPhase = LaunchPhase.Starting, val visible: Boolean = true) {
        internal fun afterPoll(status: NemulRpc.Status, mapped: Boolean, hasFrame: Boolean): LaunchState {
            if (!visible) return this
            if (status.state == 1 && status.frames > 0 && hasFrame) return copy(visible = false)
            return copy(phase = when {
                status.state == 4 -> LaunchPhase.Reconnecting
                status.state == 0 && mapped -> LaunchPhase.Syncing
                else -> LaunchPhase.Starting
            })
        }
    }

    var launchView: ((Context, StateFlow<LaunchState>, Boolean, () -> Unit) -> View)? = null

    enum class Microphone { Off, Active, Denied, Unavailable }

    data class PlayerState(
        val muted: Boolean = false,
        val microphone: Microphone = Microphone.Off,
        val notice: String? = null,
        val menuOpen: Boolean = false,
    )

    class PlayerControls(
        val surface: View,
        val launch: StateFlow<LaunchState>,
        val state: StateFlow<PlayerState>,
        val button: (Int, Boolean) -> Unit,
        val stylus: (Int, Int, Boolean) -> Unit,
        val menu: (Boolean) -> Unit,
        val toggleSound: () -> Unit,
        val toggleMicrophone: () -> Unit,
        val leave: () -> Unit,
        val video: VideoSettings = VideoSettings(),
    )

    var singleScreenView: ((ComponentActivity, PlayerControls) -> View)? = null

    enum class LaunchResult { Started, AlreadyRunning, InvalidRequest, UnsupportedDevice, Failed }
    private val running = MutableStateFlow(false)
    val activeStateFlow: StateFlow<Boolean> = running.asStateFlow()
    val active: StateFlow<Boolean> = activeStateFlow
    // ARM64 runs the pinned engine. x86_64 only in TEST builds carrying the x86_64 engine (emufii.nemulX86_64Dir).
    val supported: Boolean get() = Build.VERSION.SDK_INT >= 33 && ("arm64-v8a" in Build.SUPPORTED_ABIS ||
        BuildConfig.X86_64_TEST_ENGINE && Build.SUPPORTED_ABIS.firstOrNull() == "x86_64")
    private val pending = mutableMapOf<String, NemulRoundRequest>()
    private val consumedAdmissions = mutableSetOf<String>()
    private var lease: String? = null
    private var closer: (() -> Unit)? = null
    private var closeRequested = false
    internal const val EXTRA_HANDLE = "eu.emufii.dsnemul.handle"

    internal const val EXTRA_TOUCH_DISPLAY = "eu.emufii.dsnemul.touchDisplay"

    @Synchronized fun open(context: Context, request: NemulRoundRequest, options: Bundle? = null,
                           touchDisplay: Int? = null, videoGame: String? = null): LaunchResult {
        if (!request.valid()) return LaunchResult.InvalidRequest
        if (!supported) return LaunchResult.UnsupportedDevice
        if (running.value) return LaunchResult.AlreadyRunning
        val admission = MessageDigest.getInstance("SHA-256")
            .digest(request.sessionId + request.nativeSeat.toByte())
            .joinToString("") { "%02x".format(it) }
        if (admission in consumedAdmissions) return LaunchResult.InvalidRequest
        if (!request.consume()) return LaunchResult.InvalidRequest
        consumedAdmissions += admission
        val handle = UUID.randomUUID().toString()
        pending[handle] = request
        lease = handle
        closer = null
        closeRequested = false
        running.value = true
        return try {
            context.startActivity(Intent(context, NemulGameActivity::class.java).apply {
                putExtra(EXTRA_HANDLE, handle) // No capability or relay address in the Intent.
                putExtra(EXTRA_VIDEO_GAME, videoGame)
                touchDisplay?.let { putExtra(EXTRA_TOUCH_DISPLAY, it) }
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }, options)
            LaunchResult.Started
        } catch (_: Exception) {
            pending.remove(handle)?.destroySecrets()
            lease = null
            running.value = false
            LaunchResult.Failed
        }
    }

    @Synchronized internal fun claim(handle: String): NemulRoundRequest? = pending.remove(handle)

    /** The session owner may close a pending or running launch. The Activity
     * retires the service; active stays true until its Binder has really died. */
    @Synchronized fun requestClose(): Boolean {
        if (!running.value) return false
        closeRequested = true
        closer?.invoke()
        return true
    }

    @Synchronized internal fun attachCloser(handle: String, action: () -> Unit) {
        if (lease != handle) return
        closer = action
        if (closeRequested) action()
    }

    /** Matching the launch prevents a late death callback from an old Activity
     * from clearing the next round's lease. */
    @Synchronized internal fun retired(handle: String) {
        if (lease != handle) return
        pending.remove(handle)?.destroySecrets()
        lease = null
        closer = null
        closeRequested = false
        running.value = false
    }
}
