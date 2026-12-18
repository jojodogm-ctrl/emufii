package eu.emufii.dsnemul

internal class SilverAudio {
    private val samples = ShortArray(8192)
    private var start = 0
    private var size = 0

    @Synchronized fun offer(source: ShortArray, pairs: Int) {
        require(pairs in 0..minOf(source.size, samples.size) / 2)
        val count = pairs * 2
        val overflow = (size + count - samples.size).coerceAtLeast(0)
        start = (start + overflow) % samples.size
        size -= overflow
        val end = (start + size) % samples.size
        val first = minOf(count, samples.size - end)
        source.copyInto(samples, end, 0, first)
        source.copyInto(samples, 0, first, count)
        size += count
    }

    @Synchronized fun canDrain() = size < 3276

    @Synchronized fun read(): ByteArray {
        val count = minOf(size, 2048)
        val bytes = ByteArray(count * 2)
        for (i in 0 until count) {
            val value = samples[(start + i) % samples.size].toInt()
            bytes[2 * i] = value.toByte()
            bytes[2 * i + 1] = (value shr 8).toByte()
        }
        start = (start + count) % samples.size
        size -= count
        return bytes
    }
}
