package eu.emufii.app.ui.screens.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.kyant.backdrop.Backdrop
import eu.emufii.app.R
import eu.emufii.app.library.GameFolder
import eu.emufii.app.library.PlayLog
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.controlRing
import eu.emufii.app.ui.glass
import eu.emufii.app.ui.nav.NavKey
import eu.emufii.app.ui.nav.NavLayer
import eu.emufii.app.ui.nav.NavShortcut
import eu.emufii.app.ui.tapOrHold
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme

/** What the page's tiles do: a pile opens in the home row, a game plays, and held or on Y it shows its card. */
internal class PageActions(
    val pile: (PileId) -> Unit,
    val play: (Rom) -> Unit,
    val card: (Rom) -> Unit,
    val close: () -> Unit,
)

/**
 * The player's page, risen over the home row: its blocks line by line, each drawn the way its own look says. The
 * cursor lands on [landOn], the pile the row was showing, else on the first tile.
 */
@Composable
internal fun PageSheet(
    open: Boolean,
    page: HomePage,
    ui: LibraryUiState,
    backdrop: Backdrop,
    landOn: PileId?,
    actions: PageActions,
    padding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        open,
        modifier.fillMaxSize().zIndex(4f),
        enter = slideInVertically(tween(SHEET_IN_MS)) { it / 4 } + fadeIn(tween(SHEET_IN_MS)),
        exit = slideOutVertically(tween(SHEET_OUT_MS)) { it / 4 } + fadeOut(tween(SHEET_OUT_MS)),
    ) {
        NavLayer(onBack = actions.close) {
            val shape = RoundedCornerShape(SHEET_CORNER)
            val under = remember { mutableStateOf<Rom?>(null) }
            NavShortcut(NavKey.Y) { under.value?.let(actions.card) }
            val pad = LocalInputModeManager.current.inputMode == InputMode.Keyboard
            // As tall as its blocks, standing on the screen's foot: a short page leaves the game's art over it.
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                Column(Modifier.fillMaxWidth().glass(backdrop, shape, LocalEmufiiDarkTheme.current, lift = 10.dp).clip(shape)) {
                    PageHandle(actions.close)
                    val lines = remember(page) { page.lines() }
                    CompositionLocalProvider(LocalPageCursor provides under) {
                        LazyColumn(
                            Modifier.fillMaxWidth().weight(1f, fill = false),
                            contentPadding = PaddingValues(start = SHEET_PAD, end = SHEET_PAD, bottom = if (pad) 0.dp else SHEET_PAD),
                            verticalArrangement = Arrangement.spacedBy(LINE_GAP),
                        ) {
                            items(lines, key = { line -> line.first().id }) { line ->
                                Row(horizontalArrangement = Arrangement.spacedBy(LINE_GAP)) {
                                    for (block in line) {
                                        Box(Modifier.weight(block.span.coerceIn(1, HomePage.COLUMNS).toFloat())) {
                                            PageBlockFace(block, ui, landOn, actions)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (pad) PageKeys(game = under.value != null)
                }
            }
        }
    }
}

/** The game under the cursor, for Y: a pile has none. */
private val LocalPageCursor = compositionLocalOf<MutableState<Rom?>?> { null }

@Composable
private fun Modifier.underCursor(rom: Rom?): Modifier {
    val under = LocalPageCursor.current ?: return this
    return onFocusChanged { if (it.hasFocus) under.value = rom }
}

@Composable
private fun PageKeys(game: Boolean) {
    Row(
        Modifier.fillMaxWidth().height(KEYS_ROOM),
        horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KeyCap("A", stringResource(if (game) R.string.library_play else R.string.pad_hint_confirm))
        if (game) KeyCap("Y", stringResource(R.string.library_hint_multi))
        KeyCap("B", stringResource(R.string.pad_hint_back))
    }
}

/** The sheet's head: back up to the games, for a finger as for the pad coming up off the first line. */
@Composable
private fun PageHandle(onClose: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val shape = RoundedCornerShape(50)
    Box(Modifier.fillMaxWidth().height(HANDLE_ROOM), contentAlignment = Alignment.Center) {
        Row(
            Modifier
                .controlRing(shape, ringMax = RING)
                .underCursor(null)
                .clip(shape)
                .tapOrHold(remember { MutableInteractionSource() }, null, onLongClick = onClose, onClick = onClose)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Canvas(Modifier.size(12.dp, 7.dp)) {
                val w = 1.8.dp.toPx()
                drawLine(ink, Offset(0f, size.height), Offset(size.width / 2f, 0f), w, StrokeCap.Round)
                drawLine(ink, Offset(size.width / 2f, 0f), Offset(size.width, size.height), w, StrokeCap.Round)
            }
            Text(stringResource(R.string.library_tab_all), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = ink, maxLines = 1)
        }
    }
}

@Composable
private fun PageBlockFace(block: PageBlock, ui: LibraryUiState, landOn: PileId?, actions: PageActions) {
    when (block) {
        is PageBlock.Piles -> {
            val named = block.piles
            val piles = if (named.isEmpty()) ui.piles else named.mapNotNull { id -> ui.piles.firstOrNull { it.id == id } }
            val first = piles.firstOrNull()?.id
            BlockPlate(block.look) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(PILE_GAP * block.look.size), verticalAlignment = Alignment.Bottom) {
                    items(piles, key = { it.id.token }) { pile ->
                        PileTile(pile, ui.folders, block.look, preferred = pile.id == (landOn ?: first)) { actions.pile(pile.id) }
                    }
                }
            }
        }
        is PageBlock.Shelf -> {
            val held = ui.rows[block.source].orEmpty()
            val games = remember(held, block.recent) {
                if (block.recent) homeRow(held, held.size, PlayLog::lastAt) else held
            }
            BlockPlate(block.look) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (block.look.names) BlockTitle(
                        if (block.recent) stringResource(R.string.page_block_recent, pileName(block.source, ui.folders))
                        else pileName(block.source, ui.folders),
                        games.size,
                    )
                    GameRow(games, block.look, actions)
                }
            }
        }
        is PageBlock.Game -> ui.shown.pinned(block.game)?.let { rom ->
            BlockPlate(block.look) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CaseTile(rom, CASE * block.look.size, actions)
                    if (block.look.names) TileName(rom.displayName, caseWidth(rom, CASE * block.look.size) + 24.dp)
                }
            }
        }
    }
}

