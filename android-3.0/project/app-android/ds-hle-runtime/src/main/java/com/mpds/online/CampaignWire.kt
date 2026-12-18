package com.mpds.online

import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

interface CampaignWire {
    fun oneWayNs(arrivalNs: Long): Long
    fun forwarded(lane: String, outbound: Boolean, arrivalNs: Long, sentNs: Long, payloadBytes: Int)
    fun echo(lane: String, issuedMs: Double, receivedMs: Double)
    fun authority(outbound: Boolean, packet: ByteArray) {}
    fun streamSend(lane: String, repeated: Boolean) {}

    interface ChallengeTiming {
        fun challengeQueued(lane: String, issuedMs: Double, queuedMs: Double)
    }

    interface ReceiveClock {
        fun sent(lane: String, counter: Long, timeNs: Long)
        fun origin(lane: String, counter: Long, arrivalNs: Long): Long?
        fun transitNs(timeNs: Long): Long
        fun delivered(lane: String, originNs: Long?, arrivalNs: Long, deliveredNs: Long, payloadBytes: Int)
    }

    companion object {
        @Volatile var observer: CampaignWire? = null
        @Volatile var idleRttLane: String? = null
        @Volatile var packetTiming: ((String, Boolean, Long, Long) -> Unit)? = null

        private val dataHeader = "N2D1".encodeUtf8()

        internal fun sampledCounter(packet: ByteString): Long? =
            if (packet.size >= 28 && packet[27].toInt() and 15 == 0) recordCounter(packet) else null

        internal fun recordCounter(packet: ByteString): Long? {
            if (packet.size !in 82..RoomRelayCodec.MAX_PACKET ||
                !packet.startsWith(dataHeader)) return null
            var value = 0L
            for (offset in 20 until 28) value = (value shl 8) or (packet[offset].toLong() and 255L)
            return value.takeIf { it != 0L }
        }
    }
}

internal class CampaignWireQueue(
    private val lane: String,
    private val monitor: CampaignWire,
    private val worker: ScheduledThreadPoolExecutor,
    private val failed: () -> Unit,
) {
    private data class Packet(val tracked: Boolean, val origin: Long?, val arrival: Long, val due: Long, val size: Int, val payload: Int, val deliver: () -> Boolean)
    private val clock = monitor as? CampaignWire.ReceiveClock
    private val up = ArrayDeque<Packet>()
    private val down = ArrayDeque<Packet>()
    private var bytes = 0
    private var closed = false
    private val record = "N2D1".encodeUtf8()

    @Synchronized fun submit(outbound: Boolean, packet: ByteString, deliver: () -> Boolean): Boolean {
        if (closed || up.size + down.size >= 1024 || bytes + packet.size > 1048576) return false
        val arrival = System.nanoTime()
        val queue = if (outbound) up else down
        val payload = if (packet.startsWith(record)) (packet.size - 82).coerceAtLeast(0) else 0
        val counter = if (clock == null) null else CampaignWire.recordCounter(packet)
        if (clock != null && outbound) {
            if (counter != null) clock.sent(lane, counter, arrival)
            return deliver()
        }
        val origin = counter?.let { clock?.origin(lane, it, arrival) }
        val due = when {
            clock == null -> arrival + monitor.oneWayNs(arrival)
            origin != null -> maxOf(arrival, origin + clock.transitNs(origin))
            else -> arrival
        }
        queue.addLast(Packet(counter != null, origin, arrival, due, packet.size, payload, deliver))
        bytes += packet.size
        if (queue.size == 1) schedule(queue, outbound)
        return !closed
    }

    private fun schedule(queue: ArrayDeque<Packet>, outbound: Boolean) {
        try {
            worker.schedule({ drain(queue, outbound) }, (queue.first().due - System.nanoTime()).coerceAtLeast(0), TimeUnit.NANOSECONDS)
        } catch (_: RejectedExecutionException) {
            close()
        }
    }

    private fun drain(queue: ArrayDeque<Packet>, outbound: Boolean) {
        while (true) {
            val head = synchronized(this) {
                if (closed || queue.isEmpty()) return
                if (System.nanoTime() < queue.first().due) { schedule(queue, outbound); return }
                queue.first()
            }
            if (!head.deliver()) { failed(); return }
            val time = System.nanoTime()
            if (clock == null) monitor.forwarded(lane, outbound, head.arrival, time, head.payload)
            else if (head.tracked) clock.delivered(lane, head.origin, head.arrival, time, head.payload)
            synchronized(this) {
                if (closed) return
                bytes -= queue.removeFirst().size
                if (queue.isEmpty()) return
            }
        }
    }

    fun challengeQueued(issuedMs: Double, queuedMs: Double) {
        (monitor as? CampaignWire.ChallengeTiming)?.challengeQueued(lane, issuedMs, queuedMs)
    }

    fun echo(sent: Double, received: Double) = monitor.echo(lane, sent, received)
    fun streamSend(repeated: Boolean) = monitor.streamSend(lane, repeated)

    @Synchronized fun close() { closed = true; up.clear(); down.clear(); bytes = 0 }
}
