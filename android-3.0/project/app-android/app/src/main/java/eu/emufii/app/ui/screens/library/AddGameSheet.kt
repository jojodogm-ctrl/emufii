package eu.emufii.app.ui.screens.library

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.OverAll
import eu.emufii.app.ui.components.LocalDialogOpen
import eu.emufii.app.ui.components.drawFolderGlyph
import eu.emufii.app.ui.dual.DualOverlay
import eu.emufii.app.ui.dual.dualScreen
import eu.emufii.app.ui.nav.LocalNavLayer
import eu.emufii.app.ui.nav.NavLayer
import eu.emufii.app.ui.nav.NavPanelOf
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.rememberPopupClock
import kotlinx.coroutines.CancellationException

@Composable
internal fun AddGameSheet(
    games: List<Rom>, anchor: Rect?, importFile: suspend (Uri) -> Rom?,
    onRomm: () -> Unit, onDismiss: () -> Unit, onAdded: (Rom) -> Unit,
) {
    val open = LocalDialogOpen.current
    val dual = dualScreen()
    var choosing by rememberSaveable { mutableStateOf(false) }
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var error by rememberSaveable { mutableStateOf(0) }
    val imported by rememberUpdatedState(onAdded)
    val browse = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pending = uri.toString()
    }
    LaunchedEffect(pending) {
        val uri = pending ?: return@LaunchedEffect
        error = 0
        try {
            val rom = importFile(Uri.parse(uri))
            if (rom == null) error = R.string.library_file_unsupported else imported(rom)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            error = R.string.library_file_unreadable
        } finally {
            pending = null
        }
    }
    val back by rememberUpdatedState {
        if (open && pending == null) {
            error = 0
            if (choosing) choosing = false else onDismiss()
        }
    }
    NavLayer(onBack = { back() }) {
        val locals = currentCompositionLocalContext
        val home = LocalNavLayer.current
        val origin = remember(dual) { anchor }
        val sheet: @Composable () -> Unit = {
            val clock = rememberPopupClock(open)
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val width by animateDpAsState(if (choosing) GAME_CARD_WIDTH else APP_CARD_WIDTH,
                    if (rememberAnimationsEnabled()) tween(220) else snap(), label = "game-files-width")
                LibraryCardPlate(open, origin?.let { { it } }, { back() }, clock,
                    width = minOf(width, maxWidth * .84f),
                    scrimStrength = .50f, carousel = true) {
                    LibraryCardFaces(choosing, open && pending == null) { files, enabled ->
                        Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 3.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            AddGamesMark(24.dp)
                            Text(stringResource(if (files) R.string.library_game_files else R.string.library_add_games),
                                fontWeight = FontWeight.Bold, fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurface)
                        }
                        if (files) {
                            GameFileList(games, enabled, { browse.launch(arrayOf("*/*")) }, { pending = it.toString() })
                            if (pending != null) FileStatus(R.string.lib_scanning)
                            else if (error != 0) FileStatus(error, failed = true)
                        } else {
                            CardLine(stringResource(R.string.library_file), { drawFolderGlyph(it) },
                                { choosing = true }, enabled, preferred = true, sub = stringResource(R.string.library_add_hint), maxSubLines = 2)
                            CardLine(stringResource(R.string.romm_title), { drawFolderGlyph(it) },
                                onRomm, enabled, sub = stringResource(R.string.romm_hint), maxSubLines = 2)
                            PopupFooter("A" to stringResource(R.string.panel_hint_choose), "B" to stringResource(R.string.panel_hint_back))
                        }
                    }
                }
            }
        }
        OverAll {
            CompositionLocalProvider(locals) {
                if (dual) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { back() } })
                else sheet()
            }
        }
        if (dual) DualOverlay { NavPanelOf(home) { sheet() } }
    }
}

@Composable
private fun FileStatus(message: Int, failed: Boolean = false) {
    Text(stringResource(message), Modifier.padding(horizontal = 4.dp),
        color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
}
