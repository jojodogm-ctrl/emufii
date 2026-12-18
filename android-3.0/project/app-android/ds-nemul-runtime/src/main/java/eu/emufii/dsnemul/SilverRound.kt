package eu.emufii.dsnemul

import java.nio.ByteBuffer
import java.nio.ByteOrder

internal data class SilverFingerprint(val commands: Long, val machine: Long)

internal interface SilverEmulator {
    fun sample(frame: Int): Long
    fun advance(frame: Int, commands: LongArray)
    fun fingerprint(frame: Int): SilverFingerprint
    fun canDrain(): Boolean
}

internal interface SilverObserver {
    fun executed(frame: Int, captured: Long, applied: Long, catchingUp: Boolean) {}
    fun blocked(frame: Int, source: Int, at: Long) {}
    fun resumed(frame: Int, epoch: Int, at: Long) {}
    fun changed(frame: Int, delay: Int, at: Long) {}
    fun missed(frame: Int, source: Int, at: Long) {}
    fun repeated(frame: Int, source: Int) {}
    fun refused() {}
}

/** The engine thread owns the clock, input history and every call to the emulator. */
internal class SilverRound(
    private val seat: Int,
    private val players: Int,
    private val core: SilverEmulator,
    private val send: (ByteArray) -> Unit,
    private val observer: SilverObserver = object : SilverObserver {},
    private val redundancy: Int = 2,
    private val clock: (() -> Long)? = null,
) {
    enum class Phase { NEW, STARTING, PLAY, REQUESTING, HALTED, ALIGNING, READY, ENDED }

    var phase = Phase.NEW
        private set
    var frame = 0
        private set
    var captured = 0
        private set
    var epoch = 0
        private set
    var reason = 0
        private set
    var problemFrame = 0
        private set
    var waitingFor = 0
        private set
    var nextTick = Long.MAX_VALUE
        private set
    var awaitingProgress = false
        private set
    val delay get() = transition.delay
    val reconnecting get() = phase in Phase.REQUESTING..Phase.READY

    private val inputs = SilverInputs(players)
    private val latest = IntArray(players + 1)
    private val transition = SilverTransition(seat, send)
    private val margins = SilverMargins(seat, players)
    private var target = 0
    private var stoppedAt = 0
    private var blockedAt = Long.MAX_VALUE
    private var deadline = Long.MAX_VALUE
    private var requestAt = NEVER
    private var registerAt = NEVER
    private var retryAt = NEVER
    private var voteAt = NEVER
    private var pendingVote: ByteArray? = null
    private var voteFrame = 0
    private var proof: ByteArray? = null
    private var cpuLate = false
    private var peerAhead = false
    private var clockLag = 0L
    private var recoveringThrough = 0
    private var lastTime = NEVER

    init {
        require(players in 2..4 && seat in 1..players && redundancy in 0..2)
    }

    private fun message(kind: Int, detail: Int = 0, id: Int = 0, at: Int = frame) =
        SilverPacket.message(seat, kind, detail, id, at).array()

    private fun fingerprint(type: Int, id: Int): ByteArray {
        val digest = core.fingerprint(frame)
        return SilverPacket.message(seat, type, 0, id, frame, 16)
            .putLong(digest.commands).putLong(digest.machine).array()
    }

    fun begin(now: Long) {
        check(phase == Phase.NEW)
        phase = Phase.STARTING
        proof = fingerprint(SilverPacket.READY, 0)
        deadline = now + BOOT_LIMIT
        tick(now)
    }

    fun leave(why: Int = SilverPacket.LEFT) {
        if (phase == Phase.ENDED) return
        finish(why, frame)
        repeat(3) { send(message(SilverPacket.LEAVE, why)) }
    }

    private fun finish(why: Int, at: Int) {
        phase = Phase.ENDED
        awaitingProgress = false
        reason = why
        problemFrame = at
        nextTick = Long.MAX_VALUE
        waitingFor = 0
    }

    private fun checkDeadline(now: Long): Boolean {
        require(now >= lastTime)
        lastTime = now
        if (phase == Phase.NEW || phase == Phase.ENDED) return false
        if (now >= deadline) {
            leave(SilverPacket.TIMEOUT)
            return false
        }
        return true
    }

    fun receive(bytes: ByteArray, now: Long, arrived: Long = now) {
        if (!checkDeadline(now)) return
        val sender = bytes.getOrNull(1)?.toInt() ?: -1
        if (sender == seat || !SilverPacket.accepts(bytes, sender, players)) {
            observer.refused()
            return
        }
        val data = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        val type = bytes[2].toInt()
        val detail = bytes[3].toInt()
        data.position(4)
        val id = data.int
        val at = data.int
        when (type) {
            SilverPacket.INPUT -> {
                repeat(detail) { i ->
                    val value = SilverPacket.readCommand(data)
                    val index = at + i
                    if (index <= frame - SilverInputs.RETAIN + SilverInputs.AHEAD ||
                        index > frame + SilverInputs.AHEAD) return@repeat
                    latest[sender] = maxOf(latest[sender], index)
                    val row = inputs[index]
                    if (row.contains(sender)) observer.repeated(index, sender)
                    if (!row.put(sender, value, minOf(now, arrived))) {
                        leave(SilverPacket.CONFLICT)
                        return
                    }
                }
            }
            SilverPacket.REQUEST -> if (detail == seat && at <= captured) {
                val row = inputs.retained(at)
                if (row == null || !row.contains(seat)) leave(SilverPacket.HISTORY)
                else publish(at, 1)
            }
            SilverPacket.END -> finish(detail, at)
            SilverPacket.AGREED -> if (at == voteFrame) pendingVote = null
            SilverPacket.FREEZE -> freeze(id, detail, now)
            SilverPacket.ALIGN -> if (phase == Phase.HALTED && id == epoch) {
                if (at !in frame..captured) {
                    leave(SilverPacket.HISTORY)
                    return
                }
                target = at
                phase = Phase.ALIGNING
                requestAt = NEVER
            }
            SilverPacket.RUN -> if (id == epoch && at == target) {
                if (phase == Phase.READY || phase == Phase.STARTING) resume(now)
                if (phase == Phase.PLAY || phase == Phase.REQUESTING) {
                    send(message(SilverPacket.RUNNING, id = id, at = at))
                }
            }
            SilverPacket.PROPOSE, SilverPacket.COMMIT, SilverPacket.CANCEL -> {
                transition.receive(type, id, at, detail, frame, now)
            }
            else -> observer.refused()
        }
    }

    private fun publish(first: Int, count: Int) {
        val packet = SilverPacket.message(seat, SilverPacket.INPUT, count, 0, first, 5 * count)
        for (i in first until first + count) {
            SilverPacket.writeCommand(packet, checkNotNull(inputs.retained(i)).commands[seat - 1])
        }
        send(packet.array())
    }

    private fun capture(now: Long) {
        if (captured >= SilverPacket.LAST_FRAME) {
            leave(SilverPacket.LIMIT)
            return
        }
        val index = ++captured
        val sampledAt = clock?.invoke() ?: now
        val value = core.sample(index)
        check(SilverPacket.validCommand(value))
        val row = inputs[index]
        peerAhead = row.sources != 0
        check(!row.contains(seat) && row.put(seat, value, now))
        row.captured = sampledAt
        row.due = now + delay * SILVER_TICK_NS
        row.revision = transition.revision
        val count = minOf(index, 1 + redundancy)
        publish(index - count + 1, count)
    }

    private fun freeze(id: Int, blocker: Int, now: Long) {
        if (phase != Phase.PLAY && phase != Phase.REQUESTING || id != epoch + 1) return
        if (blockedAt == Long.MAX_VALUE) observer.blocked(frame, blocker, now)
        phase = Phase.HALTED
        epoch = id
        stoppedAt = frame
        waitingFor = blocker
        deadline = minOf(deadline, now + RECOVERY_LIMIT)
        retryAt = NEVER
        nextTick = Long.MAX_VALUE
    }

    private fun resume(now: Long) {
        if (epoch > 0) {
            awaitingProgress = true
            observer.resumed(frame, epoch, now)
            recoveringThrough = captured
        }
        phase = Phase.PLAY
        if (epoch == 0) deadline = Long.MAX_VALUE
        nextTick = now
        clockLag = 0L
        blockedAt = Long.MAX_VALUE
        waitingFor = 0
        proof = null
        cpuLate = false
        requestAt = NEVER
        margins.reset(now, transition.revision)
    }

    private fun block(source: Int, now: Long) {
        if (blockedAt == Long.MAX_VALUE) {
            blockedAt = now
            deadline = minOf(deadline, now + RECOVERY_LIMIT)
            waitingFor = source
            observer.blocked(frame, source, now)
        }
        if (now - blockedAt >= GRACE) {
            phase = Phase.REQUESTING
            retryAt = NEVER
            nextTick = Long.MAX_VALUE
        }
    }

    private fun fetch(index: Int, now: Long): Boolean {
        if (inputs.complete(index)) return true
        val row = inputs[index]
        if (now >= requestAt) {
            requestAt = now + RETRY
            for (source in 1..players) {
                if (source == seat || row.contains(source)) continue
                if (row.missing and SilverInputs.bit(source) == 0) observer.missed(index, source, now)
                row.missing = row.missing or SilverInputs.bit(source)
                if (phase == Phase.PLAY) margins.request(source)
                send(message(SilverPacket.REQUEST, source, at = index))
                val through = if (phase == Phase.ALIGNING) target else minOf(captured, latest[source])
                for (other in index + 1..minOf(index + 7, through)) {
                    if (!inputs[other].contains(source)) {
                        if (phase == Phase.PLAY) margins.request(source)
                        send(message(SilverPacket.REQUEST, source, at = other))
                    }
                }
            }
        }
        return false
    }

    private fun open(now: Long): Boolean {
        val previous = transition.revision
        if (!transition.open(frame)) return false
        if (transition.revision != previous) {
            margins.reset(now, transition.revision)
            observer.changed(frame, delay, now)
        }
        return true
    }

    private fun execute(now: Long, catchingUp: Boolean) {
        val row = inputs[frame + 1]
        check(inputs.complete(row.frame))
        val appliedAt = clock?.invoke() ?: now
        core.advance(row.frame, row.commands)
        // A release alone cannot reset the timeout when everyone lacks the next input.
        if (!catchingUp) {
            deadline = Long.MAX_VALUE
            awaitingProgress = false
        }
        if (!catchingUp && row.frame > recoveringThrough) {
            val cost = (clock?.invoke() ?: now) - now
            margins.execution(row, cpuLate || cost >= SILVER_TICK_NS)
        }
        frame++
        observer.executed(frame, row.captured, appliedAt, catchingUp)
        if (frame % SilverPacket.PERIOD == 0) {
            voteFrame = frame
            pendingVote = fingerprint(SilverPacket.VOTE, 0)
            voteAt = NEVER
        }
        requestAt = NEVER
        open(now)
    }

    private fun align(now: Long) {
        if (!open(now)) return
        if (frame < target) {
            if (periodicGate()) return
            if (fetch(frame + 1, now)) execute(now, true)
            if (frame < target || !open(now)) return
        }
        if (pendingVote != null) return
        phase = Phase.READY
        proof = fingerprint(SilverPacket.READY, epoch)
        retryAt = NEVER
    }

    private fun pollRecovery(now: Long) {
        if (phase == Phase.ALIGNING) align(now)
        if (now < retryAt) return
        retryAt = now + RETRY
        when (phase) {
            Phase.STARTING, Phase.READY -> send(checkNotNull(proof))
            Phase.REQUESTING -> send(message(SilverPacket.PAUSE, waitingFor, epoch))
            Phase.HALTED -> send(message(SilverPacket.HALTED, id = epoch, at = stoppedAt))
            else -> Unit
        }
    }

    private fun periodicGate() = pendingVote != null && (frame + 1) % SilverPacket.PERIOD == 0

    private fun play(now: Long) {
        if (now < nextTick) return
        if (blockedAt == Long.MAX_VALUE) cpuLate = now - nextTick >= SILVER_TICK_NS / 2
        if (!open(now) || periodicGate()) {
            block(0, now)
            return
        }
        if (captured - frame < delay) {
            capture(now)
        } else {
            if (!fetch(frame + 1, now)) {
                val row = inputs[frame + 1]
                block((1..players).first { !row.contains(it) }, now)
                return
            }
            if (blockedAt != Long.MAX_VALUE && now - blockedAt >= 100_000_000L) {
                recoveringThrough = captured
                margins.reset(now, transition.revision)
            }
            // When there was no budget for a second frame, consume the surplus at normal speed.
            if (captured - frame == delay) {
                capture(now)
                if (phase == Phase.ENDED) return
            } else peerAhead = false
            execute(now, false)
            if (captured - frame > delay && inputs.complete(frame + 1) && open(now) &&
                !periodicGate() && core.canDrain()) execute(clock?.invoke() ?: now, false)
        }
        if (phase == Phase.ENDED) return
        if (blockedAt != Long.MAX_VALUE) {
            observer.resumed(frame, epoch, now)
            nextTick = now
            clockLag = 0L
            blockedAt = Long.MAX_VALUE
            waitingFor = 0
        }
        // The half-frame floor can leave a slow tick looking like permanent network latency to peers.
        val correction = when {
            cpuLate -> 0L
            peerAhead -> SILVER_TICK_NS / 16
            else -> minOf(clockLag, SILVER_TICK_NS / 16)
        }
        val scheduled = nextTick + SILVER_TICK_NS - correction
        nextTick = maxOf(scheduled, now + SILVER_TICK_NS / 2)
        clockLag = (clockLag - correction + (nextTick - scheduled)).coerceIn(0L, SILVER_TICK_NS)
    }

    fun pollWaitNs(now: Long): Long {
        if (nextTick == Long.MAX_VALUE) return MAX_POLL
        if (phase != Phase.PLAY || now < nextTick || blockedAt == Long.MAX_VALUE || waitingFor == 0 ||
            captured - frame < delay || inputs.complete(frame + 1)) {
            return (nextTick - now).coerceIn(MIN_POLL, MAX_POLL)
        }
        // A missing input wakes the inbox. The expired frame clock is no longer a useful timer.
        var wake = minOf(requestAt, blockedAt + GRACE, deadline)
        wake = minOf(wake, registerAt, margins.reportAt)
        wake = minOf(wake, transition.retryAt)
        if (pendingVote != null) wake = minOf(wake, voteAt)
        // Preserve the first old poll that could fire a retry. Incoming data still wakes us immediately.
        val wait = (wake - now).coerceIn(0L, MAX_POLL)
        return (wait + MIN_POLL - 1) / MIN_POLL * MIN_POLL
    }

    fun tick(now: Long) {
        if (!checkDeadline(now)) return
        if (now >= registerAt) {
            send(message(SilverPacket.REGISTER, at = 0))
            registerAt = now + if (phase == Phase.STARTING) 250_000_000L else 1_000_000_000L
        }
        transition.tick(now)
        if (phase == Phase.PLAY) play(now)
        if (phase == Phase.PLAY) margins.report(now, frame, send) else pollRecovery(now)
        if (phase != Phase.ENDED && now >= voteAt) pendingVote?.let {
            send(it)
            voteAt = now + RETRY
        }
    }

    private companion object {
        const val NEVER = Long.MIN_VALUE / 2
        const val MIN_POLL = 250_000L
        const val MAX_POLL = 5_000_000L
        const val RETRY = 50_000_000L
        const val GRACE = 250_000_000L
        const val RECOVERY_LIMIT = 10_000_000_000L
        const val BOOT_LIMIT = 90_000_000_000L
    }
}
