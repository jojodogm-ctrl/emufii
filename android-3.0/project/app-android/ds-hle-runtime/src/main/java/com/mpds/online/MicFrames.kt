package com.mpds.online

import java.nio.ByteBuffer

internal class MicFrames {
    companion object {
        const val RATE = 16_000
        const val BYTES = 267 * 2 // 16-bit mono at the DS frame rate (59.83 Hz).
        private const val STALE_NS = 100_000_000L
    }

    private val frames = Array(3) { ByteArray(BYTES) }
    private var head = 0
    private var count = 0
    private var filled = 0
    private var lastWrite = 0L

    @Synchronized fun offer(input: ByteBuffer, now: Long = System.nanoTime()) {
        if (now - lastWrite > STALE_NS) clear()
        lastWrite = now
        while (input.hasRemaining()) {
            if (count == frames.size) {
                head = (head + 1) % frames.size
                count--
            }
            val length = minOf(input.remaining(), BYTES - filled)
            input.get(frames[(head + count) % frames.size], filled, length)
            filled += length
            if (filled == BYTES) {
                count++
                filled = 0
            }
        }
    }

    @Synchronized fun take(now: Long = System.nanoTime()): ByteArray? {
        if (now - lastWrite > STALE_NS) clear()
        if (count == 0) return null
        val frame = frames[head].copyOf()
        head = (head + 1) % frames.size
        count--
        return frame
    }

    @Synchronized fun clear() {
        head = 0
        count = 0
        filled = 0
    }
}
