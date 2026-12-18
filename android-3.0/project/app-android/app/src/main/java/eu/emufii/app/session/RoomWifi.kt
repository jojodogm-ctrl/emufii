package eu.emufii.app.session

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import eu.emufii.app.wg.EmufiiWgManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.Inet4Address

internal val Session.supportsRoomWifi: Boolean
    get() = classicNetplay && hostIp.startsWith("10.67.")

internal sealed interface RoomWifiState {
    data object Off : RoomWifiState
    data object Checking : RoomWifiState
    data object Failed : RoomWifiState
    data class Ready(val address: String) : RoomWifiState
}

internal fun Session.withRoomWifi(state: RoomWifiState): Session =
    if (supportsRoomWifi && state is RoomWifiState.Ready) copy(hostIp = state.address) else this

internal class RoomWifi(
    private val context: Context,
    private val session: Session,
    private val scope: CoroutineScope,
    private val players: () -> Set<String>,
) {
    private val current = MutableStateFlow<RoomWifiState>(RoomWifiState.Off)
    val state = current.asStateFlow()
    private var pairing: Job? = null
    private var confirmed: Links? = null

    fun toggle() {
        if (state.value is RoomWifiState.Ready || state.value == RoomWifiState.Checking) {
            reset()
            return
        }
        if (!session.supportsRoomWifi || players().size != 2) return
        current.value = RoomWifiState.Checking
        pairing = scope.launch {
            val result = try {
                withContext(Dispatchers.IO) { pair() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
            confirmed = result?.first
            current.value = if (result != null && result.first == links()) {
                RoomWifiState.Ready(result.second.hostAddress!!)
            } else {
                RoomWifiState.Failed
            }
        }
    }

    fun refresh() {
        if (state.value is RoomWifiState.Ready && confirmed != links()) reset()
    }

    fun reset() {
        pairing?.cancel()
        pairing = null
        confirmed = null
        current.value = RoomWifiState.Off
    }

    private suspend fun CoroutineScope.pair(): Pair<Links, Inet4Address>? {
        val start = links() ?: return null
        val room = listOf(session.code, session.backend, session.port).joinToString("/")
        val exchange = WifiPair(room, start.path.link, start.wifi) { s, link ->
            (if (link == start.wifi) start.radio else start.path.vpn).bindSocket(s)
        }
        val end = System.nanoTime() + 30_000_000_000L
        fun active() = isActive && System.nanoTime() < end && players() == start.players &&
            EmufiiWgManager.state.value == start.path.online
        if (session.role == Session.Role.HOST) {
            return exchange.host(::active)?.let { start to it }
        }
        while (active()) {
            try {
                return exchange.join(start.path.host, ::active)?.let { start to it }
            } catch (_: IOException) {
                delay(700)
                if (start != links()) return null
            }
        }
        return null
    }

    private data class Links(
        val players: Set<String>,
        val path: RoomTunnel,
        val radio: Network,
        val wifi: PairLink,
    )

    private fun links(): Links? = try {
        activeLinks()
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    @Suppress("DEPRECATION")
    private fun activeLinks(): Links? {
        val peers = players()
        if (peers.size != 2) return null
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val path = session.activeRoomTunnel(manager) ?: return null
        val networks = manager.allNetworks.mapNotNull { net ->
            val caps = manager.getNetworkCapabilities(net) ?: return@mapNotNull null
            val link = manager.getLinkProperties(net) ?: return@mapNotNull null
            Triple(net, caps, link)
        }
        val (radio, _, link) = networks.singleOrNull { (_, caps) ->
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        } ?: return null
        val address = link.linkAddresses.singleOrNull { it.address is Inet4Address && it.address.isSiteLocalAddress }
            ?: return null
        val wifi = address.address as Inet4Address
        if (wifi.hostAddress!!.startsWith("10.67.") || address.prefixLength !in 8..30) return null
        val excluded = link.routes.mapNotNull { it.gateway }.toSet()
        return Links(peers, path, radio, PairLink(wifi, address.prefixLength, excluded))
    }
}
