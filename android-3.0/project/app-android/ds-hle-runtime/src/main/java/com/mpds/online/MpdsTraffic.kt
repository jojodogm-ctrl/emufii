package com.mpds.online

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** One TEST run in the UI process. No packet, invitation or room code is retained. */
object MpdsTraffic {
    private val active = AtomicReference<Window?>()

    internal fun pauseBeforeFrame() = active.get()?.pauseBeforeFrame() == true

    fun begin(host: Boolean): Window {
        check(BuildConfig.TEST_HLE)
        return Window(host).also { check(active.compareAndSet(null, it)) }
    }

    internal enum class Lane(val label: String) {
        LOBBY("lobby"), ASSETS("assets"), SDK("sdk"), AUTHORITY("authority"), CHECKPOINT("checkpoint"),
        REPLACEMENT("replacement"), OTHER("other")
    }

    internal enum class Kind(val label: String, val notification: Boolean = false) {
        SOCKET("binary"), ACCEPTED("accepted"), REFUSED("refused"),
        CHALLENGE("challenge"), PROOF("proof"), AUTHENTICATED("authenticated"), REQUEST("request"),
        IDENTITY("identity"), COMMITTED("committed"), READY("ready"), MESSAGE("message"), PULSE("pulse"),
        CALL("call"), REPLY("reply"), MEMBER("member", true), RECEIVE("receive", true), COMPLETE("completion", true),
        SAVED("savedStatus", true), READY_STATUS("readyStatus", true), DRAIN("drain", true),
        PENDING("pending", true), RF("rfAdmission", true), NATIVE("nativeAdmission", true), UNKNOWN("unknown")
    }

    internal fun open(admission: RoomInvitation.Admission, route: RoomInvitation.Channel, host: Boolean,
                      special: Lane? = null): Channel? {
        if (!BuildConfig.TEST_HLE) return null
        val window = active.get() ?: return null
        val room = admission.room
        val digest = room["romSha256"] as? String
        val lane = when {
            room["players"] != 2.0 || room["seat"] != 2.0 || route.config.seat != 1 ||
                room["game"] != "experimental" || room["sendROM"] != false ||
                room["romBytes"] != 33_554_432.0 || (room["sdkAdapter"] ?: "auto") != "auto" ||
                room["guestBoot"] != "cartridge" || digest == null || digest !in RoomHlePolicy.MPDS_CARTRIDGES -> Lane.OTHER
            special != null -> special
            route === admission.sdk -> Lane.SDK
            route === admission.assets -> Lane.ASSETS
            route === admission.lobby -> Lane.LOBBY
            route === admission.authority -> Lane.AUTHORITY
            else -> Lane.OTHER
        }
        val epoch = room["epoch"] as? String
        return window.open(host, lane, if (epoch == null) 0 else stamp(epoch))
    }

    // Independent signed lobby and game epochs. Keep each comparison value exact in JSON readers.
    internal fun stamp(epoch: String): Long {
        val bytes = MessageDigest.getInstance("SHA-256").digest(("mpds-traffic-v1/" + epoch).toByteArray())
        return (ByteBuffer.wrap(bytes).long ushr 12) + 1L
    }

    internal fun interrupted(reason: String) = when (reason) {
        "stopped", "carrier-closed", "round-retired" -> false
        else -> true
    }

    internal class Channel(private val owner: Window, val lane: Lane) {
        internal var closed = false
        fun socket(tx: Boolean, size: Int) = owner.add(this, tx, Kind.SOCKET, size)
        fun payload(tx: Boolean, size: Int, accepted: Boolean) =
            owner.add(this, tx, if (accepted) Kind.ACCEPTED else Kind.REFUSED, size)

        fun frame(tx: Boolean, type: Int, body: Int) {
            val kind = when (type) {
                RoomAssetWire.CHALLENGE -> Kind.CHALLENGE
                RoomAssetWire.PROOF -> Kind.PROOF
                RoomAssetWire.AUTHENTICATED -> Kind.AUTHENTICATED
                RoomAssetWire.REQUEST -> Kind.REQUEST
                RoomAssetWire.END -> Kind.IDENTITY
                16 -> Kind.READY
                17 -> Kind.MESSAGE
                18 -> Kind.PULSE
                else -> Kind.UNKNOWN
            }
            owner.add(this, tx, kind, body + 5)
        }

        fun committed(tx: Boolean) = owner.add(this, tx, Kind.COMMITTED, 1)
        fun confirmed() = owner.confirm(this)

        fun control(tx: Boolean, code: Int, body: Int) {
            // WmSdkNet.h also emits asynchronous notifications without a request ID.
            val kind = if (body !in 1..1024) Kind.UNKNOWN else when (code) {
                in 1..13, in 16..27, 30, 32, 33 -> if (body >= 9) Kind.CALL else Kind.UNKNOWN
                RoomControlTiming.REPLY -> if (body >= 9) Kind.REPLY else Kind.UNKNOWN
                129 -> Kind.MEMBER
                130 -> Kind.RECEIVE
                131 -> Kind.COMPLETE
                133 -> Kind.SAVED
                136 -> Kind.READY_STATUS
                137 -> Kind.DRAIN
                138 -> Kind.PENDING
                139 -> Kind.RF
                140 -> Kind.NATIVE
                else -> Kind.UNKNOWN
            }
            owner.add(this, tx, kind, body + 4)
        }

        fun close(interrupted: Boolean) = owner.retire(this, interrupted)
    }

