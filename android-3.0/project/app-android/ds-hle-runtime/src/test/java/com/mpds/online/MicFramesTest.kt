package com.mpds.online

import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MicFramesTest {
    private fun frame(value: Int) = ByteArray(MicFrames.BYTES) { value.toByte() }

    @Test fun assemblesShortReadsWithoutReplayingInput() {
        val frames = MicFrames()
        val samples = ByteArray(MicFrames.BYTES) { it.toByte() }
        frames.offer(ByteBuffer.wrap(samples, 0, 100), 0)
        assertNull(frames.take(1))
        frames.offer(ByteBuffer.wrap(samples, 100, samples.size - 100), 2)
        assertArrayEquals(samples, frames.take(3))
        assertNull(frames.take(4))
    }

    @Test fun dropsOldestFramesWhenRenderingStalls() {
        val frames = MicFrames()
        frames.offer(ByteBuffer.wrap(frame(1) + frame(2) + frame(3) + frame(4)), 0)
        for (i in 2..4) assertArrayEquals(frame(i), frames.take(1))
        assertNull(frames.take(2))
    }

    @Test fun partialReadSurvivesConsumptionOfPreviousFrame() {
        val frames = MicFrames()
        frames.offer(ByteBuffer.wrap(frame(1) + byteArrayOf(2, 2)), 0)
        assertArrayEquals(frame(1), frames.take(1))
        frames.offer(ByteBuffer.wrap(frame(2), 2, MicFrames.BYTES - 2), 2)
        assertArrayEquals(frame(2), frames.take(3))
    }

    @Test fun discardsStaleAndStoppedAudioIncludingPartialSamples() {
        val frames = MicFrames()
        frames.offer(ByteBuffer.wrap(frame(1) + byteArrayOf(2, 2)), 0)
        assertNull(frames.take(101_000_000))
        frames.offer(ByteBuffer.wrap(frame(3) + byteArrayOf(4, 4)), 102_000_000)
        frames.clear()
        assertNull(frames.take(103_000_000))
        frames.offer(ByteBuffer.wrap(frame(5)), 104_000_000)
        assertArrayEquals(frame(5), frames.take(105_000_000))
    }
}
