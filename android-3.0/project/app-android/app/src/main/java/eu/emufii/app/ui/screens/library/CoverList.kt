package eu.emufii.app.ui.screens.library

import eu.emufii.app.ui.components.scrollFade

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import eu.emufii.app.R
import eu.emufii.app.artwork.COVER_REQUEST_PX
import eu.emufii.app.artwork.rememberTileArt
import eu.emufii.app.compat.LocalCompatDb
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.components.CompatBadge
import eu.emufii.app.ui.components.TileMenu
import eu.emufii.app.ui.components.tilePlate
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.nav.rememberListNavOwner
import eu.emufii.app.ui.riseIn
import eu.emufii.app.ui.sky.SkyTone
import eu.emufii.app.ui.sky.color
import eu.emufii.app.ui.tapOrHold
import eu.emufii.app.ui.theme.ArtworkShape
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme
import eu.emufii.app.ui.theme.PanelShape
import eu.emufii.app.ui.theme.plate
import kotlinx.coroutines.launch

/** One game per row, for long libraries read by title. */
@Composable
internal fun CoverList(
    games: List<Rom>,
    selected: Int,
    onSelect: (Int) -> Unit,
    state: LazyListState,
    actions: CollectionActions,
    tileMenuFor: Rom?,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val count = games.size + 1
    val owner = rememberListNavOwner(
        state = state,
        count = count,
        selected = selected,
        onSelect = onSelect,
        onActivate = { actions.activate(selected) },
        margin = 32.dp,
    )
    RingFollowsScroll(owner) { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
    LazyColumn(
        state = state,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxSize()
            .scrollFade(state)
            .navTarget(owner = owner, preferred = true, shape = PanelShape, ringWidth = 3.dp)
    ) {
        items(
            count = count,
            key = { i -> games.getOrNull(i)?.libraryKey ?: "library:add" },
            contentType = { i -> if (i < games.size) "game" else "add" }
        ) { i ->
            val rom = games.getOrNull(i)
            val on = i == selected
            GameRow(
                rom = rom,
                selected = on,
                onClick = { if (on) actions.activate(i) else onSelect(i) },
                onLongClick = { onSelect(i); rom?.let(actions.menu) },
                actions = actions,
                menuOpen = rom != null && tileMenuFor?.libraryKey == rom.libraryKey,
                modifier = Modifier.widthIn(max = ROW_MAX).riseIn(i).animateItem(fadeInSpec = null, fadeOutSpec = null)
            )
        }
    }
}

@Composable
private fun GameRow(
    rom: Rom?,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    actions: CollectionActions,
    menuOpen: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val interaction = remember { MutableInteractionSource() }
    val accent = SkyTone.Teal.color()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .plate(
                shape = PanelShape,
                dark = LocalEmufiiDarkTheme.current,
                oled = LocalEmufiiOledTheme.current,
                lift = 0.dp
            )
            // Scaling a full-width row would push its neighbours.
            .then(if (selected) Modifier.background(accent.copy(alpha = 0.10f), PanelShape) else Modifier)
            .focusProperties { canFocus = false }
            .tapOrHold(interactionSource = interaction, indication = null, onClick = onClick, onLongClick = onLongClick)
            .padding(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(ArtworkShape)
                .background(tilePlate()),
            contentAlignment = Alignment.Center
        ) {
            if (rom == null) {
                AddGamesMark(29.dp, MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val art by rememberTileArt(rom)
                if (art.model != null) {
                    AsyncImage(
                        model = ImageRequest.Builder(context).data(art.model).size(COVER_REQUEST_PX).build(),
                        contentDescription = null,
                        contentScale = if (art.fitsWhole) ContentScale.Fit else ContentScale.Crop,
                        filterQuality = if (art.isPixelArt) FilterQuality.None else FilterQuality.High,
                        modifier = Modifier.fillMaxSize(),
                        placeholder = ColorPainter(Color.Transparent),
                        error = ColorPainter(Color.Transparent)
                    )
                } else {
                    PlaceholderArtwork(rom.artworkTitle)
                }
                // A Popup takes the bounds of whatever contains it.
                TileMenu(
                    expanded = menuOpen,
                    title = rom.displayName,
                    changeIconLabel = stringResource(R.string.tile_menu_icon),
                    renameLabel = stringResource(R.string.tile_menu_rename),
                    hideLabel = stringResource(R.string.tile_menu_hide),
                    accent = rom.accentArgb?.let { Color(it) },
                    onChangeIcon = { actions.menuAction(rom, TileAction.ICON) },
                    onRename = { actions.menuAction(rom, TileAction.RENAME) },
                    onHide = { actions.menuAction(rom, TileAction.HIDE) },
                    onDismiss = actions.dismissMenu,
                    onJoin = { actions.dismissMenu(); actions.join(rom) }
                )
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                rom?.displayName ?: stringResource(R.string.library_add_games),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                rom?.console?.label ?: stringResource(R.string.library_add_hint),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (rom != null && rememberIsNew(rom)) NewPill(Modifier.padding(end = 4.dp))
        if (rom != null) {
            LocalCompatDb.current.coverRating(rom)?.let { rating ->
                CompatBadge(rating = rating, modifier = Modifier.padding(end = 4.dp))
            }
        }
    }
}

private val ROW_MAX = 760.dp
