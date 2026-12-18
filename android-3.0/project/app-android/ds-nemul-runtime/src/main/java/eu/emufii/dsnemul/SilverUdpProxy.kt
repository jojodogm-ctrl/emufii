package eu.emufii.dsnemul

import java.io.Closeable
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

internal class SilverUdpProxy(
    address: InetAddress,
    port: Int,
    capability: ByteArray,
    session: ByteArray,
    seat: Int,
    players: Int,
    private val clock: () -> Long = System::nanoTime,
    private val inbox: SilverInbox = SilverInbox(),
) : Closeable {
    private val wire = SilverWire(capability, session, seat, players)
    private val socket = DatagramSocket()
    private val failures = AtomicLong()
    private val refused = AtomicLong()
    private val receiver = Thread(::receive, "silver-udp")

    init {
        try {
            socket.connect(address, port)
            receiver.start()
        } catch (error: Exception) {
            socket.close()
            wire.destroy()
            throw error
        }
    }

    private fun receive() {
        val buffer = ByteArray(SilverWire.MAX_DATAGRAM + 1)
        val packet = DatagramPacket(buffer, buffer.size)
        while (!socket.isClosed) {
            try {
                packet.length = buffer.size
                socket.receive(packet)
                val now = clock()
                val data = wire.decode(buffer.copyOf(packet.length))
                if (data == null || !inbox.offer(data, now)) refused.incrementAndGet()
            } catch (_: IOException) {
                if (socket.isClosed) return
                failures.incrementAndGet()
                Thread.sleep(25)
            }
        }
    }

    fun send(data: ByteArray) {
        val packet = wire.encode(data)
        try {
            socket.send(DatagramPacket(packet, packet.size))
        } catch (_: IOException) {
            failures.incrementAndGet()
        }
    }

    fun deliver(waitNs: Long, accept: (ByteArray, Long) -> Unit) = inbox.deliver(waitNs, accept)

    fun uploaded() = wire.uploaded()
    fun downloaded() = wire.downloaded()
    fun refused() = refused.get()
    fun failures() = failures.get()

    override fun close() {
        socket.close()
        receiver.join(500)
        wire.destroy()
        inbox.clear()
    }
}

internal class SilverInbox {
    private class Arrival(val data: ByteArray, val at: Long)
    private val incoming = ArrayBlockingQueue<Arrival>(512)
    private val stop = Arrival(ByteArray(0), 0L)
    @Volatile private var stopped = false

    fun offer(data: ByteArray, at: Long) = incoming.offer(Arrival(data, at))

    fun stop() {
        stopped = true
        incoming.offer(stop)
    }

    fun clear() = incoming.clear()

    fun deliver(waitNs: Long, accept: (ByteArray, Long) -> Unit) {
        if (stopped) return
        var item = incoming.poll(waitNs.coerceIn(0, 10_000_000L), TimeUnit.NANOSECONDS) ?: return
        repeat(128) { i ->
            if (item === stop || stopped) return
            accept(item.data, item.at)
            if (i == 127) return
            item = incoming.poll() ?: return
        }
    }
}
