package com.mpds.online

import java.net.InetAddress
import java.net.Socket
import java.net.SocketException
import javax.net.SocketFactory

internal class RoomSocketFactory(private val delegate: SocketFactory = SocketFactory.getDefault()) : SocketFactory() {
    private fun Socket.configure(): Socket {
        try {
            tcpNoDelay = true
            return this
        } catch (e: SocketException) {
            close()
            throw e
        }
    }

    override fun createSocket(): Socket = delegate.createSocket().configure()

    override fun createSocket(host: String, port: Int): Socket = delegate.createSocket(host, port).configure()

    override fun createSocket(host: InetAddress, port: Int): Socket = delegate.createSocket(host, port).configure()

    override fun createSocket(host: String, port: Int, local: InetAddress, localPort: Int): Socket =
        delegate.createSocket(host, port, local, localPort).configure()

    override fun createSocket(host: InetAddress, port: Int, local: InetAddress, localPort: Int): Socket =
        delegate.createSocket(host, port, local, localPort).configure()
}
