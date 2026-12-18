package eu.emufii.app.wg

import android.content.Context
import android.content.Intent
import android.net.VpnService
import eu.emufii.app.network.CoordinatorClient
import kotlinx.coroutines.flow.StateFlow

object EmufiiWgManager {

    // The VPN service and room screen share the token issued on the first heartbeat.
    internal val hostedPspPresence by lazy { CoordinatorClient() }
    internal val tunnelGuestPresence by lazy {
        val client = CoordinatorClient()
        TunnelGuestPresence({ onlineAttempt }, client::tunnelHeartbeat, client::leaveSession, { CoordinatorClient.deviceId })
    }

    val state: StateFlow<WgState> get() = EmufiiWgService.state

    fun prepare(ctx: Context): Intent? = VpnService.prepare(ctx)

    /** Foreground service: GoBackend would otherwise start its own in the background. */
    fun start(ctx: Context, code: String, info: WgTunnelInfo, announceDns: Boolean = false, hostedPsp: Boolean = false) {
        startRoom(ctx, code, info, announceDns, hostedPsp)
    }

    internal fun startRoom(
        ctx: Context, code: String, info: WgTunnelInfo, announceDns: Boolean = false, hostedPsp: Boolean = false,
        tunnelGuest: Boolean = false,
    ): Long {
        val configText = WgConfig.render(
            info,
            WgKeys.privateKeyBase64(ctx),
            dns = if (announceDns) WgConfig.RELAY_ADDRESS else null
        )
        val attempt = EmufiiWgService.lifecycle.reserve()
        ctx.startForegroundService(EmufiiWgService.startIntent(ctx, code, configText, info.address, hostedPsp, attempt, tunnelGuest))
        return attempt
    }

    fun stop(ctx: Context) {
        ctx.startService(EmufiiWgService.stopIntent(ctx))
    }

    internal fun stop(ctx: Context, attempt: Long?) {
        ctx.startService(EmufiiWgService.stopIntent(ctx, attempt))
    }

    internal suspend fun awaitRoom(attempt: Long, code: String, address: String) =
        EmufiiWgService.lifecycle.await(attempt, code, address)

    internal fun active(attempt: Long?) = attempt == null || EmufiiWgService.lifecycle.active(attempt)
    internal val onlineAttempt get() = EmufiiWgService.lifecycle.onlineAttempt

    fun publicKey(ctx: Context): String = WgKeys.publicKeyBase64(ctx)
}
