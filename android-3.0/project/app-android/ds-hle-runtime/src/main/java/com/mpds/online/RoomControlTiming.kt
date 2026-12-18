package com.mpds.online

/** Diagnostic only, never changes a packet: times WM control round trips.
 * A control request is `[code<128][id u64 LE]...`, its reply `[128][id u64 LE]...` (WmSdkNet.h).
 * Guest side: request sent -> reply delivered (what the native 5 s "external control timeout" measures).
 * Host side: request received by the broker -> reply emitted (broker turnaround).
 * Logs any call >= [slowMs] at once (code, ms, context), and a summary at most every [summaryMs]. */
internal class RoomControlTiming(
    private val side: String,
    private val slowMs: Long = 1000,
    private val summaryMs: Long = 10_000,
    private val now: () -> Long = System::nanoTime,
    private val log: (String) -> Unit = { runCatching { android.util.Log.i("Emufii-room-timing", it) } },
) {
    private val pending = LinkedHashMap<Long, Pair<Int, Long>>()
    private var count = 0
    private var slow = 0
    private var maxMs = 0L
    private var maxCode = -1
    private var windowStart = now()

    @Synchronized fun request(payload: ByteArray) {
        val code = code(payload) ?: return
        if (code >= REPLY) return
        if (pending.size >= MAX_PENDING) pending.remove(pending.keys.first())
        pending[id(payload)] = code to now()
    }

    /** [context] is evaluated only for a slow call: keep it cheap anyway. */
    @Synchronized fun reply(payload: ByteArray, context: () -> String = { "" }) {
        if (code(payload) != REPLY) return
        val (code, sentAt) = pending.remove(id(payload)) ?: return
        val ms = (now() - sentAt) / 1_000_000
        count++
        if (ms > maxMs) { maxMs = ms; maxCode = code }
        if (ms >= slowMs) { slow++; log("$side slow control code=0x%02X ms=$ms %s".format(code, context())) }
        val elapsed = (now() - windowStart) / 1_000_000
        if (elapsed >= summaryMs) {
            log("$side control n=$count slow=$slow max=${maxMs}ms code=0x%02X pending=${pending.size} window=${elapsed}ms".format(maxCode))
            count = 0; slow = 0; maxMs = 0; maxCode = -1; windowStart = now()
        }
    }

    @Synchronized fun pendingCount(): Int = pending.size

    private fun code(payload: ByteArray): Int? = if (payload.size < 9) null else payload[0].toInt() and 255
    private fun id(payload: ByteArray): Long {
        var value = 0L
        for (i in 0 until 8) value = value or ((payload[1 + i].toLong() and 255) shl (8 * i))
        return value
    }

    companion object {
        const val REPLY = 128
        private const val MAX_PENDING = 64
    }
}
