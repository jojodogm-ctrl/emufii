package eu.emufii.app.ui.screens.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.library.GameFolder
import eu.emufii.app.ui.LocalOnGlass
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.components.fadingScroll
import eu.emufii.app.ui.glass
import eu.emufii.app.ui.nav.NavDir
import eu.emufii.app.ui.nav.NavKey
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.screens.settings.LineToggle
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.Lift
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.accentUi
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** What a block can be asked to show, the kinds the page adds. */
internal enum class BlockKind { Shelf, Folder, Game, App, Shortcuts }

internal val PageBlock.kind: BlockKind get() = when (this) {
    is PageBlock.Piles -> BlockKind.Folder
    is PageBlock.Shelf -> BlockKind.Shelf
    is PageBlock.Game -> BlockKind.Game
    is PageBlock.App, is PageBlock.Apps -> BlockKind.App
    is PageBlock.Shortcuts -> BlockKind.Shortcuts
}

/** It stands one thing only, whatever the library holds. */
internal val PageBlock.alone: Boolean get() = this is PageBlock.Game || this is PageBlock.App || this is PageBlock.Piles && piles.size == 1

/** What stands at the page's side, over its blocks. */
internal sealed interface PagePanel {
    /** The look of the block in hand. */
    data object Look : PagePanel

    /** The kinds of block there are to add. */
    data object Kinds : PagePanel

    /** What a block of [kind] can show: the one in hand, or a [fresh] one. */
    data class Shows(val kind: BlockKind, val fresh: Boolean) : PagePanel

    /** What a pile answers to, whether the page is arranged or not. */
    data class Pile(val pile: PileId) : PagePanel

    /** The games one of which stands in front of [pile]. */
    data class Front(val pile: PileId) : PagePanel

    /** The library's games, the ones in [folder] ticked. */
    data class Games(val folder: String) : PagePanel
}

/** How the block in hand answers the arrows: it goes where they point, or grows and shrinks. */
internal enum class Hold { Move, Size }

/**
 * The page while its owner arranges it. Each change is stored as it is made; what the arrows make of a held block is
 * stored once it is set down, and B gives the page back as it was.
 */
internal class PageEdit(private val store: (HomePage) -> Unit) {
    /** The page being arranged; null the rest of the time. */
    var page by mutableStateOf<HomePage?>(null)
        private set

    val on: Boolean get() = page != null

    /** The block in hand: under the pad's cursor, or the last one touched. */
    var at by mutableStateOf<String?>(null)
        private set

    var hold by mutableStateOf<Hold?>(null)
        private set

    /** Asked once to take the block in hand away: asked again, it goes. */
    var parting by mutableStateOf(false)

    private var panels by mutableStateOf(emptyList<PagePanel>())
    private var before: HomePage? = null

    val panel: PagePanel? get() = panels.lastOrNull()

    /** The page's own tiles wait: it is being arranged, or a panel stands over it. */
    val open: Boolean get() = on || panels.isNotEmpty()

    /** What the page's cursor lands afresh for. */
    val landing: Any get() = listOf(on, panel)

    val block: PageBlock? get() = page?.blocks?.firstOrNull { it.id == at }

    val full: Boolean get() = (page?.blocks?.size ?: 0) >= HomePage.BLOCKS_MAX

    /** A folder to name, a new one without [folder], and what comes [then] of a new one. */
    class Naming(val folder: GameFolder?, val then: (GameFolder) -> Unit)

    var naming by mutableStateOf<Naming?>(null)

    fun name(folder: GameFolder?, then: (GameFolder) -> Unit = {}) {
        naming = Naming(folder, then)
    }

    /**
     * The cursor is on its way to the block in hand: Android hands the focus a closing panel had to the page's first
     * block meanwhile, which is not a move.
     */
    var landed by mutableStateOf(true)

    fun start(page: HomePage) {
        end()
        this.page = page
        landed = false
    }

    fun end() {
        letGo()
        panels = emptyList()
        at = null
        parting = false
        page = null
    }

