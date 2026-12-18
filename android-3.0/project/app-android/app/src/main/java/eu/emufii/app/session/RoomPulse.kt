package eu.emufii.app.session

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom

internal const val ROOM_QUIET_MS = 900L

internal class RoomPath

internal data class RoomObservation(val paths: Set<RoomPath>, val oldestReply: Long)

internal data class RoomTiming(
    val medianMs: Int,
    val p90Ms: Int,
    val lost: Int,
    val probes: Int,
    val routedMs: Int,
    val spikeMs: Int? = null,
    private val unstablePeer: Boolean = false,
    val observation: RoomObservation? = null,
    private val variablePeerRouteMs: Int = 0,
) {
    val unstable: Boolean get() = unstablePeer || lost * 10 > probes || routedMs > 240 || p90Ms - medianMs > 70

    val jitterRouteMs: Int get() {
        if (variablePeerRouteMs > 0) return variablePeerRouteMs
        val jitter = p90Ms - medianMs
        return if (jitter >= 15 && jitter * 4 > medianMs) routedMs else 0
    }
}

internal class RoomPulse(
    room: String,
    private val tunnel: PairLink,
    private val host: InetSocketAddress,
) {
    private val tag = ByteBuffer.wrap(
        MessageDigest.getInstance("SHA-256").digest("Emufii/RTT/1/$room".toByteArray())
    ).long
    private val hosting = tunnel.address == host.address
    private val peers = mutableMapOf<InetSocketAddress, Window>()
    private var next = 0L

    fun request(now: Long): ByteArray? {
        if (hosting || !tunnel.accepts(host.address) || now < next) return null
        val window = peers.getOrPut(host) { Window(discovering = true) }
        if (!window.canRequest(now)) return null
        next = now + window.interval(now)
        return packet(window.start(now), 0)
    }

    // Both sides time their own challenge. No clock or reported latency from the peer is trusted.
    fun reply(peer: InetSocketAddress, bytes: ByteArray, now: Long): ByteArray? {
        if (bytes.size != SIZE || !tunnel.accepts(peer.address)) return null
        val input = ByteBuffer.wrap(bytes)
        if (input.long != tag) return null
        val guestNonce = input.long
        val hostNonce = input.long
        if (!hosting) {
            val window = peers[host] ?: return null
            if (peer != host || hostNonce == 0L) return null
            // Return both nonces for an expired discovery request. Neither side samples it.
            if (window.expiredAtDiscovery(guestNonce, now)) return bytes
            if (!window.finish(guestNonce, now)) return null
            next = minOf(next, now + window.interval(now))
            return packet(0, hostNonce)
        }
        if (guestNonce == 0L) {
            peers[peer]?.finish(hostNonce, now)
            return null
        }
        if (hostNonce != 0L) {
            peers[peer]?.cancelDiscovery(guestNonce, hostNonce, now)
            return null
        }
        if (peer !in peers) {
            peers.entries.removeAll { !it.value.active(now) }
            if (peers.size >= MAX_GUESTS || peers.keys.any { it.address == peer.address }) return null
        }
        val window = peers.getOrPut(peer) { Window() }
        if (!window.accept(guestNonce, now)) return null
        return packet(guestNonce, window.start(now, guestNonce))
    }

    fun timing(now: Long, guests: Int): RoomTiming? {
        val required = if (hosting) guests else 1
        val active = peers.values.filter { it.active(now) }
        if (required !in 1..MAX_GUESTS || active.size != required) return null
        val valid = active.map { it.timing(now) ?: return null }.sortedByDescending { it.routedMs }
        val longest = valid.take(2).sumOf { it.routedMs }
        // The slowest steady guest can mask jitter on the other leg of a guest-to-guest route.
        val variable = valid.indexOfFirst { it.jitterRouteMs > 0 }
        return RoomTiming(
            valid.maxOf { it.medianMs }, valid.maxOf { it.p90Ms },
            valid.sumOf { it.lost }, valid.sumOf { it.probes },
            longest,
            spikeMs = valid.mapNotNull { it.spikeMs }.maxOrNull(),
            unstablePeer = valid.any { it.unstable },
            variablePeerRouteMs = when {
                valid.size == 1 || variable < 0 -> 0
                variable == 0 -> longest
                else -> valid.first().routedMs + valid[variable].routedMs
            },
        )
    }

    fun observation(now: Long, guests: Int): RoomTiming? {
        val timing = timing(now, guests) ?: return null
        val active = peers.values.filter { it.active(now) }
        val stamp = RoomObservation(active.mapTo(mutableSetOf()) { it.path }, active.minOf { checkNotNull(it.lastReply) })
        return timing.copy(observation = stamp)
    }

    fun measure(socket: DatagramSocket, guests: Int, active: () -> Boolean, update: (RoomTiming?) -> Unit) {
        require(socket.localAddress == tunnel.address)
        val buffer = ByteArray(SIZE + 1)
        val input = DatagramPacket(buffer, buffer.size)
        socket.soTimeout = 50
        var refresh = 0L
        while (active()) {
            val now = System.nanoTime() / 1_000_000L
            request(now)?.let { socket.send(DatagramPacket(it, it.size, host)) }
            if (now >= refresh) {
                update(observation(now, guests))
                refresh = now + 500
            }
            input.length = buffer.size
            try {
                socket.receive(input)
            } catch (_: SocketTimeoutException) {
                continue
            }
            if (input.length != SIZE || !active()) continue
            val peer = input.socketAddress as? InetSocketAddress ?: continue
            reply(peer, buffer.copyOf(input.length), System.nanoTime() / 1_000_000L)?.let {
                socket.send(DatagramPacket(it, it.size, peer))
            }
        }
    }

    private fun packet(guest: Long, host: Long) =
        ByteBuffer.allocate(SIZE).putLong(tag).putLong(guest).putLong(host).array()

    private class Window(discovering: Boolean = false) {
        private class Probe(val sent: Long, val peerNonce: Long) {
            var received: Long? = null
            var cancelled = false
            val rtt: Int? get() = if (cancelled) null else received?.let { (it - sent).toInt().coerceAtLeast(1) }
        }
        private val probes = linkedMapOf<Long, Probe>()
        val path = RoomPath()
        var lastReply: Long? = null
            private set
        private var sampleFrom = if (discovering) Long.MAX_VALUE else Long.MIN_VALUE
        private var firstReply = Long.MAX_VALUE
        private var sizeFrom = Long.MIN_VALUE

        fun active(now: Long) = probes.values.lastOrNull()?.let { now - it.sent < STALE_MS } == true
        fun interval(now: Long) = when {
            probes.size < 24 -> 50L
            !fresh(now) -> 1000L
            probes.values.count { it.sent >= sampleFrom } < 24 -> 50L
            else -> 300L
        }
        private fun fresh(now: Long) = lastReply?.let { now - it < STALE_MS } == true

        // Queued requests can reach the host together. Budget them from receipt of the response.
        fun canRequest(now: Long) =
            probes.values.count { now - (it.received ?: it.sent) < 1000 } < PROBES_PER_SECOND

        fun accept(nonce: Long, now: Long): Boolean =
            probes.values.none { it.peerNonce == nonce } &&
                probes.values.count { now - it.sent < 1000 } < PROBES_PER_SECOND

        fun start(now: Long, peerNonce: Long = 0): Long {
            if (!active(now)) probes.clear()
            if (probes.size == 48) probes.remove(probes.keys.first())
            var nonce: Long
            do { nonce = random.nextLong() } while (nonce == 0L || nonce in probes)
            probes[nonce] = Probe(now, peerNonce)
            return nonce
        }

        fun expiredAtDiscovery(nonce: Long, now: Long): Boolean {
            val probe = probes[nonce] ?: return false
            if (probe.received != null || minOf(firstReply, now) - probe.sent < TIMEOUT_MS) return false
            probe.received = now
            probe.cancelled = true
            return true
        }

        fun cancelDiscovery(guestNonce: Long, hostNonce: Long, now: Long) {
            val probe = probes[hostNonce] ?: return
            if (probe.peerNonce != guestNonce || probe.received != null || probe.sent >= firstReply) return
            if (now - probe.sent in 0 until TIMEOUT_MS) probe.cancelled = true
        }

        fun finish(nonce: Long, now: Long): Boolean {
            val probe = probes[nonce] ?: return false
            val elapsed = now - probe.sent
            if (probe.cancelled || probe.received != null || elapsed !in 0 until TIMEOUT_MS) return false
            if (sampleFrom != Long.MAX_VALUE && now - (lastReply ?: probes.values.first().sent) >= STALE_MS) {
                probes.clear()
                probes[nonce] = probe
            }
            probe.received = now
            sampleFrom = minOf(sampleFrom, probe.sent)
            if (lastReply == null) firstReply = now
            lastReply = now
            followRouteChange()
            return true
        }

        private fun followRouteChange() {
            if (probes.size < 24) return
            val series = probes.values.filter { !it.cancelled && it.sent >= maxOf(sizeFrom, sampleFrom) }
                .dropLastWhile { it.rtt == null }
            if (series.size < 24 || series.any { it.rtt == null }) return
            val recent = series.takeLast(12)
            val low = recent.minOf { it.rtt!! }
            val high = recent.maxOf { it.rtt!! }
            if (high - low > 20) return
            val prior = series.takeLast(24).take(12)
            if (prior.count { it.rtt!! <= low - 25 } >= 9 || prior.count { it.rtt!! >= high + 25 } >= 9) {
                // Retain the old nonces for replay checks while sizing the buffer from the new route.
                sizeFrom = recent.first().sent
            }
        }

        fun timing(now: Long): RoomTiming? {
            if (!fresh(now)) return null
            val lost = probes.values.count {
                it.sent >= sampleFrom && !it.cancelled && it.received == null && now - it.sent >= TIMEOUT_MS
            }
            val ordered = probes.values.mapNotNull { if (it.sent >= sizeFrom) it.rtt else null }
            if (ordered.size < 12) return null
            val samples = ordered.sorted()
            val median = samples[(samples.size - 1) / 2]
            val high = samples[(samples.size * 9 - 1) / 10]
            val spike = samples.last().takeIf { it - median >= 100 }
            val budget = maxOf(minOf(high, median + 45), ordered.takeLast(3).min())
            return RoomTiming(median, high, lost, lost + samples.size, budget, spike,
                unstablePeer = now - checkNotNull(lastReply) >= ROOM_QUIET_MS)
        }
    }

    companion object {
        const val SIZE = 24
        private const val MAX_GUESTS = 7
        private const val PROBES_PER_SECOND = 36
        private const val STALE_MS = 2500L
        private const val TIMEOUT_MS = 1200L
        private val random = SecureRandom()
    }
}
