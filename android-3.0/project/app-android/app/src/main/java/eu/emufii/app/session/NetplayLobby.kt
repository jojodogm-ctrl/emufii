package eu.emufii.app.session

import eu.emufii.app.library.Backend
import eu.emufii.app.network.RoomRef
import kotlinx.coroutines.channels.Channel

internal fun usesClassicNetplay(backend: Backend?, room: RoomRef?, roomBackend: String?): Boolean =
    room == null && roomBackend == null && (backend == Backend.AZAHAR || backend == Backend.DOLPHIN)

internal val Session.classicNetplay: Boolean
    get() = usesTunnel && usesClassicNetplay(backend, room, roomBackend)

internal data class LobbyStatus(val ready: Boolean, val launched: Boolean)

internal class LobbyHandoff(private val azahar: Boolean) {
    private var returned = false
    private var manual = false
    var retryManually = false
        private set

    fun open(assisted: Boolean) {
        manual = !assisted
        returned = false
    }

    fun returned(): Boolean {
        returned = true
        return manual
    }

    fun failed(requiresRetry: Boolean = false): Boolean {
        // Azahar can send the player back automatically even when the join failed.
        if (azahar || requiresRetry) {
            manual = false
            retryManually = true
        } else manual = true
        return returned && manual
    }

    fun reset() {
        manual = false
        returned = false
        retryManually = false
    }
}

internal class LobbyPublisher {
    private val pending = Channel<Unit>(Channel.CONFLATED)
    private var current = LobbyStatus(ready = false, launched = false)

    fun update(ready: Boolean, launched: Boolean) {
        val next = LobbyStatus(ready, ready && launched)
        if (next != current) {
            current = next
            pending.trySend(Unit)
        }
    }

    fun observe(ready: Boolean, launched: Boolean?) {
        if (ready != current.ready || launched != current.launched) pending.trySend(Unit)
    }

    suspend fun publish(active: () -> Boolean, send: suspend (LobbyStatus) -> Unit) {
        for (signal in pending) {
            if (active()) send(current)
        }
    }
}
