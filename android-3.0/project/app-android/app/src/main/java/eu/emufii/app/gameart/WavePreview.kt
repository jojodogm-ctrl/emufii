package eu.emufii.app.gameart

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

internal class WavePreview(val durationMs: Int, val peaks: FloatArray)

internal fun wavePreview(bytes: ByteArray): WavePreview? {
    if (bytes.size !in 44..2_000_000) return null
    val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    if (data.getInt(0) != 0x46464952 || data.getInt(8) != 0x45564157) return null
    var start = 12
    var rate = 0
    var channels = 0
    var bits = 0
    while (start <= bytes.size - 8) {
        val tag = data.getInt(start)
        val count = data.getInt(start + 4)
        start += 8
        if (count !in 0..bytes.size - start) return null
        when (tag) {
            0x20746d66 -> {
                if (count < 16 || data.getShort(start).toInt() != 1) return null
                channels = data.getShort(start + 2).toInt()
                rate = data.getInt(start + 4)
                bits = data.getShort(start + 14).toInt()
                if (channels !in 1..2 || rate !in 1..192000 || bits !in listOf(8, 16)) return null
            }
            0x61746164 -> {
                if (rate == 0) return null
                val stride = channels * (bits / 8)
                val frames = count / stride
                if (frames == 0 || count % stride != 0) return null
                val peaks = FloatArray(64)
                for (i in 0 until frames) {
                    val bar = i * peaks.size / frames
                    for (ch in 0 until channels) {
                        val pos = start + i * stride + ch * (bits / 8)
                        val amplitude = if (bits == 16) data.getShort(pos) / 32768f
                            else ((bytes[pos].toInt() and 255) - 128) / 128f
                        peaks[bar] = maxOf(peaks[bar], abs(amplitude))
                    }
                }
                return WavePreview((frames * 1000L / rate).toInt(), peaks)
            }
        }
        start += count + count % 2
    }
    return null
}
