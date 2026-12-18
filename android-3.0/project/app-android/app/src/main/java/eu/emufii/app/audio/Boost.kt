package eu.emufii.app.audio

import android.media.audiofx.LoudnessEnhancer
import kotlin.math.log10
import kotlin.math.roundToInt

/**
 * A player's volume cannot go past 1: the part of a level above it goes to a LoudnessEnhancer on the player's
 * session, so a quiet track is raised to the same loudness as the rest instead of stopping short.
 */
internal class Boost(session: Int) {
    private val enhancer = runCatching { LoudnessEnhancer(session) }.getOrNull()
    private var applied = -1

    /** The volume to give the player for [level]; anything above 1 is made up by the enhancer. */
    fun volume(level: Float): Float {
        val extra = if (level > 1f) (2000 * log10(level.toDouble())).roundToInt().coerceAtMost(MAX_MB) else 0
        val effect = enhancer
        if (effect != null && extra != applied) {
            runCatching {
                effect.setTargetGain(extra)
                effect.enabled = extra > 0
            }
            applied = extra
        }
        return level.coerceIn(0f, 1f)
    }

    fun release() {
        runCatching { enhancer?.release() }
    }

    private companion object {
        // 18 dB, the most the measurement ever asks for.
        const val MAX_MB = 1800
    }
}
