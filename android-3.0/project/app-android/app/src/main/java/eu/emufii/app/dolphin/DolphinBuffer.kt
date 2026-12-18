package eu.emufii.app.dolphin

import eu.emufii.app.azahar.NetplayPlan
import eu.emufii.app.library.Console
import eu.emufii.app.netplay.NetplayNames
import eu.emufii.app.session.ROOM_QUIET_MS
import eu.emufii.app.session.RoomTiming
import eu.emufii.app.wg.WgState

internal class DolphinReading(
    private val members: Set<String>,
    private val tunnel: Long,
    private val timing: RoomTiming,
    private val sampledAt: Long,
    private val pulseClock: Long,
) {
    fun matches(players: Set<String>, attempt: Long?, current: RoomTiming?): Boolean =
        members.size in 2..8 && members == players && tunnel == attempt && timing == current &&
            timing.observation?.paths?.size == members.size - 1

    private fun fresh(now: Long): Boolean {
        val last = timing.observation?.oldestReply ?: return false
        val age = pulseClock - last
        // The socket measures intervals with nanoTime. elapsedRealtime also counts time spent suspended.
        return age in 0L until ROOM_QUIET_MS && now - sampledAt in 0L until (ROOM_QUIET_MS - age)
    }

    fun accepts(
        displayed: DolphinReading, players: Set<String>, attempt: Long?, current: RoomTiming?,
        console: Console?, value: Int, now: Long,
    ): Boolean {
        if (!matches(players, attempt, current) || !fresh(now) || !displayed.fresh(now)) return false
        if (displayed.tunnel != tunnel || displayed.members != members ||
            displayed.timing.observation?.paths != timing.observation?.paths) return false
        val options = timing.dolphinBuffers(console) ?: return false
        return options == displayed.timing.dolphinBuffers(console) && options.accepts(value)
    }
}

internal data class DolphinBuffers(val recommended: Int, val quicker: Int, val smoother: Int, val pollsPerSecond: Int) {
    fun accepts(value: Int) = value == recommended || value == quicker || value == smoother
    fun estimateMs(value: Int) = (1000 * value + pollsPerSecond / 2) / pollsPerSecond
}

internal fun RoomTiming.dolphinBuffers(console: Console?): DolphinBuffers? {
    if (probes < 12 || unstable || routedMs < 1) return null
    val (spacing, rate) = when (console) {
        Console.GAMECUBE -> 15 to 120
        Console.WII -> 10 to 200
        else -> return null
    }
    fun reads(ms: Int) = (ms + spacing - 1) / spacing
    val variable = if (lost > 0 || spikeMs != null) routedMs else jitterRouteMs
    val reserve = if (variable > 0) reads(variable) + 3 else 0
    val target = maxOf(reads(routedMs), reserve).coerceIn(3, 24)
    // Cover half the estimated round trip at the same polling rate shown to the host.
    val minimum = (routedMs * rate + 1999) / 2000
    return DolphinBuffers(target, maxOf(3, minimum, target - 3), minOf(24, target + 4), rate)
}

internal fun NetplayPlan.canSetBuffer(pkg: String, tunnel: WgState, submitted: Boolean, attempt: Long?) =
    submitted && role == NetplayPlan.Role.Host && dolphinBuffer in 3..24 &&
        attempt != null && dolphinTunnel == attempt &&
        DolphinTarget.owns(pkg) && targetPackage == pkg && tunnel is WgState.Online &&
        ip == tunnel.ip && roomName == NetplayNames.roomName(tunnel.code)

internal fun bufferField(nodes: List<Node>, labels: List<String>): Node? {
    val label = nodes.singleOrNull { node ->
        !node.isField && labels.any { it.isNotBlank() && it.equals(node.text.trim(), ignoreCase = true) }
    } ?: return null
    return nodes.singleOrNull { it.isField && it.bounds.contains(label.bounds) && it.text.toIntOrNull() in 0..99 }
}
