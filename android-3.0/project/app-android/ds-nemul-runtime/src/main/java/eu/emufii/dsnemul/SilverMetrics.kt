package eu.emufii.dsnemul

import android.os.Process
import android.util.Log

internal class SilverWait {
    private var since = -1L
    private var waited = 0L
    var blocks = 0
        private set
    var releases = 0
        private set
    var epoch = 0
        private set

    fun block(at: Long) {
        if (since >= 0L) return
        since = at
        blocks++
    }

    fun release(id: Int) {
        if (since < 0L) return
        epoch = id
        releases++
    }

    // RUN can arrive repeatedly while every console is missing the next command.
    fun progress(applied: Long, catchingUp: Boolean): Long {
        if (catchingUp || since < 0L) return 0
        val duration = applied - since
        waited += duration
        since = -1L
        return duration
    }

    fun total(now: Long) = waited + if (since < 0L) 0 else now - since
}

internal class SilverFrameCosts {
    var coreNs = 0L
        private set
    var callerNs = 0L
        private set
    var overBudget = 0
        private set
    var excessNs = 0L
        private set

    fun record(wall: Long, caller: Long) {
        coreNs += wall
        callerNs += caller
        if (wall > SILVER_TICK_NS) {
            overBudget++
            excessNs += wall - SILVER_TICK_NS
        }
    }
}

internal class SilverMetrics(private val seat: Int) : SilverObserver {
    val costs = SilverFrameCosts()
    private val processStart = Process.getElapsedCpuTime()
    private var pollNs = 0L
    private val delays = IntArray(10_001)
    private var count = 0
    private var start = 0L
    private val waits = SilverWait()
    private var missing = 0
    private var repeats = 0
    private var caughtUp = 0
    private var changes = 0

    fun polled(elapsed: Long) { pollNs += elapsed }

    override fun executed(frame: Int, captured: Long, applied: Long, catchingUp: Boolean) {
        if (count == 0) start = captured
        delays[((applied - captured) / 1_000_000).coerceIn(0, 10_000).toInt()]++
        count++
        if (catchingUp) caughtUp++
        val duration = waits.progress(applied, catchingUp) / 1_000_000
        if (duration >= 250) Log.i(TAG, "seat=$seat frame=$frame epoch=${waits.epoch} resumedMs=$duration")
    }

    override fun missed(frame: Int, source: Int, at: Long) { missing++ }
    override fun repeated(frame: Int, source: Int) { repeats++ }

    override fun changed(frame: Int, delay: Int, at: Long) {
        changes++
        Log.i(TAG, "seat=$seat frame=$frame delay=$delay change=$changes")
    }

    override fun blocked(frame: Int, source: Int, at: Long) = waits.block(at)
    override fun resumed(frame: Int, epoch: Int, at: Long) = waits.release(epoch)

    private fun percentile(p: Int): Int {
        var remaining = (count.toLong() * p + 99) / 100
        for (i in delays.indices) {
            remaining -= delays[i]
            if (remaining <= 0) return i
        }
        return delays.lastIndex
    }

    private fun bytes(sizes: LongArray) = sizes.indices.filter { sizes[it] > 0 }
        .joinToString(",") { "$it=${sizes[it]}" }

    fun report(round: SilverRound, proxy: SilverUdpProxy, now: Long) {
        val elapsed = if (count == 0) 0 else (now - start) / 1_000_000
        val total = waits.total(now)
        Log.i(TAG, "seat=$seat frame=${round.frame} phase=${round.phase} end=${round.reason} at=${round.problemFrame} " +
            "delay=${round.delay} changes=$changes p50ms=${percentile(50)} p95ms=${percentile(95)} ms=$elapsed " +
            "blocks=${waits.blocks} releases=${waits.releases} waitMs=${total / 1_000_000} epoch=${round.epoch} catchup=$caughtUp " +
            "missing=$missing repeats=$repeats refused=${proxy.refused()} failures=${proxy.failures()} " +
            "coreUs=${costs.coreNs / 1000} callerUs=${costs.callerNs / 1000} processMs=${Process.getElapsedCpuTime() - processStart} " +
            "overBudget=${costs.overBudget} excessUs=${costs.excessNs / 1000} pollUs=${pollNs / 1000} " +
            "out=${bytes(proxy.uploaded())} in=${bytes(proxy.downloaded())}")
    }

    private companion object { const val TAG = "SilverMetrics" }
}
