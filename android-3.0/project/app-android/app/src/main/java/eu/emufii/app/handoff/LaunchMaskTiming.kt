package eu.emufii.app.handoff

internal data class LaunchMaskFrame(val alpha: Float, val finished: Boolean = false, val cancelLaunch: Boolean = false)

internal class LaunchMaskCommitGate(private val token: Long, displayIds: Set<Int>) {
    private val expected = displayIds.toSet()
    private val committed = mutableSetOf<Int>()
    private var closed = false

    fun committed(sessionToken: Long, displayId: Int): Boolean {
        if (sessionToken != token || closed || displayId !in expected) return false
        committed += displayId
        return expected.isNotEmpty() && committed.containsAll(expected)
    }

    fun close() { closed = true }
}

internal class LaunchMaskTiming(
    private val token: Long,
    private val preparedAt: Long,
    private val fadeMillis: Long = FADE_MILLIS,
) {
    private var startedAt: Long? = null
    private var dispatchedAt: Long? = null
    private var closed = false

    fun starting(sessionToken: Long, now: Long): Boolean {
        if (sessionToken != token || closed || startedAt != null || now - preparedAt >= PREPARE_TIMEOUT_MILLIS) return false
        startedAt = now
        return true
    }

    fun launched(sessionToken: Long, now: Long): Boolean {
        val started = startedAt ?: return false
        if (sessionToken != token || closed || dispatchedAt != null || now - started >= WATCHDOG_MILLIS) return false
        dispatchedAt = now
        return true
    }

    fun frame(sessionToken: Long, now: Long, joining: Boolean = false): LaunchMaskFrame? {
        if (sessionToken != token || closed) return null
        val started = startedAt
        val expired = if (started == null) now - preparedAt >= PREPARE_TIMEOUT_MILLIS else now - started >= WATCHDOG_MILLIS
        if (expired) {
            closed = true
            return LaunchMaskFrame(0f, finished = true, cancelLaunch = dispatchedAt == null)
        }
        if (joining && dispatchedAt != null) dispatchedAt = now
        val dispatched = dispatchedAt ?: return LaunchMaskFrame(1f)
        val elapsed = now - dispatched - SETTLE_MILLIS
        if (elapsed < 0) return LaunchMaskFrame(1f)
        if (fadeMillis <= 0 || elapsed >= fadeMillis) {
            closed = true
            return LaunchMaskFrame(0f, finished = true)
        }
        val progress = (elapsed.toFloat() / fadeMillis).coerceIn(0f, 1f)
        return LaunchMaskFrame(1f - progress * progress * (3f - 2f * progress))
    }

    fun close() { closed = true }

    companion object {
        const val PREPARE_TIMEOUT_MILLIS = 30_000L
        const val WATCHDOG_MILLIS = 8_000L
        const val SETTLE_MILLIS = 250L
        const val FADE_MILLIS = 360L
    }
}