/** The block's own plate, a recess in the sheet, or nothing at all when its look leaves it out. */
@Composable
private fun BlockPlate(look: BlockLook, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val fill = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f)
    Box(
        (if (look.plate) Modifier.clip(shape).background(fill).padding(horizontal = 12.dp, vertical = 10.dp) else Modifier.padding(vertical = 4.dp))
            .fillMaxWidth(),
    ) { content() }
}

@Composable
private fun BlockTitle(title: String, count: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(count.toString(), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun TileName(name: String, width: Dp, count: Int? = null) {
    Row(Modifier.widthIn(max = width), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f, fill = false), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (count != null) Text(count.toString(), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/** A pile's name as its tile and its row show it. */
@Composable
internal fun pileName(id: PileId?, folders: List<GameFolder>): String = when (id) {
    null -> stringResource(R.string.library_tab_all)
    PileId.Favorites -> stringResource(R.string.library_tab_favorites)
    PileId.Online -> stringResource(R.string.pile_online)
    is PileId.OfConsole -> id.console.label
    is PileId.Folder -> folders.firstOrNull { it.id == id.id }?.name.orEmpty()
}

/** A pile: its cases one behind the other, the front one whole, and its name with how many games it holds. */
@Composable
private fun PileTile(pile: Pile, folders: List<GameFolder>, look: BlockLook, preferred: Boolean, onOpen: () -> Unit) {
    val height = CASE * look.size
    val step = PILE_STEP * look.size
    val front = pile.front
    val width = (front?.let { caseWidth(it, height) } ?: height * 0.72f) + step * (PILE_DEPTH - 1)
    val shape = RoundedCornerShape(10.dp)
    Column(
        Modifier
            .controlRing(shape, preferred = preferred, ringMax = RING)
            .underCursor(null)
            .clip(shape)
            .tapOrHold(remember { MutableInteractionSource() }, null, onLongClick = onOpen, onClick = onOpen)
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(width, height), contentAlignment = Alignment.BottomStart) {
            if (front == null) EmptyPile(Modifier.size(height * 0.72f, height))
            pile.cases.asReversed().forEachIndexed { i, rom ->
                val depth = pile.cases.lastIndex - i
                val tall = height * (1f - PILE_SHRINK * depth) * shelfScale(rom)
                CaseFace(rom, tall, Modifier.padding(start = step * depth), shade = PILE_SHADE * depth)
            }
        }
        if (look.names) TileName(pileName(pile.id, folders), width, pile.count)
    }
}

@Composable
private fun EmptyPile(modifier: Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f)
    Canvas(modifier) {
        val w = 1.5.dp.toPx()
        val r = 6.dp.toPx()
        drawRoundRect(ink, cornerRadius = androidx.compose.ui.geometry.CornerRadius(r), style = androidx.compose.ui.graphics.drawscope.Stroke(
            w, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())),
        ))
    }
}

