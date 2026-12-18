package eu.emufii.app.dolphin

import eu.emufii.app.azahar.NetplayProgress

class DolphinAttempt internal constructor(
    private val openedAt: Long,
    private val startedElapsed: Long = openedAt,
) {
    private enum class Phase { Library, Menu, Opening, Form, Joining, Lobby, Stopped }

    private var phase = Phase.Library
    private var activityWindow = -1
    private var eventWindow = -1
    private var lastEvent = openedAt
    internal var result: NetplayProgress? = null
    internal val submitted get() = phase == Phase.Joining || phase == Phase.Lobby
    internal val stopped get() = phase == Phase.Stopped
    internal val menuOpen get() = phase == Phase.Menu
    internal val opening get() = phase == Phase.Opening
    internal val joining get() = phase == Phase.Joining

    internal fun event(eventTime: Long, id: Int, activity: String?): Boolean {
        if (eventTime < lastEvent || result != null || stopped || id < 0) return false
        lastEvent = eventTime
        eventWindow = id
        when (activity) {
            MAIN -> {
                if (phase == Phase.Library) activityWindow = id
                else if (id != activityWindow || (!menuOpen && !opening)) phase = Phase.Stopped
            }
            SETUP -> {
                if (joining && id == activityWindow) return true
                phase = if (opening || (phase == Phase.Form && id == activityWindow)) Phase.Form else Phase.Stopped
                activityWindow = id
            }
            LOBBY -> {
                phase = if (joining || (phase == Phase.Lobby && id == activityWindow)) Phase.Lobby else Phase.Stopped
                activityWindow = id
            }
            else -> if (activity != null && activity.startsWith(PREFIX) && activity.endsWith("Activity")) {
                phase = Phase.Stopped
            }
        }
        return true
    }

    internal fun matches(id: Int) = id >= 0 && id == eventWindow && result == null && !stopped

    internal fun inspect(nodes: List<Node>, now: Long, sameTunnel: Boolean = true) {
        if (!sameTunnel || now - startedElapsed !in 0L..60_000L || nodes.any { it.viewId in GAME_IDS } ||
            (submitted && nodes.any { it.viewId in LIBRARY_IDS })) phase = Phase.Stopped
    }

    internal fun atLibrary(nodes: List<Node>, windowId: Int): Boolean =
        phase == Phase.Library && matches(windowId) && (activityWindow == windowId || nodes.any { it.viewId in LIBRARY_IDS })

    internal fun overflow(clicked: Boolean): Boolean {
        if (phase != Phase.Library || !clicked) return false
        activityWindow = eventWindow
        phase = Phase.Menu
        return true
    }

    internal fun netplay(clicked: Boolean): Boolean {
        if (!menuOpen || !clicked) return false
        phase = Phase.Opening
        return true
    }

    internal val formOpen get() = phase == Phase.Form
    internal fun canEditForm() = formOpen && activityWindow == eventWindow

    internal fun submit(clicked: Boolean) {
        if (canEditForm() && clicked) phase = Phase.Joining
    }

    internal fun canUseLobby() = phase == Phase.Lobby && activityWindow == eventWindow

    private companion object {
        const val PREFIX = "org.dolphinemu.dolphinemu."
        const val MAIN = PREFIX + "ui.main.MainActivity"
        const val SETUP = PREFIX + "features.netplay.ui.NetplaySetupActivity"
        const val LOBBY = PREFIX + "features.netplay.ui.NetplayActivity"
        val LIBRARY_IDS = setOf("coordinator_main", "appbar_main", "toolbar_main", "tabs_platforms", "pager_platforms")
        val GAME_IDS = setOf("frame_emulation_fragment", "layout_emulation", "surface_emulation", "surface_input_overlay")
    }
}
