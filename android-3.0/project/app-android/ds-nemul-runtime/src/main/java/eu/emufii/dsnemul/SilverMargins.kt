package eu.emufii.dsnemul

import kotlin.math.roundToInt

// The DS schedules a video frame every 560190 system cycles and one stereo sample every 1024.
internal const val SILVER_TICK_NS = 560_190_000_000_000L / 33_513_982
internal const val SILVER_AUDIO_RATE = 33_513_982 / 1024

internal class SilverMargins(private val seat: Int, private val players: Int) {
    private class Path {
        val bins = IntArray(SilverPacket.BINS)
        var samples = 0
        var late = 0
        var missing = 0
        var retries = 0
        var slow = 0

        fun reset() {
            bins.fill(0)
            samples = 0
            late = 0
            missing = 0
            retries = 0
            slow = 0
        }
    }

    private val paths = Array(players + 1) { Path() }
    private var ordinal = 0
    private var next = Long.MAX_VALUE
    val reportAt get() = next
    private var revision = 0

    fun reset(now: Long, change: Int) {
        paths.forEach { it.reset() }
        next = now + INTERVAL
        revision = change
    }

    fun request(source: Int) {
        paths[source].retries++
    }

    fun execution(row: SilverInputs.Row, lateCpu: Boolean) {
        if (row.revision != revision) return
        for (source in 1..players) {
            if (source == seat) continue
            val path = paths[source]
            if (lateCpu) {
                path.slow++
                continue
            }
            if (path.samples >= 64) continue
            val slack = row.due - row.arrivals[source - 1]
            val index = (slack * 2.0 / SILVER_TICK_NS).roundToInt() + 8
            path.bins[index.coerceIn(path.bins.indices)]++
            path.samples++
            if (slack < 0) path.late++
            if (row.missing and SilverInputs.bit(source) != 0) path.missing++
        }
    }

    fun report(now: Long, frame: Int, send: (ByteArray) -> Unit) {
        if (now < next) return
        ordinal++
        for (source in 1..players) {
            if (source == seat) continue
            val path = paths[source]
            val data = SilverPacket.message(seat, SilverPacket.MARGINS, source, revision, frame,
                SilverPacket.MAX_BYTES - SilverPacket.HEADER)
            data.putInt(ordinal)
            data.put(path.late.toByte()).put(path.missing.toByte())
                .put(path.retries.coerceAtMost(64).toByte()).put(path.slow.coerceAtMost(64).toByte())
            for (count in path.bins) data.put(count.toByte())
            send(data.array())
            path.reset()
        }
        next = now + INTERVAL
    }

    private companion object {
        const val INTERVAL = 500_000_000L
    }
}