/** A row of games that scrolls sideways, face on or stood on their spines, as far apart or as overlapped as [look] says. */
@Composable
private fun GameRow(games: List<Rom>, look: BlockLook, actions: PageActions) {
    val height = CASE * look.size
    if (look.spines) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(SPINE_GAP * (1f + look.spacing).coerceAtLeast(0f)), verticalAlignment = Alignment.Bottom) {
            items(games, key = { it.libraryKey }) { rom -> SpineTile(rom, height, actions) }
        }
    } else {
        // Overlapped cases keep the first one whole: each next one lies on the one before it.
        LazyRow(verticalAlignment = Alignment.Bottom) {
            items(games.size, key = { games[it].libraryKey }) { i ->
                val rom = games[i]
                val width = caseWidth(rom, height * shelfScale(rom))
                val lead = if (i == 0) 0.dp else width * look.spacing.coerceIn(BlockLook.SPACING_MIN, BlockLook.SPACING_MAX)
                Box(Modifier.zIndex(i.toFloat()).layout { measurable, constraints ->
                    val tile = measurable.measure(constraints)
                    val shift = lead.roundToPx()
                    layout((tile.width + shift).coerceAtLeast(0), tile.height) { tile.place(shift, 0) }
                }) { CaseTile(rom, height, actions) }
            }
        }
    }
}

@Composable
private fun CaseTile(rom: Rom, height: Dp, actions: PageActions) {
    val shape = RoundedCornerShape(CASE_CORNER)
    Box(
        Modifier
            .controlRing(shape, ringMax = RING)
            .underCursor(rom)
            .clip(shape)
            .tapOrHold(remember { MutableInteractionSource() }, null, onLongClick = { actions.card(rom) }, onClick = { actions.play(rom) }),
    ) { CaseFace(rom, height * shelfScale(rom)) }
}

/** A case face on, at its console's proportions. */
@Composable
private fun CaseFace(rom: Rom, height: Dp, modifier: Modifier = Modifier, shade: Float = 0f) {
    Box(modifier.size(caseWidth(rom, height), height)) {
        CoverArt(rom, Modifier.fillMaxSize(), shape = RoundedCornerShape(CASE_CORNER), initialsSize = 16.sp)
        if (shade > 0f) Box(Modifier.fillMaxSize().clip(RoundedCornerShape(CASE_CORNER)).background(Color.Black.copy(alpha = shade)))
    }
}

private fun caseWidth(rom: Rom, height: Dp): Dp =
    if (rom.console.usesShelfIcon) height else height * FACE_ASPECT.getValue(shelfModel(rom.console))

/** A case stood on its spine: the scan's own spine when the game has one, else its name on its cover's colour. */
@Composable
private fun SpineTile(rom: Rom, height: Dp, actions: PageActions) {
    val context = LocalContext.current
    val tall = height * shelfScale(rom)
    val width = if (rom.console.usesShelfIcon) tall * 0.12f else tall * spineWidth(shelfModel(rom.console), 1000) / 1000f
    val shape = RoundedCornerShape(1.5.dp)
    val scan by produceState<android.graphics.Bitmap?>(PageSpines.known(rom), rom.libraryKey) {
        if (value == null) value = PageSpines.of(context, rom)
    }
    val tone = coverTone(rom) ?: MaterialTheme.colorScheme.surfaceVariant
    Box(
        Modifier
            .controlRing(shape, ringMax = SPINE_RING)
            .underCursor(rom)
            .size(width.coerceAtLeast(SPINE_MIN), tall)
            .clip(shape)
            .background(tone)
            .tapOrHold(remember { MutableInteractionSource() }, null, onLongClick = { actions.card(rom) }, onClick = { actions.play(rom) }),
        contentAlignment = Alignment.Center,
    ) {
        val image = scan
        if (image != null) {
            Image(remember(image) { image.asImageBitmap() }, rom.displayName, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        } else {
            Text(
                rom.displayName,
                Modifier
                    .layout { measurable, constraints ->
                        val line = measurable.measure(constraints.copy(minWidth = 0, maxWidth = (constraints.maxHeight - 8.dp.roundToPx()).coerceAtLeast(0), minHeight = 0, maxHeight = constraints.maxWidth))
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            line.place((constraints.maxWidth - line.width) / 2, (constraints.maxHeight - line.height) / 2)
                        }
                    }
                    .rotate(90f),
                fontSize = 8.sp,
                lineHeight = 9.sp,
                fontWeight = FontWeight.ExtraBold,
                color = if (tone.luminance() > 0.5f) Color.Black.copy(alpha = 0.82f) else Color.White.copy(alpha = 0.92f),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private val SHEET_CORNER = 26.dp
private val SHEET_PAD = 14.dp
private val HANDLE_ROOM = 34.dp
private val KEYS_ROOM = 34.dp
private val LINE_GAP = 10.dp
private val CASE = 104.dp
private val CASE_CORNER = 3.dp
private val PILE_GAP = 14.dp
private val PILE_STEP = 15.dp
private const val PILE_SHRINK = 0.1f
private const val PILE_SHADE = 0.2f
private val SPINE_GAP = 1.5.dp
private val SPINE_MIN = 6.dp
private val RING = 7.dp
private val SPINE_RING = 4.dp
private const val SHEET_IN_MS = 220
private const val SHEET_OUT_MS = 140