    /** One step back: out of a panel, then the block set down where it was, then the arranging over. */
    fun back() = when {
        panels.isNotEmpty() -> stack(panels.dropLast(1))
        hold != null -> letGo()
        else -> end()
    }

    /** The pad's cursor came on block [id], or left it: behind a panel it stays in hand. */
    fun over(id: String, here: Boolean) {
        if (here) take(id) else if (at == id && panels.isEmpty() && hold == null) take(null)
    }

    /** A finger on block [id], or on none: the place it goes to while another is moved. */
    fun touch(id: String?) {
        if (hold == Hold.Move && id != null) {
            page = at?.let { page?.movedTo(it, id) } ?: page
            drop()
        } else if (hold == null) take(id)
    }

    private fun stack(next: List<PagePanel>) {
        if (next.isEmpty() && panels.isNotEmpty()) landed = false
        panels = next
    }

    private fun take(id: String?) {
        if (at == id) return
        at = id
        parting = false
    }

    fun grab(how: Hold) {
        if (at == null || panels.isNotEmpty()) return
        if (hold == null) before = page
        parting = false
        hold = how
    }

    fun drop() {
        val made = page
        if (hold != null && made != null && made != before) store(made)
        hold = null
        before = null
    }

    private fun letGo() {
        if (hold != null) page = before
        hold = null
        before = null
    }

    /** A on the block in hand. */
    fun activate() = if (hold != null) drop() else grab(Hold.Move)

    /** The arrows on the block in hand: true once it is held, whether or not it could go that way. */
    fun step(dir: NavDir): Boolean {
        val id = at ?: return false
        when (hold) {
            null -> return false
            Hold.Move -> page?.moved(id, dir)?.let { page = it }
            Hold.Size -> page = page?.changed(id) {
                when (dir) {
                    NavDir.Left -> it.spanning((it.span - 1).coerceAtLeast(1))
                    NavDir.Right -> it.spanning((it.span + 1).coerceAtMost(HomePage.COLUMNS))
                    NavDir.Up -> it.looking(it.look.sized(1))
                    NavDir.Down -> it.looking(it.look.sized(-1))
                }
            }
        }
        return true
    }

    /** A key of the pad besides the arrows, A and B, on the page being arranged. */
    fun press(key: NavKey) {
        if (!on || panels.isNotEmpty()) return
        when (key) {
            NavKey.X -> if (hold == Hold.Size) drop() else grab(Hold.Size)
            NavKey.Y -> if (hold == null) open(PagePanel.Kinds)
            NavKey.R3 -> if (hold == null && at != null) open(PagePanel.Look)
            NavKey.Select -> if (hold == null) part()
            else -> Unit
        }
    }

    fun open(panel: PagePanel) {
        parting = false
        panels = panels + panel
    }

    /** Closes [panel] with those opened from it. */
    fun close(panel: PagePanel) = stack(panels.takeWhile { it != panel })

    /** Asks first; once asked, the block goes and its neighbour comes in hand. */
    fun part() {
        val id = at ?: return
        val blocks = page?.blocks ?: return
        if (!parting) {
            parting = true
            return
        }
        val i = blocks.indexOfFirst { it.id == id }
        stack(emptyList())
        change { it.without(id) }
        take((blocks.getOrNull(i + 1) ?: blocks.getOrNull(i - 1))?.id)
    }

    fun change(how: (HomePage) -> HomePage) {
        val next = page?.let(how) ?: return
        if (next == page) return
        page = next
        store(next)
    }

    /** The block [make] gives, behind the one in hand; it comes in hand in its place. False when the page is full. */
    fun add(make: (id: String) -> PageBlock): Boolean {
        val now = page ?: return false
        val block = make(now.newId())
        val next = now.plus(block, after = at) ?: return false
        stack(emptyList())
        page = next
        store(next)
        take(block.id)
        return true
    }

    /** What the block in hand shows, changed for what [make] gives in its place, back on its look. */
    fun show(make: (PageBlock) -> PageBlock) {
        val id = at ?: return
        change { page -> page.changed(id, make) }
        back()
    }
}

