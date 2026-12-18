package eu.emufii.dsnemul

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.math.BigInteger
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

internal class SilverWire(
    capability: ByteArray,
    sessionId: ByteArray,
    private val seat: Int,
    private val players: Int,
) {
    init { require(players in 2..4 && seat in 1..players) }

    private val uploads = LongArray(40)
    private val downloads = LongArray(40)
    @Synchronized fun uploaded() = uploads.copyOf()
    @Synchronized fun downloaded() = downloads.copyOf()

    private val session = sessionId.copyOf()
    private val outgoing = derive(capability, session, "c2s")
    private val incoming = derive(capability, session, "s2c")
    private var sent = 0L
    private var received = 0L
    private var replayBits = BigInteger.ZERO
    private var destroyed = false

    // The admission is single-use. Counters are never reset with the same capability.
    @Synchronized fun encode(payload: ByteArray): ByteArray {
        require(!destroyed && SilverPacket.accepts(payload, seat, players) && sent < Long.MAX_VALUE)
        uploads[payload[2].toInt()] += payload.size.toLong()
        val header = header(0, ++sent)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(outgoing, "AES"),
            GCMParameterSpec(128, nonce(header)))
        cipher.updateAAD(header)
        return header + cipher.doFinal(payload)
    }

    @Synchronized fun decode(packet: ByteArray): ByteArray? {
        if (destroyed || packet.size !in (HEADER + 16 + SilverPacket.HEADER)..MAX_DATAGRAM) return null
        val header = packet.copyOfRange(0, HEADER)
        if (!header.copyOfRange(0, 4).contentEquals(MAGIC) || header[4] != 2.toByte() ||
            header[5] != 1.toByte() || header[6].toInt() != seat || header[7] != 0.toByte() ||
            !header.copyOfRange(8, 24).contentEquals(session)) return null
        val counter = ByteBuffer.wrap(header, 24, 8).order(ByteOrder.BIG_ENDIAN).long
        if (counter <= 0 || counter <= received &&
            (received - counter >= 128 || replayBits.testBit((received - counter).toInt()))) return null
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(incoming, "AES"),
                GCMParameterSpec(128, nonce(header)))
            cipher.updateAAD(header)
            val result = cipher.doFinal(packet, HEADER, packet.size - HEADER)
            if (counter > received) {
                val distance = counter - received
                replayBits = if (distance >= 128) BigInteger.ONE else
                    replayBits.shiftLeft(distance.toInt()).or(BigInteger.ONE).and(REPLAY_MASK)
                received = counter
            } else replayBits = replayBits.setBit((received - counter).toInt())
            val sender = result[1].toInt()
            val type = result[2].toInt()
            if (sender == seat || !SilverPacket.accepts(result, sender, players)) return null
            if (sender != 0 && type != SilverPacket.INPUT &&
                (type != SilverPacket.REQUEST || result[3].toInt() != seat)) return null
            downloads[type] += result.size.toLong()
            result
        } catch (_: Exception) { null }
    }

    @Synchronized fun destroy() { destroyed = true; outgoing.fill(0); incoming.fill(0); session.fill(0) }

    private fun header(direction: Int, counter: Long) = ByteBuffer.allocate(HEADER)
        .order(ByteOrder.BIG_ENDIAN).put(MAGIC).put(2).put(direction.toByte())
        .put(seat.toByte()).put(0).put(session).putLong(counter).array()

    companion object {
        const val HEADER = 32
        const val MAX_DATAGRAM = HEADER + 16 + SilverPacket.MAX_BYTES
        private val MAGIC = byteArrayOf(69, 68, 83, 87) // EDSW
        private val REPLAY_MASK = BigInteger.ONE.shiftLeft(128).subtract(BigInteger.ONE)
        internal fun derive(capability: ByteArray, session: ByteArray, direction: String): ByteArray {
            require(capability.size == 32 && session.size == 16 && direction in setOf("c2s", "s2c"))
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(session, "HmacSHA256"))
            val prk = mac.doFinal(capability)
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            val result = mac.doFinal("emufii-ds-silver-v2/$direction".toByteArray(Charsets.UTF_8) + byteArrayOf(1))
            prk.fill(0)
            return result
        }
        private fun nonce(header: ByteArray) = ByteArray(4) + header.copyOfRange(24, 32)
    }
}
