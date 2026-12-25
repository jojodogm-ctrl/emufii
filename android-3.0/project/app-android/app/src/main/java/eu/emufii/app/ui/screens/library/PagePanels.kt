package eu.emufii.app.ui.screens.library

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.library.GameFolder
import eu.emufii.app.library.GameFolders
import eu.emufii.app.library.PileFronts
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.OnGlass
import eu.emufii.app.ui.components.GhostButton
import eu.emufii.app.ui.components.PadDialog
import eu.emufii.app.ui.components.PadTextField
import eu.emufii.app.ui.components.PrimaryButton
import eu.emufii.app.ui.components.scrollFade
import eu.emufii.app.ui.glass
import eu.emufii.app.ui.nav.NavAxis
import eu.emufii.app.ui.nav.NavGroup
import eu.emufii.app.ui.nav.navItem
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.nav.rememberListNavOwner
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.screens.settings.SettingGlyphIcon
import eu.emufii.app.ui.sky.RAIL_TABS
import eu.emufii.app.ui.sky.ShellTab
import eu.emufii.app.ui.sky.SkyIcon
import eu.emufii.app.ui.sky.fadedOff
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.Lift
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.wallpaper.ArtPicture
import eu.emufii.app.ui.wallpaper.rememberArtBank
import kotlinx.coroutines.delay

private enum class LineEnd { None, More, Chosen, Ticked, Unticked }

private class PanelLine(
    val key: Any,
    val title: String,
    val open: () -> Unit,
    val detail: String? = null,
    val value: String? = null,
    val end: LineEnd = LineEnd.None,
    val danger: Boolean = false,
    val enabled: Boolean = true,
    val face: (@Composable () -> Unit)? = null,
)

