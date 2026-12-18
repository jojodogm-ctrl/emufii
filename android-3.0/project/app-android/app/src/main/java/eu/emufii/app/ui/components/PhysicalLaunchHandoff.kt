package eu.emufii.app.ui.components

internal class PhysicalLaunchHandoff(private var inserted: Boolean = false) {
    private enum class Phase { ANIMATING, PREPARING, STARTING, ACCEPTED, DEPARTED, ENDED }
    private var phase = Phase.ANIMATING

    val preparing: Boolean get() = phase == Phase.PREPARING
    val departed: Boolean get() = phase == Phase.DEPARTED

    fun inserted(): Boolean {
        if (phase != Phase.ANIMATING || inserted) return false
        inserted = true
        return true
    }

    fun begin(isCurrent: Boolean): Boolean {
        if (phase != Phase.ANIMATING) return false
        if (!isCurrent) { cancel(); return false }
        phase = Phase.PREPARING
        return true
    }

    fun starting(): Boolean {
        if (phase != Phase.PREPARING) return false
        phase = Phase.STARTING
        return true
    }

    fun accepted(onMissingInsertion: () -> Unit = {}): Boolean {
        when (phase) {
            Phase.STARTING -> phase = Phase.ACCEPTED
            Phase.DEPARTED -> Unit
            else -> return false
        }
        if (!inserted) {
            inserted = true
            onMissingInsertion()
        }
        return true
    }

    fun pause(): Boolean = when (phase) {
        Phase.STARTING, Phase.ACCEPTED -> { phase = Phase.DEPARTED; false }
        Phase.DEPARTED, Phase.ENDED -> false
        else -> { cancel(); true }
    }

    fun resume(): Boolean {
        if (phase != Phase.DEPARTED) return false
        cancel()
        return true
    }

    fun expire(): Boolean {
        if (phase == Phase.DEPARTED || phase == Phase.ENDED) return false
        cancel()
        return true
    }

    fun cancel() { phase = Phase.ENDED }
}
