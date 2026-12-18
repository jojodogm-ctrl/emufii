package eu.emufii.app.ui.screens.library

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sign
import kotlin.math.sqrt

internal class ShelfTurn {
    var yaw = 0f
        private set
    var pitch = 0f
        private set
    private var yawVelocity = 0f
    private var pitchVelocity = 0f
    private var homing = false
    val facesFront get() = !homing && yaw == 0f && pitch == 0f

    fun handBack(key: String, row: ShelfTurn?): CaseHand {
        row?.take(yaw, pitch)
        return CaseHand(key, yaw, pitch)
    }

    fun take(yaw: Float, pitch: Float) {
        this.yaw = yaw
        this.pitch = pitch
        yawVelocity = 0f
        pitchVelocity = 0f
        homing = false
    }

    fun faceFront() {
        homing = true
    }

    fun step(dt: Float, selected: Boolean, animated: Boolean, x: Float, y: Float): Boolean {
        if (x != 0f || y != 0f) {
            val angle = yaw + x * SPIN_SPEED * dt
            take(
                (angle + PI.toFloat()).mod((2 * PI).toFloat()) - PI.toFloat(),
                (pitch + y * SPIN_SPEED * dt).coerceIn(-MAX_PITCH, MAX_PITCH),
            )
            return true
        }
        if (homing) {
            if (animated) {
                val k = HOME_STIFFNESS
                yawVelocity += (-k * yaw - 2f * sqrt(k) * yawVelocity) * dt
                pitchVelocity += (-k * pitch - 2f * sqrt(k) * pitchVelocity) * dt
                yaw += yawVelocity * dt
                pitch += pitchVelocity * dt
                if (abs(yaw) > 0.001f || abs(yawVelocity) > 0.001f || abs(pitch) > 0.001f) return true
            }
            take(0f, 0f)
            return true
        }
        val rest = if (selected && abs(yaw) > PI.toFloat() / 2) PI.toFloat() * sign(yaw) else 0f
        if (yaw == rest && pitch == 0f) return false
        val keep = if (animated) exp(-dt / SPIN_RETURN_TAU) else 0f
        yaw = rest + (yaw - rest) * keep
        pitch *= keep
        if (abs(yaw - rest) < 0.001f) yaw = rest
        if (abs(pitch) < 0.001f) pitch = 0f
        return true
    }
}

private const val HOME_STIFFNESS = 22f
private const val SPIN_SPEED = 3.5f
private const val MAX_PITCH = 0.9f
private const val SPIN_RETURN_TAU = 0.16f
