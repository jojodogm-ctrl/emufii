package eu.emufii.app.artwork

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Some PSP menus carry the jingle in ICON1.PMF's ATRAC3plus track. */
internal object PspMenuMovie {
    private const val STREAM_TABLE = 0x82
    private const val SAMPLE_RATE = 44100
    private const val SAMPLES_PER_FRAME = 2048

    fun sound(movie: ByteArray): ByteArray? {
        if (movie.size !in STREAM_TABLE..4 * 1024 * 1024) return null
        val header = ByteBuffer.wrap(movie)
        if (header.getInt(0) != 0x50534d46) return null // PSMF
        val start = header.getInt(8)
        val size = header.getInt(12)
        val streams = header.getShort(STREAM_TABLE - 2).toInt() and 0xffff
        val tableEnd = STREAM_TABLE + streams * 16
        if (start !in tableEnd..movie.size || size !in 1..movie.size - start) return null

        val stream = (STREAM_TABLE until tableEnd step 16).firstOrNull {
            movie.u8(it) == 0xbd && movie.u8(it + 1) < 0x10 &&
                movie.u8(it + 14) in 1..2 && movie.u8(it + 15) == 2 // 44.1 kHz
        } ?: return null
        val audio = readPackets(movie, start, start + size, movie.u8(stream + 1)) ?: return null
        return toWave(audio, movie.u8(stream + 14))
    }

    /** A frame can straddle PES packets. Keep only the selected private stream's payload. */
    private fun readPackets(movie: ByteArray, start: Int, end: Int, stream: Int): ByteArray? {
        val audio = ByteArrayOutputStream()
        var pos = start
        while (pos <= end - 4) {
            if (movie.u8(pos) != 0 || movie.u8(pos + 1) != 0 || movie.u8(pos + 2) != 1) return null
            val id = movie.u8(pos + 3)
            if (id == 0xb9) break // program end
            if (id == 0xba) {
                if (pos > end - 14) return null
                pos += 14 + (movie.u8(pos + 13) and 7)
                if (pos > end) return null
                continue
            }
            if (pos > end - 6) return null
            val packetEnd = pos + 6 + movie.u16(pos + 4)
            if (packetEnd > end) return null
            if (id == 0xbd) {
                if (pos + 9 > packetEnd || movie.u8(pos + 6) and 0xc0 != 0x80) return null
                val substream = pos + 9 + movie.u8(pos + 8)
                if (substream + 4 > packetEnd) return null
                if (movie.u8(substream) == stream) {
                    audio.write(movie, substream + 4, packetEnd - substream - 4)
                }
            }
            pos = packetEnd
        }
        return audio.toByteArray()
    }

    private fun toWave(audio: ByteArray, channels: Int): ByteArray? {
        if (audio.size < 8) return null
        val format = audio.u16(2)
        val payload = ((format and 0x3ff) + 1) * 8
        val stride = 8 + payload
        if (audio.size % stride != 0) return null
        val dataSize = audio.size / stride * payload
        val wave = ByteBuffer.allocate(80 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        wave.put("RIFF".toByteArray(Charsets.US_ASCII)).putInt(wave.capacity() - 8)
        wave.put("WAVEfmt ".toByteArray(Charsets.US_ASCII)).putInt(52)
        wave.putShort(0xfffe.toShort()).putShort(channels.toShort())
        wave.putInt(SAMPLE_RATE).putInt(payload * SAMPLE_RATE / SAMPLES_PER_FRAME)
        wave.putShort(payload.toShort()).putShort(0).putShort(34)
        wave.putShort(SAMPLES_PER_FRAME.toShort()).putInt(if (channels == 1) 4 else 3)
        // WAVE extensible ATRAC3plus GUID E923AABF-CB58-4471-A119-FFFA01E4CE62.
        wave.putInt(0xe923aabf.toInt()).putShort(0xcb58.toShort()).putShort(0x4471)
        wave.put(byteArrayOf(0xa1.toByte(), 0x19, -1, -6, 1, -28, -50, 0x62))
        wave.putShort(1).put(audio[2]).put(audio[3]).putLong(0)
        wave.put("data".toByteArray(Charsets.US_ASCII)).putInt(dataSize)
        for (frame in audio.indices step stride) {
            if (audio.u16(frame) != 0x0fd0 || audio.u16(frame + 2) != format) return null
            wave.put(audio, frame + 8, payload)
        }
        return wave.array()
    }

    private fun ByteArray.u8(at: Int) = this[at].toInt() and 0xff
    private fun ByteArray.u16(at: Int) = (u8(at) shl 8) or u8(at + 1)
}
