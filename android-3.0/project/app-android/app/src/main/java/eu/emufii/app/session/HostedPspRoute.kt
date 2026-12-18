package eu.emufii.app.session

import eu.emufii.app.library.Console
import eu.emufii.app.network.CoordinatorError
import eu.emufii.app.network.RemoteSession
import eu.emufii.app.network.RoomRef
import eu.emufii.app.wg.WgConfig
import eu.emufii.app.wg.WgState
import eu.emufii.app.wg.WgTunnelInfo

internal enum class HostedPspStatus { Ready, WaitingForHost, RelayUnavailable, Rejoin, PresenceUnavailable, Closed }

class HostedPspRoute private constructor(
    private val code: String,
    val room: RoomRef,
    private val titleId: String?,
    private val title: String?,
    private val region: String,
    private val subnet: String,
    private val block: String?,
    private val address: String,
) {
    internal fun status(snapshot: RemoteSession, tunnel: WgState, present: Boolean): HostedPspStatus = when {
        snapshot.code != code || !snapshot.hostedAemu || snapshot.console != Console.PSP ||
            !titleId.equals(snapshot.romTitleId, ignoreCase = true) ||
            (titleId == null && title != snapshot.romTitle) || snapshot.region != region ||
            snapshot.subnet != subnet || snapshot.block != block ||
            snapshot.room?.let { it != room } == true -> HostedPspStatus.Rejoin
        tunnel !is WgState.Online -> HostedPspStatus.RelayUnavailable
        tunnel.code != code || tunnel.ip != address -> HostedPspStatus.Rejoin
        !snapshot.readyToJoin -> HostedPspStatus.RelayUnavailable
        !present -> HostedPspStatus.PresenceUnavailable
        snapshot.hostLaunched != true -> HostedPspStatus.WaitingForHost
        else -> HostedPspStatus.Ready
    }

    internal fun status(snapshot: Result<RemoteSession>, tunnel: WgState, handle: String?): HostedPspStatus =
        snapshot.fold(
            onSuccess = { room -> status(room, tunnel, handle != null && room.members.any { it.id == handle }) },
            onFailure = { if (it is CoordinatorError.NotFound) HostedPspStatus.Closed else HostedPspStatus.RelayUnavailable },
        )

    internal suspend fun preflight(
        heartbeat: suspend () -> String?,
        readRoom: suspend () -> Result<RemoteSession>,
        tunnel: () -> WgState,
    ): HostedPspStatus {
        val handle = heartbeat()
        val snapshot = readRoom()
        return status(snapshot, tunnel(), handle)
    }

    internal companion object {
        fun bind(snapshot: RemoteSession, claim: WgTunnelInfo): HostedPspRoute? {
            val room = snapshot.room ?: return null
            val region = snapshot.region?.takeIf(String::isNotBlank) ?: return null
            if (!snapshot.hostedAemu || snapshot.console != Console.PSP || !snapshot.readyToJoin ||
                claim.subnet.isBlank() || snapshot.subnet != claim.subnet || snapshot.block != claim.block ||
                region != claim.relayRegion || claim.address.isBlank() ||
                room != RoomRef(WgConfig.RELAY_ADDRESS, 27312, password = null, backend = "aemu")) return null
            return HostedPspRoute(
                snapshot.code, room, snapshot.romTitleId, snapshot.romTitle, region, claim.subnet, claim.block, claim.address,
            )
        }
    }
}
