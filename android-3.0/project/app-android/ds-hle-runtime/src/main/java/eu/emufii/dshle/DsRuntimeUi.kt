package eu.emufii.dshle

import android.view.View
import eu.emufii.video.VideoSettings
import android.widget.FrameLayout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class DsRuntimePlayer(val seat: Int, val name: String, val connected: Boolean = true)
data class DsCartridgeSave(val name: String, val modified: Long, val bytes: Long)

enum class DsMicState { Off, Starting, Active, Denied, Unavailable }

data class DsRuntimeUiState(
    val title: String = "Nintendo DS",
    val roomCode: String = "",
    val playerName: String = "",
    val host: Boolean = false,
    val players: List<DsRuntimePlayer> = emptyList(),
    val expectedPlayers: Int = 2,
    val lobbyVisible: Boolean = true,
    val preparing: Boolean = false,
    val awaitingFrame: Boolean = false,
    val message: String = "",
    val actionEnabled: Boolean = false,
    val choosingSave: Boolean = false,
    val performance: String = "",
    val notice: String? = null,
    val dualScreen: Boolean = false,
    val menuOpen: Boolean = false,
    val microphone: DsMicState = DsMicState.Off,
    val playerSeat: Int? = null,
    val saves: List<DsCartridgeSave> = emptyList(),
)

sealed interface DsRuntimeAction {
    data object Main : DsRuntimeAction
    data object Menu : DsRuntimeAction
    data object Microphone : DsRuntimeAction
    data object SavedGames : DsRuntimeAction
    data class ExportSave(val name: String, val destination: android.net.Uri) : DsRuntimeAction
    data object ChooseSave : DsRuntimeAction
    data object SkipSave : DsRuntimeAction
    data object ReturnToRoom : DsRuntimeAction
}

class DsRuntimeControls(
    val surface: View,
    val state: StateFlow<DsRuntimeUiState>,
    val touchDisplay: Boolean = false,
    val action: (DsRuntimeAction) -> Unit,
    val button: (Int, Boolean) -> Unit,
    val navigationKey: (android.view.KeyEvent) -> Boolean = { false },
    val navigationMotion: (android.view.MotionEvent) -> Boolean = { false },
    val navigationBack: () -> Unit = {},
    val stylus: (Int, Int, Boolean) -> Unit = { _, _, _ -> },
    val video: VideoSettings = VideoSettings(),
) {
    internal val panelWindow = MutableStateFlow<FrameLayout?>(null)
    val lobbyPanel = panelWindow.asStateFlow()

    internal fun onTouchDisplay(view: View) = DsRuntimeControls(view, state, true, action, button,
        navigationKey, navigationMotion, navigationBack, stylus, video)
}

internal class DsRuntimeUiStore {
    private val mutable = MutableStateFlow(DsRuntimeUiState())
    val state: StateFlow<DsRuntimeUiState> = mutable.asStateFlow()
    fun update(change: (DsRuntimeUiState) -> DsRuntimeUiState) = mutable.update(change)
    var lobbyVisible: Boolean
        get() = mutable.value.lobbyVisible
        set(value) = update { it.copy(lobbyVisible = value, awaitingFrame = !value) }
    var message: String
        get() = mutable.value.message
        set(value) = update { it.copy(message = value, preparing = false) }
    fun preparing(message: String) = update { it.copy(message = message, preparing = true) }
    var actionEnabled: Boolean
        get() = mutable.value.actionEnabled
        set(value) = update { it.copy(actionEnabled = value) }
    var performance: String
        get() = mutable.value.performance
        set(value) = update { it.copy(performance = value) }
}
