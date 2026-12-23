package eu.emufii.app.retro

import eu.emufii.app.psp.HOST_SENTINEL
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

internal class LinkSubnet(cidr: String) {
    private val network = address(cidr.substringBefore('/'))
    private val size = 1 shl (32 - cidr.substringAfter('/').toInt().also { require(it in 24..28) })

    init {
        require(network[0].toInt() == 10 && network[1].toInt() == 67)
        require(network[3].toInt() and (size - 1) == 0)
    }

    fun allows(ip: InetAddress): Boolean {
        val bytes = ip.address
        if (bytes.size != 4 || (0..2).any { bytes[it] != network[it] }) return false
        val index = (bytes[3].toInt() and 255) - (network[3].toInt() and 255)
        return index in 1 until size - 1
    }

    fun local(ip: String): InetAddress = InetAddress.getByAddress(address(ip)).also { require(allows(it)) }

    private fun address(ip: String): ByteArray {
        val parts = ip.split('.')
        require(parts.size == 4)
        return ByteArray(4) { parts[it].toInt().also { octet -> require(octet in 0..255) }.toByte() }
    }
}

internal class LinkConnection(
    private val local: InetAddress,
    private val subnet: LinkSubnet?,
    private val valid: () -> Boolean,
) : Closeable {
    @Volatile private var listener: ServerSocket? = null
    @Volatile private var peer: Socket? = null
    @Volatile private var closed = false

    init {
        require(subnet?.allows(local) ?: local.isLoopbackAddress)
    }

    fun active() = !closed && valid()

    fun connect(host: Boolean): Socket {
        val start = System.nanoTime()
        fun waiting() = active() && System.nanoTime() - start < TimeUnit.MINUTES.toNanos(4)
        if (host) {
            ServerSocket().use { server ->
                listener = server
                check(waiting())
                server.reuseAddress = true
                server.soTimeout = 1000
                server.bind(InetSocketAddress(local, LinkWire.PORT), 1)
                while (waiting()) {
                    val socket = try { server.accept() } catch (_: SocketTimeoutException) { continue }
                    val ip = socket.inetAddress
                    if (subnet?.let { it.allows(ip) && ip != local } ?: ip.isLoopbackAddress) {
                        peer = socket
                        if (waiting()) return socket
                    }
                    socket.close()
                }
            }
        } else {
            val address = InetSocketAddress(if (subnet == null) local else InetAddress.getByName(HOST_SENTINEL), LinkWire.PORT)
            while (waiting()) {
                val socket = Socket()
                peer = socket
                try {
                    if (!waiting()) break
                    socket.bind(InetSocketAddress(local, 0))
                    socket.connect(address, 1500)
                    if (waiting()) return socket
                } catch (_: IOException) {
                    if (!waiting()) break
                }
                socket.close()
                Thread.sleep(400)
            }
        }
        close()
        throw IOException("Game Link room unavailable")
    }

    override fun close() {
        closed = true
        runCatching { listener?.close() }
        runCatching { peer?.close() }
    }
}
