package eu.emufii.app.library

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.withContext

internal object EmulatorLaunchGuard {
    private class Guard(val allowed: () -> Boolean, val starting: () -> Boolean, val target: (String?) -> Boolean, val displayId: Int?, val launched: () -> Unit)
    private val current = ThreadLocal<Guard?>()

    suspend fun <T> during(
        allowed: () -> Boolean,
        starting: () -> Boolean = { true },
        target: (String?) -> Boolean = { true },
        displayId: Int? = null,
        launched: () -> Unit = {},
        launch: suspend () -> T,
    ): T = withContext(current.asContextElement(Guard(allowed, starting, target, displayId, launched))) { launch() }

    fun displayId(): Int? = current.get()?.displayId

    fun check() {
        if (current.get()?.allowed?.invoke() == false) throw CancellationException("Launch cancelled")
    }

    fun start(packageName: String? = null, launch: () -> Unit) {
        check()
        if (current.get()?.target?.invoke(packageName) == false) throw CancellationException("Launch cancelled")
        if (current.get()?.starting?.invoke() == false) throw CancellationException("Launch cancelled")
        launch()
        current.get()?.launched?.invoke()
    }
}
