package eu.emufii.dsnemul

import android.net.Uri
import java.util.concurrent.atomic.AtomicBoolean

/** A fresh authenticated admission. Never construct this from invitation query parameters. */
class NemulRoundRequest(
    val romUri: Uri,
    val expectedRomSha256: String,
    val roomCode: String,
    val nativeSeat: Int,
    val players: Int,
    val inputDelay: Int,
    val relayAddress: String,
    val relayPort: Int,
    sessionId: ByteArray,
    capability: ByteArray,
    val playerName: String,
    val protocol: String,
    val runtimeVersion: String,
) {
    internal val sessionId = sessionId.copyOf()
    internal val capability = capability.copyOf()
    private val consumed = AtomicBoolean(false)
    internal fun consume(): Boolean = consumed.compareAndSet(false, true)

    internal fun valid(): Boolean =
        romUri.scheme in setOf("content", "file") &&
        expectedRomSha256.matches(Regex("[0-9a-f]{64}")) &&
        protocol == WIRE_PROTOCOL && runtimeVersion == RUNTIME_VERSION &&
        roomCode.matches(Regex("[A-F0-9]{15}")) &&
        players in 2..4 && nativeSeat in 1..players && inputDelay == 4 &&
        relayPort in 1..65535 && numericIpv4(relayAddress) &&
        sessionId.size == 16 && (0..7).any { sessionId[it] != 0.toByte() } &&
        capability.size == 32 && capability.any { it != 0.toByte() } &&
        playerName.isNotBlank() && playerName.length <= 10 &&
        playerName.all { it.code in 32..126 }

    internal fun destroySecrets() { capability.fill(0); sessionId.fill(0) }

    companion object {
        const val WIRE_PROTOCOL = "emufii-silver-udp-v2.2"
        const val RUNTIME_VERSION = "android-nemul-16e8287b2e4908e9"
        const val ENGINE_REVISION = "6f17f8a1d54b1bef80ab62e3e472f9527b52803b"
        const val ENGINE_SHA256 = "16e8287b2e4908e99f7dbb673a483cf391a07097687427baffe3f81e51a2e9cc"

        internal fun numericIpv4(value: String): Boolean {
            val parts = value.split('.')
            return parts.size == 4 && parts.all {
                it.matches(Regex("0|[1-9][0-9]{0,2}")) && (it.toIntOrNull() ?: -1) in 0..255
            } && value != "0.0.0.0" && value != "255.255.255.255"
        }
    }
}
