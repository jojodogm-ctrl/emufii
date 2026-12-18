package eu.emufii.app.ui.screens.library

import kotlin.math.abs
import kotlin.math.exp

/** The cases reach their TextureView one frame after the row is measured. */
internal class ShelfRowLead(private val animated: Boolean) {
    var shift = 0f
        private set
    var velocity = 0f
        private set
    var stale = false
        private set
    private var lastStep = 0f
    private var lastFinger = Float.NaN
    private var ahead = 0f
    private var releaseBias = 0f

    fun update(step: Float, touched: Boolean, finger: Float, dt: Float, frameSeconds: Float): Boolean {
        val previousShift = shift
        val hadFinger = !lastFinger.isNaN()
        val fingerStep = finger - lastFinger
        lastFinger = finger
        if (step.isNaN()) {
            shift = 0f
            velocity = 0f
            stale = false
            lastStep = 0f
            ahead = 0f
            releaseBias = 0f
            return previousShift != 0f
        }

        if (ahead * step > 0f && abs(step) <= abs(ahead)) {
            stale = false
            lastStep = step
            ahead -= step
            shift -= step
            return true
        }

        val speed = if (step == 0f) 0f else (step - ahead) / dt
        val decay = exp(-dt / TRACK_TAU)
        val previousVelocity = if (touched && !hadFinger && finger.isFinite()) previousShift / frameSeconds else velocity
        val nextVelocity = previousVelocity + (speed - previousVelocity) * (1f - decay)
        val bias = if (!touched && step == 0f) previousShift else releaseBias
        val remainingBias = if (animated && abs(bias) >= 0.05f) bias * decay else 0f
        val dragging = animated && touched
        val lead = when {
            !animated -> 0f
            dragging -> nextVelocity * frameSeconds
            else -> speed * frameSeconds + remainingBias
        }
        val recoils = hadFinger && (finger.isNaN() || fingerStep * lastStep >= 0f) &&
            (step + lead - previousShift) * lastStep < 0f
        if (animated && !stale && ahead == 0f && abs(lastStep) > 2f && (step == 0f || recoils)) {
            // The last touch can reach us before layout, or just part of it can. Count its travel once.
            val missing = fingerStep - step
            if (touched && fingerStep * lastStep > 0f && missing * lastStep > 0f) {
                ahead = missing.coerceIn(-abs(lastStep), abs(lastStep))
                shift += ahead
                lastStep = 0f
            } else {
                stale = true
            }
            return true
        }

        stale = false
        lastStep = step
        if (step != 0f || !touched) ahead = 0f
        velocity = nextVelocity
        if (dragging) {
            shift = lead + ahead
            releaseBias = (velocity - speed) * frameSeconds
            return abs(velocity) > 4f || abs(shift - previousShift) > 0.01f
        }
        releaseBias = remainingBias
        shift = lead
        return releaseBias != 0f || abs(shift - previousShift) > 0.01f
    }

    private companion object {
        const val TRACK_TAU = 0.05f
    }
}

internal class ShelfTextureMotion {
    private var row = 0.0
    private var submitted = 0.0
    private var visible = 0.0

    fun advance(step: Float, leadChange: Float) {
        if (step.isFinite()) row += step + leadChange else reset()
    }

    fun submit() { submitted = row }
    fun latch() { visible = submitted }
    fun offset(limit: Int) = (row - visible).toFloat().coerceIn(-limit.toFloat(), limit.toFloat())

    fun reset() {
        row = 0.0
        submitted = 0.0
        visible = 0.0
    }
}
