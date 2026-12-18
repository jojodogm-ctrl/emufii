package eu.emufii.app.ui.screens.library

internal class FirstShelfPrints {
    private var shown: MutableSet<String>? = null
    private var onFirstPrint: (() -> Unit)? = null

    fun enterLibrary(alreadySeen: Boolean, onFirstPrint: () -> Unit) {
        if (alreadySeen || shown != null) return
        shown = mutableSetOf()
        this.onFirstPrint = onFirstPrint
    }

    fun pending(key: String) = shown?.contains(key) == false

    fun finish(key: String) {
        if (shown?.add(key) != true) return
        onFirstPrint?.invoke()
        onFirstPrint = null
    }
}

internal class ShelfPrintFace(val motion: ShelfPrintMotion) {
    var missing = true
        private set
    var revealing = false
        private set
    val usesInk get() = missing || revealing
    fun moving(visible: Boolean) = revealing || missing && visible

    fun bind(available: Boolean, animated: Boolean, firstPrint: Boolean) {
        revealing = available && animated && !motion.finished &&
            (revealing || missing && (firstPrint || motion.waitedForCover))
        missing = !available
    }

    fun frame(now: Long): Float {
        if (missing) {
            motion.waitFrame(now)
            return 0f
        }
        if (!revealing) return 1f
        val phase = motion.frame(now)
        if (motion.finished) revealing = false
        return phase
    }
}

internal class ShelfPrintMotion {
    private var lastWait = -1L
    private var waited = 0L
    private var lastFrame = -1L
    private var elapsed = 0L
    var phase = 0f
        private set
    val finished get() = elapsed == DURATION_NS
    val waitedForCover get() = waited >= 400_000_000L
    val sweep get() = (waited % SWEEP_NS).toFloat() / SWEEP_NS

    fun waitFrame(now: Long) {
        if (now <= lastWait) return
        if (lastWait >= 0L) waited += now - lastWait
        lastWait = now
    }

    fun frame(now: Long): Float {
        if (finished || now <= lastFrame) return phase
        if (lastFrame >= 0L) elapsed = (elapsed + now - lastFrame).coerceAtMost(DURATION_NS)
        lastFrame = now
        val t = elapsed.toFloat() / DURATION_NS
        phase = t * t * (3f - 2f * t)
        return phase
    }

    fun pause() {
        lastWait = -1L
        lastFrame = -1L
    }

    private companion object {
        const val SWEEP_NS = 1_800_000_000L
        const val DURATION_NS = 960_000_000L
    }
}
