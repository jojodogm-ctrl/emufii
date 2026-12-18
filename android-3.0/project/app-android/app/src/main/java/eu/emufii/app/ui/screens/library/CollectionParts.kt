package eu.emufii.app.ui.screens.library

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import eu.emufii.app.R
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.Ease
import eu.emufii.app.ui.beat
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme
import eu.emufii.app.ui.theme.TileShape
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.plate

/** What a collection hands back to the screen. Index `games.size` is the add tile closing every collection. */
@Stable
internal class CollectionActions(
    val activate: (Int) -> Unit,
    val menu: (Rom) -> Unit,
    val menuAction: (Rom, TileAction) -> Unit,
    val dismissMenu: () -> Unit,
    val join: (Rom) -> Unit,
)

@Composable
internal fun AddTile(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    titleRoom: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val mark by animateFloatAsState(if (selected) 1f else 0f, beat(460, Ease.Pop), label = "add-mark")
    val sink by animateFloatAsState(if (pressed) 1f else 0f, beat(120), label = "add-press")
    val label = stringResource(R.string.library_add_games)
    Column(modifier = modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .graphicsLayer {
                    val s = (1f + (GRID_GROW - 1f) * mark) * (1f - 0.04f * sink)
                    scaleX = s
                    scaleY = s
                }
                .plate(
                    TileShape,
                    LocalEmufiiDarkTheme.current,
                    LocalEmufiiOledTheme.current,
                    lift = 0.dp,
                    fill = if (selected) accentUi().copy(alpha = 0.10f) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f)
                )
                .clip(TileShape)
                .semantics { contentDescription = label }
                .focusProperties { canFocus = false }
                .tap(interactionSource = interaction, indication = null, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            AddGamesMark(34.dp, if (selected) accentUi() else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (titleRoom) {
            Spacer(Modifier.height(8.dp))
            TileTitle(label)
        }
    }
}

@Composable
internal fun GameTile(
    rom: Rom,
    selected: Boolean,
    tileMenuFor: Rom?,
    actions: CollectionActions,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    RomTile(
        rom = rom,
        onClick = onTap,
        onLongClick = onLongPress,
        selected = selected,
        padHeld = false,
        menuOpen = tileMenuFor?.libraryKey == rom.libraryKey,
        onChangeIcon = { actions.menuAction(rom, TileAction.ICON) },
        onRename = { actions.menuAction(rom, TileAction.RENAME) },
        onHide = { actions.menuAction(rom, TileAction.HIDE) },
        onDismissMenu = actions.dismissMenu,
        onJoin = { actions.dismissMenu(); actions.join(rom) },
        titleDrop = TILE_TITLE_DROP,
        showTitle = true,
        modifier = modifier
    )
}

internal const val GRID_GROW = 1.07f