    class Window internal constructor(private val host: Boolean) : AutoCloseable {
        private val opened = LongArray(Lane.entries.size)
        private val counts = LongArray(Lane.entries.size * 2 * Kind.entries.size * 2)
        private var live = 0L
        private var interrupted = 0L
        private var confirmed = 0L
        private var lobbyStamp = 0L
        private var roundStamp = 0L
        private var ended = false
        @Volatile private var pauseRequested = false
        private val frameBoundary = CountDownLatch(1)

        internal fun pauseBeforeFrame(): Boolean {
            if (!pauseRequested) return false
            frameBoundary.countDown()
            return true
        }

        fun pausedCounters(): Map<String, Long> {
            synchronized(this) {
                check(!ended)
                pauseRequested = true
            }
            check(frameBoundary.await(3, TimeUnit.SECONDS)) { "No MPDS frame boundary" }
            return synchronized(this) {
                check(!ended)
                report(false)
            }
        }

        @Synchronized internal fun open(server: Boolean, lane: Lane, stamp: Long): Channel? {
            if (ended) return null
            val actual = if (host == server) lane else Lane.OTHER
            if (stamp == 0L) interrupted++
            if (actual == Lane.LOBBY) lobbyStamp = stamp
            if (actual == Lane.ASSETS || actual == Lane.SDK) {
                if (roundStamp != 0L && roundStamp != stamp) interrupted++
                roundStamp = stamp
            }
            opened[actual.ordinal]++
            live++
            return Channel(this, actual)
        }

        private fun offset(lane: Lane, tx: Boolean, kind: Kind) =
            ((lane.ordinal * 2 + (if (tx) 1 else 0)) * Kind.entries.size + kind.ordinal) * 2

        @Synchronized internal fun add(channel: Channel, tx: Boolean, kind: Kind, size: Int) {
            if (ended) return
            if (channel.closed || size < 0) { interrupted++; return }
            val index = offset(channel.lane, tx, kind)
            counts[index]++
            counts[index + 1] += size.toLong()
        }

        @Synchronized internal fun confirm(channel: Channel) {
            if (ended) return
            if (channel.closed || channel.lane != Lane.ASSETS) interrupted++ else confirmed++
        }

        @Synchronized internal fun retire(channel: Channel, failed: Boolean) {
            if (ended || channel.closed) return
            channel.closed = true
            live--
            if (failed) interrupted++
        }

        @Synchronized fun idle(): Boolean = live == 0L

        @Synchronized override fun close() {
            ended = true
            active.compareAndSet(this, null)
        }

        private fun validCount(lane: Lane, fromHost: Boolean, kind: Kind, count: Long): Boolean {
            val auth = if (fromHost) kind == Kind.CHALLENGE || kind == Kind.AUTHENTICATED
                else kind == Kind.PROOF
            return when (lane) {
                Lane.ASSETS -> {
                    val metadata = if (fromHost) kind == Kind.IDENTITY else kind == Kind.REQUEST || kind == Kind.COMMITTED
                    count == (if (auth || metadata) 1L else 0L)
                }
                Lane.LOBBY -> when {
                    auth || kind == Kind.READY -> count == 1L
                    kind == Kind.MESSAGE -> count > 0L
                    kind == Kind.PULSE -> true
                    else -> count == 0L
                }
                Lane.SDK -> when {
                    fromHost && kind.notification -> true
                    kind == (if (fromHost) Kind.REPLY else Kind.CALL) -> count > 0L
                    else -> count == 0L
                }
                else -> false
            }
        }

        @Synchronized fun finish(retired: Boolean): Map<String, Long> {
            check(!ended)
            close()
            return report(retired)
        }

        private fun report(retired: Boolean): Map<String, Long> {
            val out = linkedMapOf("seat" to if (host) 1L else 2L, "retired" to if (retired) 1L else 0L,
                "live" to live, "interrupted" to interrupted, "assetConfirmations" to confirmed)
            out["lobbyStamp"] = lobbyStamp
            out["roundStamp"] = roundStamp
            var complete = retired && live == 0L && interrupted == 0L && confirmed == 1L &&
                lobbyStamp != 0L && roundStamp != 0L && lobbyStamp != roundStamp
            for (lane in Lane.entries) {
                val n = opened[lane.ordinal]
                val expected = lane == Lane.LOBBY || lane == Lane.ASSETS || lane == Lane.SDK
                if (n != (if (expected) 1L else 0L)) complete = false
                if (!expected && n == 0L) continue
                out[lane.label + ".channels"] = n
                for (tx in listOf(false, true)) {
                    val key = lane.label + (if (tx) ".tx." else ".rx.")
                    val fromHost = tx == host
                    var classified = 0L
                    for (kind in Kind.entries) {
                        val index = offset(lane, tx, kind)
                        val count = counts[index]
                        val bytes = counts[index + 1]
                        if (count != 0L) {
                            out[key + kind.label + ".count"] = count
                            out[key + kind.label + ".bytes"] = bytes
                        }
                        when (kind) {
                            Kind.SOCKET, Kind.ACCEPTED -> if (bytes == 0L) complete = false
                            Kind.REFUSED -> Unit
                            Kind.UNKNOWN -> if (count != 0L) complete = false
                            else -> {
                                classified += bytes
                                if (!validCount(lane, fromHost, kind, count)) complete = false
                            }
                        }
                    }
                    val delta = counts[offset(lane, tx, Kind.ACCEPTED) + 1] - classified
                    out[key + "unmatchedBytes"] = delta
                    if (delta != 0L) complete = false
                }
            }
            out["complete"] = if (complete) 1L else 0L
            return out
        }
    }
}
