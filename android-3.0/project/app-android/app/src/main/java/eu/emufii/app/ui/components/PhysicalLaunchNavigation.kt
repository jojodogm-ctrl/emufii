package eu.emufii.app.ui.components

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/** A particular visit to a destination, not just its screen type. */
internal class PhysicalLaunchDestination(private val current: () -> Boolean) {
    val isCurrent: Boolean get() = current()
}

/**
 * Invalidates launch callbacks synchronously in the navigation setter. AnimatedContent
 * may keep an old screen composed; neither recomposition nor onDispose is a safe boundary.
 */
internal class PhysicalLaunchNavigationState<T>(initial: T) : MutableState<T> {
    private val destination = mutableStateOf(initial)
    private var previous: T? by mutableStateOf(null)
    var revision by mutableLongStateOf(0)
        private set

    override var value: T
        get() = destination.value
        set(next) {
            if (next != destination.value) {
                previous = destination.value
                revision++
                destination.value = next
            }
        }

    fun visitFrom(from: T, to: T): Long? = revision.takeIf { previous == from && value == to }

    fun ticketFor(expected: T): PhysicalLaunchDestination {
        val visit = revision
        return PhysicalLaunchDestination { revision == visit && value == expected }
    }

    override fun component1(): T = value
    override fun component2(): (T) -> Unit = { value = it }
}

// No implicit authorization when a launch UI is composed outside the app's route host.
internal val LocalPhysicalLaunchDestination = staticCompositionLocalOf<PhysicalLaunchDestination?> { null }
