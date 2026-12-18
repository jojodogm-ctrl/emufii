package eu.emufii.app.session

import android.net.ConnectivityManager
import android.net.InetAddresses
import android.net.Network
import android.net.NetworkCapabilities
import eu.emufii.app.wg.EmufiiWgManager
import eu.emufii.app.wg.WgState
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetSocketAddress

internal data class RoomTunnel(
    val online: WgState.Online,
    val vpn: Network,
    val link: PairLink,
    val host: Inet4Address,
)

@Suppress("DEPRECATION")
internal fun Session.activeRoomTunnel(manager: ConnectivityManager): RoomTunnel? {
    val online = EmufiiWgManager.state.value as? WgState.Online ?: return null
    if (!classicNetplay || online.code != code || !online.ip.startsWith("10.67.") ||
        !EmufiiWgManager.active(tunnelAttempt)) return null
    if (!InetAddresses.isNumericAddress(hostIp)) return null
    val host = InetAddresses.parseNumericAddress(hostIp) as? Inet4Address ?: return null
    val (vpn, routes) = manager.allNetworks.mapNotNull { network ->
        val caps = manager.getNetworkCapabilities(network) ?: return@mapNotNull null
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@mapNotNull null
        val props = manager.getLinkProperties(network) ?: return@mapNotNull null
        if (props.linkAddresses.none { it.address.hostAddress == online.ip }) return@mapNotNull null
        network to props
    }.singleOrNull() ?: return null
    val own = routes.linkAddresses.first { it.address.hostAddress == online.ip }.address as? Inet4Address ?: return null
    val prefix = routes.routes.map { it.destination }
        .filter { it.prefixLength in 24..28 && it.contains(own) }.maxOfOrNull { it.prefixLength } ?: return null
    val link = PairLink(own, prefix)
    if (role == Session.Role.HOST && host != own) return null
    if (role == Session.Role.GUEST && !link.accepts(host)) return null
    return RoomTunnel(online, vpn, link, host)
}

internal suspend fun RoomTunnel.measure(
    session: Session,
    guests: Int,
    update: (RoomTiming?) -> Unit,
) {
    val port = if (session.port == "26618") 26619 else 26618
    val address = InetSocketAddress(host, port)
    val room = listOf(session.code, session.console?.wireName, session.port).joinToString("/")
    val pulse = RoomPulse(room, link, address)
    val scope = currentCoroutineContext()
    DatagramSocket(null).use { socket ->
        vpn.bindSocket(socket)
        socket.bind(InetSocketAddress(link.address, if (host == link.address) port else 0))
        pulse.measure(socket, guests, { scope.isActive && EmufiiWgManager.state.value === online }, update)
    }
}