/**
 * The look of the block in hand, line by line: Left and Right turn a value, a finger slides it, and the block follows at
 * once. A line that would mean nothing to it is left out: only games stand on their spines and lie over each other, and
 * a thing alone is spaced from nothing.
 */
@Composable
internal fun LookLines(block: PageBlock, name: String, kind: String, edit: PageEdit, live: Boolean) {
    val look = block.look
    fun put(next: PageBlock) {
        if (next == block) return
        Sfx.click()
        edit.change { page -> page.changed(block.id) { next } }
    }
    fun set(next: BlockLook) = put(block.looking(next))
    val overlap = block is PageBlock.Shelf
    val spacing = if (overlap) look.spacingPercent else look.spacingPercent.coerceAtLeast(0)
    val least = if (overlap) BlockLook.SPACING_MIN else 0f
    val reach = BlockLook.SPACING_MAX - least
    LaunchedEffect(edit.parting) {
        if (!edit.parting) return@LaunchedEffect
        delay(ASK_AGAIN_MS)
        edit.parting = false
    }
    Column(Modifier.fadingScroll().padding(horizontal = 9.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        PanelTitle(name, stringResource(R.string.page_look_of, kind), Modifier.padding(start = 9.dp, end = 9.dp, bottom = 5.dp))
        if (block !is PageBlock.Shortcuts) {
            val shows = { edit.open(PagePanel.Shows(block.kind, fresh = false)) }
            LookField(live, onTurn = null, onActivate = shows, preferred = true) {
                LookLabel(stringResource(R.string.page_shows))
                Row(
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f), RoundedCornerShape(8.dp)).padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(name, Modifier.weight(1f), fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("›", fontSize = 13.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        LookSlider(
            stringResource(R.string.page_tool_width), stringResource(R.string.page_look_width, block.span, HomePage.COLUMNS),
            (block.span - 1) / (HomePage.COLUMNS - 1f), 0f, live, preferred = block is PageBlock.Shortcuts,
            onTurn = { put(block.spanning((block.span + it).coerceIn(1, HomePage.COLUMNS))) },
            onSlide = { put(block.spanning((it * (HomePage.COLUMNS - 1)).roundToInt() + 1)) },
        )
        LookSlider(
            stringResource(R.string.page_look_size), "${look.sizePercent} %", look.sizeAt / (BlockLook.SIZES - 1f), 0f, live,
            onTurn = { set(look.sized(it)) },
            onSlide = { set(look.sized((it * (BlockLook.SIZES - 1)).roundToInt() - look.sizeAt)) },
        )
        if (!block.alone) LookSlider(
            stringResource(R.string.page_look_spacing),
            when {
                spacing < 0 -> stringResource(R.string.page_look_overlap, -spacing)
                spacing == 0 -> stringResource(R.string.page_look_touching)
                else -> stringResource(R.string.page_look_apart, spacing)
            },
            (spacing / 100f - least) / reach, -least / reach, live,
            onTurn = { set(look.spaced(it, overlap)) },
            onSlide = { set(look.spaced((((least + it * reach) * 100f - spacing) / BlockLook.SPACING_STEP).roundToInt(), overlap)) },
        )
        if (block is PageBlock.Shelf || block is PageBlock.Game) LookChoice(
            stringResource(R.string.page_look_standing), stringResource(R.string.page_look_covers), stringResource(R.string.page_look_spines), look.spines, live,
        ) { set(look.copy(spines = it)) }
        if (block is PageBlock.Shelf) LookSwitch(stringResource(R.string.page_look_recent), block.recent, live) { put(block.copy(recent = it)) }
        LookChoice(
            stringResource(R.string.page_look_plate), stringResource(R.string.page_look_glass), stringResource(R.string.page_look_bare), !look.plate, live,
        ) { set(look.copy(plate = !it)) }
        LookSwitch(stringResource(R.string.page_look_names), look.names, live) { set(look.copy(names = it)) }
        LookField(live, onTurn = null, onActivate = edit::part) {
            LookLabel(stringResource(if (edit.parting) R.string.page_tool_remove_again else R.string.page_block_remove), tint = errorTone())
        }
    }
}

@Composable
private fun LookSwitch(label: String, on: Boolean, live: Boolean, onPick: (Boolean) -> Unit) {
    LookField(live, onTurn = { onPick(!on) }, onActivate = { onPick(!on) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LookLabel(label, Modifier.weight(1f))
            LineToggle(on)
        }
    }
}

@Composable
private fun LookLabel(text: String, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.onSurface) {
    Text(text, modifier, fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun LookField(live: Boolean, onTurn: ((Int) -> Unit)?, onActivate: () -> Unit, preferred: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val owner = remember { CycleOwner() }
    owner.turn = onTurn ?: {}
    owner.onActivate = onActivate
    val shape = RoundedCornerShape(11.dp)
    val lit = litInk()
    Column(
        Modifier
            .fillMaxWidth()
            .navTarget(owner = owner, preferred = preferred, enabled = live, shape = shape, ringMax = 5.dp)
            .clip(shape)
            .then(if (owner.focused) Modifier.background(lit) else Modifier)
            .tap(remember { MutableInteractionSource() }, null, enabled = live, onClick = onActivate)
            .padding(horizontal = 9.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = content,
    )
}

/** [at] and [zero] along the track, 0 to 1: it fills from one to the other. */
@Composable
private fun LookSlider(
    label: String, value: String, at: Float, zero: Float, live: Boolean, preferred: Boolean = false, onTurn: (Int) -> Unit, onSlide: (Float) -> Unit,
) {
    val slide by rememberUpdatedState(onSlide)
    val accent = accentUi()
    val ink = MaterialTheme.colorScheme.onSurface
    LookField(live, onTurn, { onTurn(1) }, preferred) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            LookLabel(label, Modifier.weight(1f))
            Text(value, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = accent, maxLines = 1)
        }
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(THUMB + 6.dp)
                .pointerInput(live) {
                    if (live) detectHorizontalDragGestures { change, _ -> slide(((change.position.x - THUMB.toPx() / 2f) / (size.width - THUMB.toPx())).coerceIn(0f, 1f)) }
                }
        ) {
            val r = THUMB.toPx() / 2f
            val y = size.height / 2f
            fun x(share: Float) = r + share.coerceIn(0f, 1f) * (size.width - r * 2f)
            val track = 4.5.dp.toPx()
            drawLine(ink.copy(alpha = 0.14f), Offset(r, y), Offset(size.width - r, y), track, StrokeCap.Round)
            if (zero > 0f && zero < 1f) drawLine(ink.copy(alpha = 0.5f), Offset(x(zero), y - 5.dp.toPx()), Offset(x(zero), y + 5.dp.toPx()), 1.dp.toPx())
            drawLine(accent, Offset(x(zero), y), Offset(x(at), y), track, StrokeCap.Round)
            drawCircle(Color.Black.copy(alpha = 0.16f), r + 0.6.dp.toPx(), Offset(x(at), y + 1.dp.toPx()))
            drawCircle(accent, r, Offset(x(at), y))
            drawCircle(Color.White, r - 1.6.dp.toPx(), Offset(x(at), y))
        }
    }
}

@Composable
private fun LookChoice(label: String, first: String, second: String, onSecond: Boolean, live: Boolean, onPick: (Boolean) -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    val raised = raisedInk()
    LookField(live, { onPick(it > 0) }, { onPick(!onSecond) }) {
        LookLabel(label)
        Row(Modifier.fillMaxWidth().height(27.dp).background(ink.copy(alpha = 0.08f), RoundedCornerShape(8.dp)).padding(2.dp)) {
            for (option in listOf(false, true)) {
                val on = option == onSecond
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .then(if (on) Modifier.background(raised, RoundedCornerShape(6.5.dp)) else Modifier)
                        .focusProperties { canFocus = false }
                        .tap(remember { MutableInteractionSource() }, null, enabled = live) { onPick(option) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (option) second else first, fontSize = 11.5.sp, fontWeight = FontWeight.Bold,
                        color = if (on) ink else ink.copy(alpha = 0.66f), maxLines = 1,
                    )
                }
            }
        }
    }
}

private val THUMB = 13.dp
private const val ASK_AGAIN_MS = 3000L
