package eu.emufii.app.ui.components

internal class PreparedPhysicalLaunch(
    private val isCurrent: () -> Boolean,
    private val playSound: () -> Unit,
    private val transfer: (onBlackReady: () -> Unit, onCancelled: () -> Unit) -> Boolean,
    private val release: () -> Unit,
) {
    private enum class State { PREPARED, TRANSFERRED, CANCELLED }
    private var state = State.PREPARED
    private var inserted = false
    private var blackReady = false
    private var onCancelled: (() -> Unit)? = null

    fun inserted(): Boolean {
        if (state != State.PREPARED || inserted) return false
        if (!isCurrent()) { cancel(); return false }
        inserted = true
        playSound()
        return true
    }

    fun start(onBlackReady: () -> Unit, onCancelled: () -> Unit): Boolean {
        if (state != State.PREPARED) return false
        if (!inserted || !isCurrent()) { cancel(); return false }
        state = State.TRANSFERRED
        this.onCancelled = onCancelled
        val accepted = transfer({
            if (state == State.TRANSFERRED && !blackReady) {
                if (isCurrent()) {
                    blackReady = true
                    onBlackReady()
                } else cancel()
            }
        }, ::cancel)
        if (!accepted) cancel()
        return accepted
    }

    fun cancel() {
        if (state == State.CANCELLED) return
        state = State.CANCELLED
        val callback = onCancelled
        onCancelled = null
        release()
        callback?.invoke()
    }
}
