package eu.emufii.app.handoff

import eu.emufii.app.library.Console
import kotlinx.coroutines.CancellationException

internal data class LaunchServiceState(val enabled: Boolean, private val connected: Boolean) {
    val ready = enabled && connected

    fun shouldPrompt(normalLaunchChosen: Boolean): Boolean = !enabled && !normalLaunchChosen
}

internal interface LaunchMaskTicket {
    val displayId: Int
    suspend fun awaitVisible(): Boolean
    fun starting(packageName: String): Boolean
    fun launched() {}
    fun close()
}

internal suspend fun visibleLaunchMask(prepare: () -> LaunchMaskTicket?): LaunchMaskTicket? {
    var ticket: LaunchMaskTicket? = null
    try {
        ticket = prepare() ?: return null
        if (ticket.awaitVisible()) return ticket
    } catch (cancelled: CancellationException) {
        ticket?.close()
        throw cancelled
    } catch (_: Exception) {
        // The emulator can still start without the overlay.
    }
    ticket?.close()
    return null
}

internal object LaunchMaskBridge {
    @Volatile
    var controller: LaunchMaskController? = null
    private val displays = LaunchDisplayOwners()

    fun registerDisplay(displayId: Int): () -> Unit = displays.register(displayId)
    fun participatingDisplays(targetDisplayId: Int): Set<Int> = displays.snapshot(targetDisplayId)

    suspend fun prepare(packageName: String, console: Console, displayId: Int, onCancel: () -> Unit): LaunchMaskTicket? =
        visibleLaunchMask { controller?.prepare(packageName, console, displayId, onCancel) }
}
