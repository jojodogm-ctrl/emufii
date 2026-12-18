package eu.emufii.app.ds

import android.content.Context
import android.net.ConnectivityManager
import android.net.InetAddresses
import android.net.IpPrefix
import android.net.Network
import android.net.NetworkCapabilities
import android.net.RouteInfo
import eu.emufii.app.wg.WgConfig
import eu.emufii.app.wg.WgState
import eu.emufii.app.wg.WgTunnelInfo
import eu.emufii.dsnemul.NemulRoundRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

internal class SilverTunnel(private val code: String, service: JSONObject?) {
    private val port = requireNotNull(service?.opt("relayPort") as? Int)

    init {
        require(port in 1..65535 && service?.opt("relayKind") == "nemul-aesgcm" &&
            service.opt("protocol") == NemulRoundRequest.WIRE_PROTOCOL &&
            service.opt("relayAddress") == WgConfig.RELAY_ADDRESS)
    }

    fun requireClaim(info: WgTunnelInfo) {
        require(info.relayAllowedIps.split(',').any { it.trim() == WgConfig.RELAY_ADDRESS + "/32" })
    }

    fun requireEndpoint(address: String, port: Int) {
        require(address == WgConfig.RELAY_ADDRESS && port == this.port)
    }

    suspend fun awaitIdle(states: StateFlow<WgState>) {
        checkNotNull(withTimeoutOrNull(3_000) { states.first { it == WgState.Idle } })
    }

    suspend fun <T : Any> awaitOnline(
        states: StateFlow<WgState>, info: WgTunnelInfo, route: () -> T?,
    ): T {
        val expected = WgState.Online(code, info.address)
        return checkNotNull(withTimeoutOrNull(12_000) {
            states.first {
                when (it) {
                    WgState.Idle, WgState.Starting(code) -> false
                    expected -> true
                    else -> error("DS tunnel unavailable")
                }
            }
            var network = route()
            while (network == null) {
                delay(100)
                check(states.value == expected)
                network = route()
            }
            check(states.value == expected)
            network
        })
    }

    fun <T : Any> requireCurrent(
        states: StateFlow<WgState>, info: WgTunnelInfo, network: T, route: () -> T?,
    ) {
        check(network == route() && states.value == WgState.Online(code, info.address))
    }

    inner class Owner<T : Any>(private val info: WgTunnelInfo) {
        @Volatile var network: T? = null

        fun canStop(current: WgState, route: () -> T?): Boolean {
            if (current != WgState.Starting(code) && current != WgState.Online(code, info.address) &&
                current != WgState.Idle && current != WgState.Offline(code)) return false
            val selected = network ?: return true
            return runCatching { route()?.let { it == selected } ?: true }.getOrDefault(false)
        }
    }

    @Suppress("DEPRECATION")
    fun network(context: Context, info: WgTunnelInfo): Network? {
        val manager = checkNotNull(context.getSystemService(ConnectivityManager::class.java))
        val target = IpPrefix(InetAddresses.parseNumericAddress(WgConfig.RELAY_ADDRESS), 32)
        return manager.allNetworks.singleOrNull { net ->
            val caps = manager.getNetworkCapabilities(net) ?: return@singleOrNull false
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@singleOrNull false
            val link = manager.getLinkProperties(net) ?: return@singleOrNull false
            link.linkAddresses.any { it.address.hostAddress == info.address } &&
                link.routes.any { it.destination == target && it.type == RouteInfo.RTN_UNICAST }
        }
    }
}
