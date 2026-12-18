package com.mpds.online

import kotlin.math.abs

internal class MpdsRetryTimeout {
    var milliseconds = 750.0
        private set
    private var lastChallenge = Double.NEGATIVE_INFINITY
    private var smoothed = 0.0
    private var variation = 0.0

    fun observe(issued: Double, received: Double) {
        if (issued <= lastChallenge) return
        val roundTrip = (received - issued).coerceAtLeast(1.0)
        if (lastChallenge.isFinite()) {
            variation += (abs(roundTrip - smoothed) - variation) / 4
            smoothed += (roundTrip - smoothed) / 8
        } else {
            smoothed = roundTrip
            variation = roundTrip / 2
        }
        lastChallenge = issued
        milliseconds = (smoothed + maxOf(50.0, 4 * variation)).coerceIn(250.0, 1500.0)
    }
}
