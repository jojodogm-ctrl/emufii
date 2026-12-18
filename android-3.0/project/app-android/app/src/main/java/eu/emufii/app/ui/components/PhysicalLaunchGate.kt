package eu.emufii.app.ui.components

import java.util.concurrent.atomic.AtomicBoolean

internal class PhysicalLaunchGate {
    private val pending = AtomicBoolean(true)

    fun finish(isCurrentDestination: () -> Boolean = { true }): Boolean {
        if (!isCurrentDestination()) {
            cancel()
            return false
        }
        return pending.compareAndSet(true, false)
    }

    fun cancel() { pending.set(false) }
}
