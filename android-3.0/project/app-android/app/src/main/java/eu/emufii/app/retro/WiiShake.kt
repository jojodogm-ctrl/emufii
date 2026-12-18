package eu.emufii.app.retro

internal class WiiShake {
    private var startedAt: Long? = null
    private var wasPressed = false
    val active: Boolean get() = startedAt != null

    fun sample(pressed: Boolean, now: Long): Int {
        if (pressed && !wasPressed) startedAt = now
        wasPressed = pressed
        val start = startedAt ?: return 0
        val elapsed = (now - start).coerceAtLeast(0)
        if (!pressed && elapsed >= 240) {
            startedAt = null
            return 0
        }
        // KPAD shake detection needs consecutive changing acceleration samples.
        return when ((elapsed % 128 / 16).toInt()) {
            1, 3 -> 150
            2 -> 300
            5, 7 -> -150
            6 -> -300
            else -> 0
        }
    }

    fun reset() {
        startedAt = null
        wasPressed = false
    }
}