@Composable
internal fun BoxScope.PageSide(edit: PageEdit, ui: LibraryUiState, apps: List<LauncherApp>, actions: PageActions, start: Boolean, narrow: Boolean, live: Boolean, gutter: Dp) {
    val open = edit.panel
    val last = remember { arrayOfNulls<PagePanel>(1) }
    val side = remember { booleanArrayOf(false) }
    if (open != null) {
        last[0] = open
        side[0] = start
    }
    AnimatedVisibility(
        open != null,
        Modifier.align(if (side[0]) Alignment.CenterStart else Alignment.CenterEnd),
        enter = slideInHorizontally(tween(IN_MS)) { if (side[0]) -it / 4 else it / 4 } + fadeIn(tween(IN_MS)),
        exit = fadeOut(tween(OUT_MS)),
    ) {
        val shown = open ?: last[0] ?: return@AnimatedVisibility
        Box(
            Modifier
                .padding(horizontal = gutter)
                .width(PANEL_WIDTH)
                .fillMaxHeight()
                .glass(RoundedCornerShape(16.dp), lift = Lift.floating)
                .pointerInput(Unit) { detectTapGestures { } }
        ) {
            OnGlass {
                AnimatedContent(
                    shown, transitionSpec = { fadeIn(tween(IN_MS)) togetherWith fadeOut(tween(OUT_MS)) }, label = "page-panel",
                ) { panel ->
                    val here = live && edit.panel == panel
                    NavGroup(contain = NavAxis.Both) {
                        when (panel) {
                            PagePanel.Look -> edit.block?.let { block ->
                                val name = blockName(block, ui, apps)
                                val shows = if (block is PageBlock.Shortcuts) keyNames(block) else name
                                LookLines(block, name, shows, (block as? PageBlock.Picture)?.let { startName(it, ui) }, kindName(block.kind), edit, here)
                            }
                            PagePanel.Kinds -> KindLines(edit, here)
                            is PagePanel.Shows -> ShowsLines(panel, edit, ui, apps, actions, narrow, here)
                            PagePanel.Starts -> StartLines(edit, ui, here)
                            is PagePanel.Pile -> PileLines(panel.pile, edit, ui, actions.pile, here)
                            is PagePanel.Front -> FrontLines(panel.pile, edit, ui, here)
                            is PagePanel.Games -> GameLines(panel.folder, ui, here)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PanelTitle(title: String, detail: String?, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(title, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (detail != null) Text(
            detail, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** [lines] under their title, as one stop of the pad, which lands on the line [at]: there may be a whole library of them. */
@Composable
private fun PanelLines(title: String, detail: String?, lines: List<PanelLine>, live: Boolean, at: Int = 0) {
    var under by remember { mutableIntStateOf(at.coerceAtLeast(0)) }
    val index = under.coerceIn(0, (lines.size - 1).coerceAtLeast(0))
    val state = rememberLazyListState((at - 2).coerceAtLeast(0))
    val owner = rememberListNavOwner(state, lines.size, index, onSelect = { under = it }, onActivate = { lines.getOrNull(index)?.takeIf { it.enabled }?.open?.invoke() }, margin = 26.dp)
    Column(Modifier.fillMaxSize()) {
        PanelTitle(title, detail, Modifier.padding(start = 18.dp, end = 18.dp, top = 13.dp, bottom = 6.dp))
        LazyColumn(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .navTarget(owner = owner, preferred = true, enabled = live && lines.isNotEmpty(), shape = LineShape, ringMax = 5.dp)
                .scrollFade(state),
            state = state,
            contentPadding = PaddingValues(start = 9.dp, end = 9.dp, top = 5.dp, bottom = 9.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            itemsIndexed(lines, key = { _, line -> line.key }) { i, line ->
                PanelLineFace(line, lit = owner.focused && i == index, live, Modifier.navItem(owner, i))
            }
        }
    }
}

@Composable
private fun PanelLineFace(line: PanelLine, lit: Boolean, live: Boolean, modifier: Modifier) {
    val ink = if (line.danger) errorTone() else MaterialTheme.colorScheme.onSurface
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier
            .fillMaxWidth()
            .clip(LineShape)
            .then(if (lit) Modifier.background(litInk()) else Modifier)
            .focusProperties { canFocus = false }
            .tap(remember { MutableInteractionSource() }, null, enabled = live && line.enabled, onClick = line.open)
            .fadedOff(line.enabled, 0.45f)
            .heightIn(min = if (line.detail != null) 50.dp else 38.dp)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        line.face?.let { face -> Box(Modifier.size(FACE), Alignment.Center) { face() } }
        Column(Modifier.weight(1f)) {
            Text(line.title, fontSize = 12.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.ExtraBold, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (line.detail != null) Text(line.detail, fontSize = 10.sp, lineHeight = 12.5.sp, fontWeight = FontWeight.Medium, color = soft, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (line.value != null) Text(line.value, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        LineMark(line.end)
    }
}

@Composable
private fun LineMark(end: LineEnd) {
    if (end == LineEnd.None) return
    val accent = accentUi()
    val soft = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
    val check = MaterialTheme.colorScheme.surface
    Canvas(Modifier.size(15.dp)) {
        val r = size.minDimension / 2f
        val line = 1.9.dp.toPx()
        fun tick(ink: Color) {
            drawLine(ink, center + Offset(-r * 0.46f, r * 0.02f), center + Offset(-r * 0.12f, r * 0.36f), line, StrokeCap.Round)
            drawLine(ink, center + Offset(-r * 0.12f, r * 0.36f), center + Offset(r * 0.48f, -r * 0.34f), line, StrokeCap.Round)
        }
        when (end) {
            LineEnd.More -> {
                drawLine(soft, center + Offset(-r * 0.2f, -r * 0.5f), center + Offset(r * 0.3f, 0f), line, StrokeCap.Round)
                drawLine(soft, center + Offset(r * 0.3f, 0f), center + Offset(-r * 0.2f, r * 0.5f), line, StrokeCap.Round)
            }
            LineEnd.Chosen -> tick(accent)
            LineEnd.Ticked -> {
                drawRoundRect(accent, cornerRadius = CornerRadius(4.dp.toPx()))
                tick(check)
            }
            LineEnd.Unticked -> drawRoundRect(
                soft, Offset(line / 2f, line / 2f), Size(size.width - line, size.height - line), CornerRadius(4.dp.toPx()), Stroke(1.5.dp.toPx()),
            )
            LineEnd.None -> Unit
        }
    }
}

@Composable
internal fun litInk(): Color = Color.White.copy(alpha = if (LocalEmufiiDarkTheme.current) 0.1f else 0.8f)

@Composable
internal fun kindName(kind: BlockKind): String = stringResource(
    when (kind) {
        BlockKind.Shelf -> R.string.page_kind_shelf
        BlockKind.Folder -> R.string.page_kind_folder
        BlockKind.Game -> R.string.page_kind_game
        BlockKind.App -> R.string.page_kind_app
        BlockKind.Picture -> R.string.page_kind_picture
        BlockKind.Shortcuts -> R.string.page_kind_shortcuts
    }
)

@Composable
private fun KindLines(edit: PageEdit, live: Boolean) {
    val lines = BlockKind.entries.map { kind ->
        PanelLine(
            kind, kindName(kind),
            open = {
                if (kind == BlockKind.Shortcuts) edit.add { PageBlock.Shortcuts(it, look = BlockLook(size = 0.8f)) }
                else edit.open(PagePanel.Shows(kind, fresh = true))
            },
            detail = stringResource(
                when (kind) {
                    BlockKind.Shelf -> R.string.page_kind_shelf_about
                    BlockKind.Folder -> R.string.page_kind_folder_about
                    BlockKind.Game -> R.string.page_kind_game_about
                    BlockKind.App -> R.string.page_kind_app_about
                    BlockKind.Picture -> R.string.page_kind_picture_about
                    BlockKind.Shortcuts -> R.string.page_kind_shortcuts_about
                }
            ),
            enabled = !edit.full,
            face = { KindMark(kind) },
        )
    }
    PanelLines(stringResource(R.string.page_add), stringResource(R.string.page_add_full).takeIf { edit.full }, lines, live)
}

@Composable
private fun KindMark(kind: BlockKind) {
    val accent = accentUi()
    val tile = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f)
    Canvas(Modifier.size(FACE)) {
        drawRoundRect(tile, cornerRadius = CornerRadius(8.dp.toPx()))
        val u = size.minDimension / 30f
        fun case(x: Float, y: Float, w: Float, h: Float, tint: Color) = drawRoundRect(tint, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(2f * u))
        when (kind) {
            BlockKind.Shelf -> for (i in 0..2) case(6.6f + i * 6f, 9.5f, 4.8f, 11f, accent)
            BlockKind.Folder -> {
                case(13f, 6.5f, 9.5f, 13f, accent.copy(alpha = 0.4f))
                case(8f, 9f, 10.5f, 14f, accent)
            }
            BlockKind.Game -> case(9.6f, 7.6f, 10.8f, 14.8f, accent)
            BlockKind.App -> {
                drawCircle(accent, 7.6f * u, style = Stroke(2.2f * u))
                case(11.6f, 11.6f, 6.8f, 6.8f, accent)
            }
            BlockKind.Picture -> {
                drawRoundRect(accent, Offset(6.6f * u, 8.4f * u), Size(16.8f * u, 13.2f * u), CornerRadius(3f * u), Stroke(2.2f * u))
                drawCircle(accent, 1.8f * u, Offset(11.6f * u, 12.8f * u))
                drawLine(accent, Offset(11f * u, 19.6f * u), Offset(16.4f * u, 14.8f * u), 2.2f * u, StrokeCap.Round)
                drawLine(accent, Offset(16.4f * u, 14.8f * u), Offset(20.8f * u, 18.6f * u), 2.2f * u, StrokeCap.Round)
            }
            BlockKind.Shortcuts -> drawCircle(accent, 5.6f * u, style = Stroke(3f * u))
        }
    }
}

private class Choice(
    val line: Any, val name: String, val count: Int?, val taken: Boolean, val face: @Composable () -> Unit, val detail: String? = null,
    val block: (PageBlock?, String) -> PageBlock,
)

@Composable
private fun ShowsLines(panel: PagePanel.Shows, edit: PageEdit, ui: LibraryUiState, apps: List<LauncherApp>, actions: PageActions, narrow: Boolean, live: Boolean) {
    val held = edit.block.takeIf { !panel.fresh }
    val piles = ui.piles.map { it to pileName(it.id, ui.folders) }
    fun showing(asset: String): (PageBlock?, String) -> PageBlock = { old, id ->
        (old as? PageBlock.Picture)?.copy(asset = asset) ?: PageBlock.Picture(id, asset, span = if (narrow) 2 else 1, look = PictureLook)
    }
    val choices = when (panel.kind) {
        BlockKind.Shelf -> {
            val shelf = held as? PageBlock.Shelf
            fun of(source: PileId?, recent: Boolean?): (PageBlock?, String) -> PageBlock = { old, id ->
                val was = old as? PageBlock.Shelf
                PageBlock.Shelf(id, source, recent ?: was?.recent ?: false, was?.span ?: 3, was?.look ?: CasesLook)
            }
            listOf(
                Choice("*all", stringResource(R.string.library_tab_all), ui.shown.size, shelf?.source == null && shelf?.recent == false, { KindMark(BlockKind.Shelf) }, block = of(null, false)),
                Choice("*recent", stringResource(R.string.page_recent), null, shelf?.source == null && shelf?.recent == true, { GlyphMark(SettingGlyph.Clock) }, block = of(null, true)),
            ) + piles.map { (pile, name) -> Choice(pile.id.token, name, pile.count, pile.id == shelf?.source, { PileMark(pile) }, block = of(pile.id, null)) }
        }
        BlockKind.Folder -> {
            val folders = held as? PageBlock.Piles
            listOf(
                Choice("*every", stringResource(R.string.page_every_folder), ui.piles.size, folders?.piles?.isEmpty() == true, { KindMark(BlockKind.Folder) }) { old, id ->
                    PageBlock.Piles(id, span = old?.span ?: HomePage.COLUMNS, look = old?.look ?: BlockLook(size = 0.6f))
                }
            ) + piles.map { (pile, name) ->
                Choice(pile.id.token, name, pile.count, pile.id in folders?.piles.orEmpty(), { PileMark(pile) }) { old, id ->
                    val was = (old as? PageBlock.Piles)?.piles.orEmpty()
                    PageBlock.Piles(id, if (pile.id in was) was - pile.id else was + pile.id, old?.span ?: if (narrow) 2 else 1, old?.look ?: CasesLook)
                }
            }
        }
        BlockKind.Game -> {
            val pinned = (held as? PageBlock.Game)?.let { ui.shown.pinned(it.game) }
            remember(ui.shown, pinned) {
                ui.shown.map { rom ->
                    Choice(rom.libraryKey, rom.displayName, null, rom == pinned, { CaseMark(rom) }) { old, id ->
                        PageBlock.Game(id, rom.preferenceKey, old?.span ?: if (narrow) 2 else 1, old?.look ?: CasesLook)
                    }
                }
            }
        }
        BlockKind.App -> listOf(
            Choice("*every", stringResource(R.string.page_every_app), apps.size, held is PageBlock.Apps, { KindMark(BlockKind.App) }) { old, id ->
                PageBlock.Apps(id, old?.span ?: 3, old?.look ?: CasesLook)
            }
        ) + apps.map { app ->
            Choice(app.key, app.label, null, (held as? PageBlock.App)?.app == app.key, { Image(app.icon, null, Modifier.size(24.dp)) }) { old, id ->
                PageBlock.App(id, app.key, old?.span ?: if (narrow) 2 else 1, old?.look ?: CasesLook)
            }
        }
        BlockKind.Picture -> rememberArtBank().assets.asReversed().filter { it.ext != "wav" }.map { asset ->
            Choice(asset.id, asset.label, null, (held as? PageBlock.Picture)?.asset == asset.id, { ArtPicture(asset, Modifier.size(FACE)) }, asset.source, showing(asset.id))
        }
        BlockKind.Shortcuts -> {
            val keys = held as? PageBlock.Shortcuts
            KEYS.map { tab ->
                Choice(tab.name, stringResource(tab.label), null, keys?.holds(tab.name) == true, { SkyIcon(tab.glyph, accentUi(), size = 19.dp) }) { old, id ->
                    (old as? PageBlock.Shortcuts ?: PageBlock.Shortcuts(id)).toggled(tab.name, KEYS.map { it.name })
                }
            }
        }
    }
    val several = (panel.kind == BlockKind.Folder || panel.kind == BlockKind.Shortcuts) && !panel.fresh
    fun line(choice: Choice) = PanelLine(
        choice.line, choice.name,
        open = {
            when {
                panel.fresh -> edit.add { id -> choice.block(null, id) }
                several -> edit.change { page -> page.changed(edit.at.orEmpty()) { choice.block(it, it.id) } }
                else -> edit.show { choice.block(it, it.id) }
            }
        },
        detail = choice.detail,
        value = choice.count?.toString(),
        end = when {
            several && choice.line != "*every" -> if (choice.taken) LineEnd.Ticked else LineEnd.Unticked
            choice.taken -> LineEnd.Chosen
            else -> LineEnd.None
        },
        face = choice.face,
    )
    val new = PanelLine("*new", stringResource(R.string.page_folder_new), face = { GlyphMark(SettingGlyph.Folder) }, open = {
        edit.name(null) { folder ->
            val pile = PileId.Folder(folder.id)
            if (panel.fresh) edit.add { id ->
                if (panel.kind == BlockKind.Folder) PageBlock.Piles(id, listOf(pile), if (narrow) 2 else 1, CasesLook)
                else PageBlock.Shelf(id, pile, span = 3, look = CasesLook)
            } else edit.change { page ->
                page.changed(edit.at.orEmpty()) {
                    when {
                        it !is PageBlock.Piles -> PageBlock.Shelf(it.id, pile, false, it.span, it.look)
                        // It stands every folder: the new one is among them.
                        it.piles.isEmpty() -> it
                        else -> it.copy(piles = it.piles + pile)
                    }
                }
            }
            edit.open(PagePanel.Games(folder.id))
        }
    })
    val own = choices.map(::line)
    val lines = when (panel.kind) {
        BlockKind.Shelf -> own.take(2) + new + own.drop(2)
        BlockKind.Folder -> own.take(1) + new + own.drop(1)
        BlockKind.Picture -> listOf(
            PanelLine("*import", stringResource(R.string.page_picture_import), face = { GlyphMark(SettingGlyph.Download) }, open = {
                edit.picking = { asset -> if (panel.fresh) edit.add { showing(asset)(null, it) } else edit.show { showing(asset)(it, it.id) } }
            }),
            PanelLine("*game", stringResource(R.string.page_picture_game), actions.gameArt, face = { GlyphMark(SettingGlyph.Gamepad) }),
        ) + own
        else -> own
    }
    val taken = choices.firstOrNull { it.taken }?.line
    PanelLines(kindName(panel.kind), stringResource(R.string.page_shows_ask), lines, live, at = lines.indexOfFirst { it.key == taken })
}

@Composable
private fun startName(block: PageBlock.Picture, ui: LibraryUiState): String =
    block.game?.let { ui.shown.pinned(it) }?.displayName ?: stringResource(R.string.page_starts_nothing)

@Composable
private fun StartLines(edit: PageEdit, ui: LibraryUiState, live: Boolean) {
    val block = edit.block as? PageBlock.Picture ?: return
    val started = block.game?.let { ui.shown.pinned(it) }
    fun start(rom: Rom?) = edit.show { (it as? PageBlock.Picture)?.copy(game = rom?.preferenceKey) ?: it }
    val lines = listOf(PanelLine("*nothing", stringResource(R.string.page_starts_nothing), { start(null) }, end = if (started == null) LineEnd.Chosen else LineEnd.None, face = { GlyphMark(SettingGlyph.Ban) })) +
        ui.shown.map { rom -> PanelLine(rom.libraryKey, rom.displayName, { start(rom) }, end = if (rom == started) LineEnd.Chosen else LineEnd.None, face = { CaseMark(rom) }) }
    PanelLines(stringResource(R.string.page_starts), blockName(block, ui, emptyList()), lines, live, at = ui.shown.indexOf(started) + 1)
}

private val KEYS = RAIL_TABS - ShellTab.Library

@Composable
private fun keyNames(block: PageBlock.Shortcuts): String = KEYS.filter { block.holds(it.name) }.map { stringResource(it.label) }.joinToString()

@Composable
private fun PileLines(id: PileId, edit: PageEdit, ui: LibraryUiState, onOpen: (PileId) -> Unit, live: Boolean) {
    val pile = ui.piles.firstOrNull { it.id == id }
    val folder = (id as? PileId.Folder)?.let { f -> ui.folders.firstOrNull { it.id == f.id } }
    // Deleted from here, or gone with its last game.
    if (pile == null) {
        LaunchedEffect(id) { edit.close(PagePanel.Pile(id)) }
        return
    }
    var sure by remember { mutableStateOf(false) }
    LaunchedEffect(sure) {
        if (!sure) return@LaunchedEffect
        delay(ASK_AGAIN_MS)
        sure = false
    }
    fun delete(folder: GameFolder) {
        GameFolders.delete(folder.id)
        edit.change { it.without(id) }
        HomePages.forget(id)
    }
    val front = frontKey(id, folder)?.let { key -> ui.rows[id].orEmpty().pinned(key) }
    val lines = listOfNotNull(
        PanelLine("open", stringResource(R.string.pad_hint_confirm), { edit.close(PagePanel.Pile(id)); onOpen(id) }, face = { GlyphMark(SettingGlyph.Shelf) }),
        PanelLine(
            "front", stringResource(R.string.page_folder_front), { edit.open(PagePanel.Front(id)) },
            detail = front?.displayName ?: stringResource(R.string.page_folder_front_first), end = LineEnd.More, face = { GlyphMark(SettingGlyph.Card) },
        ).takeIf { pile.count > 1 },
        folder?.let {
            PanelLine("games", stringResource(R.string.page_folder_games), { edit.open(PagePanel.Games(it.id)) }, value = pile.count.toString(), end = LineEnd.More, face = { GlyphMark(SettingGlyph.List) })
        },
        folder?.let { PanelLine("name", stringResource(R.string.page_folder_rename), { edit.name(it) }, face = { GlyphMark(SettingGlyph.Pen) }) },
        folder?.let {
            PanelLine(
                "delete", stringResource(if (sure) R.string.page_folder_delete_again else R.string.page_folder_delete),
                { if (sure) delete(it) else sure = true }, danger = true, face = { GlyphMark(SettingGlyph.Trash, errorTone()) },
            )
        },
        PanelLine("new", stringResource(R.string.page_folder_new), { edit.name(null) { edit.open(PagePanel.Games(it.id)) } }, face = { GlyphMark(SettingGlyph.Folder) }),
    )
    PanelLines(pileName(id, ui.folders), stringResource(R.string.page_kind_folder), lines, live)
}

private fun frontKey(id: PileId, folder: GameFolder?): String? = if (id is PileId.Folder) folder?.front else PileFronts.of(id.token)

@Composable
private fun FrontLines(id: PileId, edit: PageEdit, ui: LibraryUiState, live: Boolean) {
    val folder = (id as? PileId.Folder)?.let { f -> ui.folders.firstOrNull { it.id == f.id } }
    val games = ui.rows[id].orEmpty()
    val front = frontKey(id, folder)?.let(games::pinned)
    fun put(rom: Rom?) {
        if (id is PileId.Folder) GameFolders.setFront(id.id, rom) else PileFronts.set(id.token, rom?.preferenceKey)
        edit.back()
    }
    val lines = listOf(PanelLine("*first", stringResource(R.string.page_folder_front_first), { put(null) }, end = if (front == null) LineEnd.Chosen else LineEnd.None, face = { GlyphMark(SettingGlyph.Magic) })) +
        games.map { rom -> PanelLine(rom.libraryKey, rom.displayName, { put(rom) }, end = if (rom == front) LineEnd.Chosen else LineEnd.None, face = { CaseMark(rom) }) }
    PanelLines(stringResource(R.string.page_folder_front), pileName(id, ui.folders), lines, live, at = games.indexOf(front) + 1)
}

/** The folder's own games first, as they were when the panel opened: a game just ticked stays under the cursor. */
@Composable
private fun GameLines(id: String, ui: LibraryUiState, live: Boolean) {
    val folder = ui.folders.firstOrNull { it.id == id }
    val held = folder?.games.orEmpty().toHashSet()
    val games = remember(id, ui.shown) { ui.shown.sortedWith(compareBy({ it.preferenceKey !in held }, { it.displayName.lowercase() })) }
    val lines = games.map { rom ->
        val inside = rom.preferenceKey in held
        PanelLine(
            rom.libraryKey, rom.displayName, { if (inside) GameFolders.remove(id, rom) else GameFolders.add(id, rom) },
            detail = rom.console.label, end = if (inside) LineEnd.Ticked else LineEnd.Unticked, face = { CaseMark(rom) },
        )
    }
    PanelLines(folder?.name.orEmpty(), stringResource(R.string.page_folder_games_count, held.size), lines, live)
}

@Composable
private fun GlyphMark(glyph: SettingGlyph, tint: Color = accentUi()) = SettingGlyphIcon(glyph, tint, size = 20.dp)

@Composable
private fun CaseMark(rom: Rom) = CoverArt(rom, Modifier.size(FACE), shape = RoundedCornerShape(3.dp), initialsSize = 8.sp)

@Composable
private fun PileMark(pile: Pile) {
    val front = pile.front
    if (front == null) KindMark(BlockKind.Folder) else CaseMark(front)
}

/** Names a new folder, or [PageEdit.Naming.folder] anew. On the top screen of two: its window takes the keys. */
@Composable
internal fun FolderNameDialog(naming: PageEdit.Naming, onDismiss: () -> Unit) {
    var name by remember(naming) { mutableStateOf(naming.folder?.name.orEmpty()) }
    val save = {
        val folder = naming.folder
        if (folder == null) GameFolders.create(name)?.let(naming.then) else GameFolders.rename(folder.id, name)
        onDismiss()
    }
    PadDialog(
        title = stringResource(if (naming.folder == null) R.string.page_folder_new else R.string.page_folder_rename),
        onDismiss = onDismiss,
        actions = {
            GhostButton(label = stringResource(R.string.rename_cancel), onClick = onDismiss)
            PrimaryButton(label = stringResource(R.string.rename_save), onClick = save, enabled = name.isNotBlank())
        },
    ) {
        PadTextField(value = name, onValueChange = { name = it.take(GameFolders.NAME_MAX) }, singleLine = true, placeholder = stringResource(R.string.page_folder_name))
    }
}

private val CasesLook = BlockLook(size = 0.8f)
internal val PictureLook = BlockLook(size = 0.8f, plate = false, names = false)
private val LineShape = RoundedCornerShape(11.dp)
private val FACE = 29.dp
internal val PANEL_WIDTH = 194.dp
private const val IN_MS = 220
private const val OUT_MS = 140
private const val ASK_AGAIN_MS = 3000L
