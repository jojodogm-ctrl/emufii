package eu.emufii.app.session

import eu.emufii.app.network.CoordinatorError
import eu.emufii.app.network.CreatedSession
import eu.emufii.app.network.RoomRef

internal val Throwable?.isAzaharRelayUnavailable: Boolean
    get() = this is CoordinatorError.Http && status == 503 && detail == "azahar_room_unavailable"

internal val Throwable?.isRoomCodeCollision: Boolean
    get() = this is CoordinatorError.Http && status == 409 && detail == "code in use"

internal fun CreatedSession.azaharEndpoint(expectedCode: String): RoomRef? = room?.takeIf {
    code == expectedCode && token.isNotBlank() && roomBackend == "azahar" &&
        it.isAzaharEndpoint(code)
}

internal fun RoomRef.isAzaharEndpoint(code: String): Boolean =
    backend == null && port in 1..65535 && password == code && validAzaharHost(host)

private const val AZAHAR_REPORT_LOSS_MS = 10_000L

internal enum class ManualAzaharSetup { Join, Rejoin }

internal fun manualAzaharSetupAfterLaunch(manual: Boolean, rejoining: Boolean, launched: Boolean): ManualAzaharSetup? = when {
    !manual || !launched -> null
    rejoining -> ManualAzaharSetup.Rejoin
    else -> ManualAzaharSetup.Join
}

internal class AzaharRelayEndpoint(initial: RoomRef) {
    private var lastEndpoint = initial
    private var missingSince: Long? = null
    var confirmed: RoomRef? = initial
        private set

    fun observe(endpoint: RoomRef?, now: Long): Boolean {
        val previouslyMissing = missingSince
        confirmed = endpoint
        if (endpoint == null) {
            if (previouslyMissing == null) missingSince = now
            return false
        }
        missingSince = null
        val changed = endpoint != lastEndpoint ||
            (previouslyMissing != null && now - previouslyMissing >= AZAHAR_REPORT_LOSS_MS)
        lastEndpoint = endpoint
        return changed
    }
}

private val hostLabel = Regex("[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?")

private fun validAzaharHost(host: String): Boolean {
    if (host.length !in 1..253) return false
    val labels = host.split('.')
    if (host.all { it in '0'..'9' || it == '.' }) {
        return labels.size == 4 && labels.all {
            it.length in 1..3 && (it.length == 1 || it.first() != '0') && (it.toIntOrNull() ?: -1) in 0..255
        }
    }
    return labels.all(hostLabel::matches)
}
