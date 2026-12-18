package eu.emufii.app.handoff

import eu.emufii.app.library.Console

internal interface LaunchMaskTicket {
    val displayId: Int
    suspend fun awaitVisible(): Boolean
    fun starting(packageName: String): Boolean
    fun launched() {}
    fun close()
}

internal object LaunchMaskBridge {
    var controller: LaunchMaskController? = null
    private val displays = LaunchDisplayOwners()

    fun registerDisplay(displayId: Int): () -> Unit = displays.register(displayId)
    fun participatingDisplays(targetDisplayId: Int): Set<Int> = displays.snapshot(targetDisplayId)

    fun prepare(packageName: String, console: Console, displayId: Int, romUri: String, onCancel: () -> Unit): LaunchMaskTicket? =
        controller?.prepare(packageName, console, displayId, romUri, onCancel)
}
