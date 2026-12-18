package eu.emufii.app.session

import java.io.DataInputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom

internal data class PairLink(
    val address: Inet4Address,
    val prefix: Int,
    val gateways: Set<InetAddress> = emptySet(),
) {
    fun accepts(peer: InetAddress): Boolean {
        if (peer !is Inet4Address || peer == address || peer in gateways || prefix !in 1..30) return false
        val mask = -1 shl (32 - prefix)
        val local = ByteBuffer.wrap(address.address).int
        val remote = ByteBuffer.wrap(peer.address).int
        val host = remote and mask.inv()
        return (local and mask) == (remote and mask) && host != 0 && host != mask.inv()
    }
}

internal class WifiPair(
    room: String,
    private val tunnel: PairLink,
    private val wifi: PairLink,
    private val port: Int = 26617,
    private val bindNetwork: (Socket, PairLink) -> Unit = { _, _ -> },
) {
    private val tag = MessageDigest.getInstance("SHA-256").digest("Emufii/WiFi/1/$room".toByteArray())

    fun host(active: () -> Boolean): Inet4Address? = ServerSocket().use { lobby ->
        lobby.reuseAddress = true
        lobby.bind(InetSocketAddress(tunnel.address, port), 1)
        lobby.soTimeout = 400
        while (active()) {
            try {
                lobby.accept().use request@{ control ->
                    if (!tunnel.accepts(control.inetAddress)) return@request
                    control.soTimeout = TIMEOUT_MS
                    if (!control.matches(tag) || !active()) return@request
                    if (prove(control) && active()) return wifi.address
                }
            } catch (_: SocketTimeoutException) {
                continue
            }
        }
        null
    }

    private fun prove(control: Socket): Boolean = ServerSocket().use { local ->
        local.reuseAddress = true
        local.bind(InetSocketAddress(wifi.address, port), 1)
        local.soTimeout = TIMEOUT_MS
        // Both random halves travel through the room tunnel. Each side reveals only its own over Wi-Fi.
        val ask = ByteArray(16).also(random::nextBytes)
        val reply = ByteArray(16).also(random::nextBytes)
        control.getOutputStream().write(wifi.address.address + ask + reply)
        local.accept().use { peer ->
            peer.soTimeout = TIMEOUT_MS
            if (!wifi.accepts(peer.inetAddress) || !peer.matches(ask)) return false
            peer.getOutputStream().write(reply)
        }
        if (!control.matches(reply)) return false
        control.getOutputStream().write(ask)
        true
    }

    fun join(host: Inet4Address, active: () -> Boolean): Inet4Address? {
        if (!tunnel.accepts(host) || !active()) return null
        return connect(tunnel, host) { control ->
            control.getOutputStream().write(tag)
            val remote = InetAddress.getByAddress(control.read(4)) as Inet4Address
            val ask = control.read(16)
            val reply = control.read(16)
            if (!wifi.accepts(remote) || remote.hostAddress!!.startsWith("10.67.") || !active()) return@connect null
            val verified = connect(wifi, remote) { peer ->
                peer.getOutputStream().write(ask)
                peer.matches(reply)
            }
            if (!verified || !active()) return@connect null
            control.getOutputStream().write(reply)
            remote.takeIf { control.matches(ask) && active() }
        }
    }

    private fun <T> connect(from: PairLink, peer: Inet4Address, block: (Socket) -> T): T = Socket().use {
        bindNetwork(it, from)
        it.bind(InetSocketAddress(from.address, 0))
        it.soTimeout = TIMEOUT_MS
        it.connect(InetSocketAddress(peer, port), TIMEOUT_MS)
        block(it)
    }

    private fun Socket.read(size: Int) = ByteArray(size).also(DataInputStream(getInputStream())::readFully)

    private fun Socket.matches(bytes: ByteArray) = MessageDigest.isEqual(bytes, read(bytes.size))

    private companion object {
        const val TIMEOUT_MS = 2500
        val random = SecureRandom()
    }
}
