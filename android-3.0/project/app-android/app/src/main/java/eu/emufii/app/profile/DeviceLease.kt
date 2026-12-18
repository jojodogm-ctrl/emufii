package eu.emufii.app.profile

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class DeviceLease(val active: Boolean, val deviceName: String? = null, val deviceId: String? = null,
                       val legacy: Boolean = false, val reachable: Boolean = true, val ownDiscordId: String? = null,
                       val networkUnavailable: Boolean = false) {
    /** The coordinator answered and no device holds the account. */
    val unheld: Boolean get() = !active && reachable && !legacy && deviceName == null

    fun discordAccountAllowed(signedIn: Boolean): String? = ownDiscordId
        ?.takeIf { active && signedIn && it.matches(Regex("[1-9][0-9]*")) && it.toLongOrNull()?.let { id -> id > 0 } == true }
}

fun interface DeviceLeaseBackend {
    suspend fun request(activate: Boolean): Result<DeviceLease>
}

class DeviceLeaseController(private val isConnectionFailure: (Throwable) -> Boolean = { false },
                            private val backend: DeviceLeaseBackend) {
    private val mutex = Mutex()
    private val mutable = MutableStateFlow(DeviceLease(active = false))
    private var generation = 0
    val state = mutable.asStateFlow()

    suspend fun activate() = update(activate = true)
    /** In front, an account no device holds is taken back: a restarted coordinator has forgotten every lease. */
    suspend fun heartbeat(foreground: Boolean = false) {
        update(activate = false)
        if (foreground && mutable.value.unheld) update(activate = true)
    }

    fun invalidate() {
        generation++
        mutable.value = DeviceLease(active = false)
    }

    private suspend fun update(activate: Boolean) = mutex.withLock {
        val expected = generation
        val result = backend.request(activate).getOrElse {
            mutable.value.copy(active = false, reachable = false, networkUnavailable = isConnectionFailure(it))
        }
        if (generation == expected) mutable.value = result
    }
}
