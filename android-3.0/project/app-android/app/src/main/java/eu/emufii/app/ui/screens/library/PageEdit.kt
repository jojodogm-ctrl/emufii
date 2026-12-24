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
import eu.emufii.app.ui.LocalOnGlass
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.components.fadingScroll
import eu.emufii.app.ui.glass
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.screens.settings.LineToggle
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.Lift
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.accentUi
import kotlin.math.roundToInt

/** The page while the player arranges it: each block is then one stop, and one of them at a time shows its look. */
internal class PageEdit {
    var on by mutableStateOf(false)
        private set

    /** The block whose look is open. */
    var block by mutableStateOf<String?>(null)
        private set

    /** The block the cursor goes back to when its look closes. */
    var last: String? = null
        private set

    /** The block under the cursor, which A would open. */
    var under by mutableStateOf<String?>(null)
        private set

    fun start() {
        last = null
        block = null
        under = null
        on = true
    }

    fun over(id: String, here: Boolean) {
        if (here) under = id else if (under == id) under = null
    }

    fun open(id: String) {
        last = id
        block = id
    }

    /** One step back: out of a block's look, then out of the arranging. */
    fun back() {
        if (block != null) block = null else on = false
    }

    fun end() {
        block = null
        under = null
        on = false
    }
}

/**
 * A block's look on a glass of its own, beside it: Left and Right turn a value, a finger slides it, and the block
 * follows at once. A line that would mean nothing to the block is left out: only games stand on their spines and lie
 * over each other, and a game alone is spaced from nothing.
 */
@Composable
internal fun LookPanel(block: PageBlock, name: String, live: Boolean, onLook: (BlockLook) -> Unit, modifier: Modifier = Modifier) {
    val look = block.look
    fun set(next: BlockLook) {
        if (next == look) return
        Sfx.click()
        onLook(next)
    }
    val overlap = block is PageBlock.Shelf
    val spacing = if (overlap) look.spacingPercent else look.spacingPercent.coerceAtLeast(0)
    val least = if (overlap) BlockLook.SPACING_MIN else 0f
    val reach = BlockLook.SPACING_MAX - least
    Column(modifier.glass(RoundedCornerShape(16.dp), lift = Lift.floating).pointerInput(Unit) { detectTapGestures { } }) {
        CompositionLocalProvider(LocalOnGlass provides true) {
            Column(Modifier.fadingScroll().padding(horizontal = 9.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Column(Modifier.padding(start = 9.dp, end = 9.dp, bottom = 5.dp)) {
                    Text(name, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(R.string.page_look), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                LookSlider(
                    stringResource(R.string.page_look_size), "${look.sizePercent} %", look.sizeAt / (BlockLook.SIZES - 1f), 0f, live, preferred = true,
                    onTurn = { set(look.sized(it)) },
                    onSlide = { set(look.sized((it * (BlockLook.SIZES - 1)).roundToInt() - look.sizeAt)) },
                )
                if (block !is PageBlock.Game) LookSlider(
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
                LookChoice(
                    stringResource(R.string.page_look_plate), stringResource(R.string.page_look_glass), stringResource(R.string.page_look_bare), !look.plate, live,
                ) { set(look.copy(plate = !it)) }
                LookField(live, onTurn = { set(look.copy(names = !look.names)) }, onActivate = { set(look.copy(names = !look.names)) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LookLabel(stringResource(R.string.page_look_names), Modifier.weight(1f))
                        LineToggle(look.names)
                    }
                }
            }
        }
    }
}

@Composable
private fun LookLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun LookField(live: Boolean, onTurn: (Int) -> Unit, onActivate: () -> Unit, preferred: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val owner = remember { CycleOwner() }
    owner.turn = onTurn
    owner.onActivate = onActivate
    val shape = RoundedCornerShape(11.dp)
    val lit = Color.White.copy(alpha = if (LocalEmufiiDarkTheme.current) 0.1f else 0.8f)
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
    val raised = if (LocalEmufiiDarkTheme.current) Color.White.copy(alpha = 0.16f) else Color.White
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
