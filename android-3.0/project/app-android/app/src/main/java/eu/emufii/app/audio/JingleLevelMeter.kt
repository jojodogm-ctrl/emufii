package eu.emufii.app.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tan

/** K-weighted integrated loudness of interleaved PCM, with BS.1770's overlapping blocks and two gates. */
internal class JingleLevelMeter(sampleRate: Int, private val channels: Int) {
    init {
        require(sampleRate >= 8000 && channels in 1..8)
    }

    private val shelf = Biquad.shelf(sampleRate, channels)
    private val highPass = Biquad.highPass(sampleRate, channels)
    private val framesPerSlice = (sampleRate * 0.1).roundToInt()
    private val recentSlices = DoubleArray(4)
    private val blockEnergies = mutableListOf<Double>()
    private var channel = 0
    private var sliceFrames = 0
    private var sliceEnergy = 0.0
    private var completedSlices = 0
    private var peak = 0.0

    fun addSample(value: Double) {
        val sample = if (value.isFinite()) value else 0.0
        peak = maxOf(peak, abs(sample))
        val weighted = highPass.process(channel, shelf.process(channel, sample))
        sliceEnergy += channelWeights[channel] * weighted * weighted
        channel++
        if (channel < channels) return
        channel = 0
        if (++sliceFrames < framesPerSlice) return
        recentSlices[completedSlices % recentSlices.size] = sliceEnergy
        completedSlices++
        if (completedSlices >= recentSlices.size) {
            blockEnergies += recentSlices.sum() / (framesPerSlice * recentSlices.size)
        }
        sliceEnergy = 0.0
        sliceFrames = 0
    }

    // Android PCM channel order for standard mono, stereo, quad, 5.0, 5.1 and 7.1 layouts.
    private val channelWeights = when (channels) {
        4 -> doubleArrayOf(1.0, 1.0, 1.41, 1.41)
        5 -> doubleArrayOf(1.0, 1.0, 1.0, 1.41, 1.41)
        6, 8 -> DoubleArray(channels) {
            when (it) {
                0, 1, 2 -> 1.0
                3 -> 0.0
                else -> 1.41
            }
        }
        else -> DoubleArray(channels) { 1.0 }
    }

    fun gain(): Float {
        if (peak == 0.0) return 1f
        val crestLimit = PEAK_CEILING / peak
        val energy = if (blockEnergies.isEmpty()) {
            // Short cartridge sounds can finish before the first 400 ms block.
            val frames = completedSlices * framesPerSlice + sliceFrames
            if (frames == 0) return 1f
            (recentSlices.sum() + sliceEnergy) / frames
        } else {
            val audible = blockEnergies.filter { it >= ABSOLUTE_GATE }
            if (audible.isEmpty()) return minOf(1.0, crestLimit).toFloat()
            val relativeGate = audible.average() * 0.1
            audible.filter { it >= relativeGate }.average()
        }
        val correction = if (energy >= ABSOLUTE_GATE) sqrt(TARGET_ENERGY / energy) else 1.0
        return minOf(correction, crestLimit, 4.0).toFloat()
    }

    private companion object {
        // L = -0.691 + 10 log10(energy). Aim for -16 LUFS, the albums' level too, with 1 dB of sample-peak headroom.
        val TARGET_ENERGY = 10.0.pow((-16.0 + 0.691) / 10.0)
        val ABSOLUTE_GATE = 10.0.pow((-70.0 + 0.691) / 10.0)
        val PEAK_CEILING = 10.0.pow(-1.0 / 20.0)
    }

    private class Biquad(
        channels: Int, val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double,
    ) {
        private val z1 = DoubleArray(channels)
        private val z2 = DoubleArray(channels)

        fun process(ch: Int, sample: Double): Double {
            val y = b0 * sample + z1[ch]
            z1[ch] = b1 * sample - a1 * y + z2[ch]
            z2[ch] = b2 * sample - a2 * y
            return y
        }

        companion object {
            // BS.1770 K-weighting, with the two analogue sections mapped to the decoded sample rate.
            fun shelf(rate: Int, channels: Int): Biquad {
                val k = tan(PI * 1681.97445 / rate)
                val damping = k / 0.70717524
                val k2 = k * k
                val scale = 1.0 + damping + k2
                val high = 10.0.pow(3.99984385 / 20.0)
                val middle = high.pow(0.49966677)
                return Biquad(channels, (high + middle * damping + k2) / scale, 2 * (k2 - high) / scale,
                    (high - middle * damping + k2) / scale, 2 * (k2 - 1) / scale, (1 - damping + k2) / scale)
            }

            fun highPass(rate: Int, channels: Int): Biquad {
                val k = tan(PI * 38.13547 / rate)
                val damping = k / 0.50032704
                val k2 = k * k
                val scale = 1.0 + damping + k2
                return Biquad(channels, 1.0, -2.0, 1.0, 2 * (k2 - 1) / scale, (1 - damping + k2) / scale)
            }
        }
    }
}
