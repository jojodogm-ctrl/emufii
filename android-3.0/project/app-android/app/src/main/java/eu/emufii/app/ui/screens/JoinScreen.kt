package eu.emufii.app.ui.screens

import eu.emufii.app.ui.components.fadingScroll
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.session.RomRef
import eu.emufii.app.session.SessionCodes
import eu.emufii.app.ui.CodeGlyph
import eu.emufii.app.ui.components.CODE_ROWS
import eu.emufii.app.ui.components.KEY_ASPECT
import eu.emufii.app.ui.components.EmufiiCodeKeyboard
import eu.emufii.app.ui.dialogIn
import eu.emufii.app.ui.dual.DualPanel
import eu.emufii.app.ui.dual.dualScreen
import eu.emufii.app.ui.nav.NavBack
import eu.emufii.app.ui.nav.NavKey
import eu.emufii.app.ui.nav.NavLanding
import eu.emufii.app.ui.nav.NavShortcut
import eu.emufii.app.ui.riseIn
import eu.emufii.app.ui.screens.session.Kicker
import eu.emufii.app.ui.screens.session.PanelFloor
import eu.emufii.app.ui.screens.session.Pill
import eu.emufii.app.ui.screens.session.SocialFrame
import eu.emufii.app.ui.screens.session.Tone
import eu.emufii.app.ui.sky.LocalSkyLayout
import eu.emufii.app.ui.sky.color
import eu.emufii.app.ui.sky.ink
import eu.emufii.app.ui.sky.statusBoxTop
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.PillShape
import eu.emufii.app.ui.theme.socket

/** The keypad draws this many boxes and refuses the next key: a longer session code cannot be typed. */
internal const val CODE_LENGTH = 6

@Composable
fun JoinScreen(
    rom: RomRef,
    client: CoordinatorClient,
    onBack: () -> Unit,
    onSubmitCode: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var code by remember { mutableStateOf("") }
    val entry = rememberCodeEntry(code, onChange = { code = it }, onSubmit = { onSubmitCode(SessionCodes.normalize(it)) })
    val dual = dualScreen()
    val layout = LocalSkyLayout.current
    // Turned between landscape and upright, the other layout is built: the cursor lands on its preferred key again.
    if (!dual) NavLanding(layout.isLandscape)

    Box(modifier.fillMaxSize().onPreviewKeyEvent { typedKey(it, entry.type, entry.erase) }) {
        SocialFrame(onBack = onBack) { top ->
            val gutter = layout.gutter
            when {
                dual -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = top, start = gutter, end = gutter, bottom = top)
                        .fadingScroll(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically)
                ) {
                    JoinHead(rom.displayName, center = true, big = true, modifier = Modifier.riseIn(0))
                    CodeSlots(code, scale = if (layout.heightCompact) 1.25f else 1.6f, modifier = Modifier.riseIn(1))
                    JoinAction(entry, big = true, modifier = Modifier.riseIn(2))
                }
                layout.isLandscape -> Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = top - 8.dp, start = gutter + 8.dp, end = gutter, bottom = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f).widthIn(max = 320.dp).fadingScroll().padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(if (layout.heightCompact) 14.dp else 20.dp)
                    ) {
                        JoinHead(rom.displayName, center = false, big = false, modifier = Modifier.riseIn(0))
                        CodeSlots(code, scale = if (layout.heightCompact) 0.9f else 1f, modifier = Modifier.riseIn(1))
                        JoinAction(entry, big = false, modifier = Modifier.riseIn(2))
                    }
                    BoxWithConstraints(Modifier.weight(1.6f).widthIn(max = 620.dp).fillMaxHeight().riseIn(2), contentAlignment = Alignment.Center) {
                        EmufiiCodeKeyboard(
                            onKey = entry.type,
                            onErase = entry.erase,
                            canErase = code.isNotEmpty(),
                            eraseLabel = stringResource(R.string.pad_hint_erase),
                            maxHeight = maxHeight,
                            preferred = true
                        )
                    }
                }
                else -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .fadingScroll()
                        // Upright, the status box stands at the foot, under the centred Join pill: kept clear of it.
                        .padding(top = top, start = gutter, end = gutter, bottom = if (layout.isCompact) statusBoxTop() + 12.dp else 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterVertically)
                ) {
                    JoinHead(rom.displayName, center = true, big = false, modifier = Modifier.riseIn(0))
                    CodeSlots(code, modifier = Modifier.riseIn(1))
                    Box(Modifier.widthIn(max = 520.dp).riseIn(2)) {
                        EmufiiCodeKeyboard(
                            onKey = entry.type,
                            onErase = entry.erase,
                            canErase = code.isNotEmpty(),
                            eraseLabel = stringResource(R.string.pad_hint_erase),
                            maxHeight = layout.height * 0.34f,
                            preferred = true,
                            // A phone held upright is short on width and long on room: its keys stand taller, as the rear panel's.
                            keyAspect = if (layout.isCompact) 1.2f else KEY_ASPECT
                        )
                    }
                    JoinAction(entry, big = true, modifier = Modifier.riseIn(3))
                }
            }
        }
    }

    DualPanel {
        PanelFloor {
            CodePad(code, entry, Modifier.align(Alignment.Center))
        }
    }
}

/** The code being typed and what can be done with it, shared by the Join page and the Sessions page's entry. */
internal class CodeEntry(
    val code: String,
    val type: (Char) -> Unit,
    val erase: () -> Unit,
    val submit: () -> Unit,
) {
    val complete: Boolean get() = code.length == CODE_LENGTH
}

/** B erases a box and only leaves once the code is empty; Start joins once it is whole. */
@Composable
internal fun rememberCodeEntry(
    code: String,
    onChange: (String) -> Unit,
    onSubmit: (String) -> Unit,
    busy: Boolean = false,
    /** Off while the rear panel shows the room instead of the keypad: B and Start then belong to the page. */
    active: Boolean = true,
): CodeEntry {
    val entry = CodeEntry(
        code = code,
        type = { c -> if (code.length < CODE_LENGTH && !busy) onChange(code + c) },
        erase = { if (!busy) onChange(code.dropLast(1)) },
        submit = { if (code.length == CODE_LENGTH && !busy) onSubmit(code) },
    )
    NavBack(enabled = active && code.isNotEmpty()) { entry.erase() }
    BackHandler(enabled = active && code.isNotEmpty()) { entry.erase() }
    NavShortcut(NavKey.Start, enabled = active && entry.complete) { entry.submit() }
    return entry
}

/** The keypad and its erase key, sized to the rear panel. */
@Composable
internal fun CodePad(code: String, entry: CodeEntry, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        EmufiiCodeKeyboard(
            onKey = entry.type,
            onErase = entry.erase,
            canErase = code.isNotEmpty(),
            eraseLabel = stringResource(R.string.pad_hint_erase),
            maxHeight = maxHeight,
            preferred = true,
            keyAspect = 1.2f,
            modifier = Modifier.widthIn(max = 900.dp).dialogIn()
        )
    }
}

@Composable
private fun JoinHead(title: String, center: Boolean, big: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Kicker(stringResource(R.string.sessions_join_code), eu.emufii.app.ui.theme.accentUi(), live = false)
        Text(
            title,
            fontSize = if (big) 30.sp else 24.sp,
            lineHeight = if (big) 32.sp else 26.sp,
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = if (center) TextAlign.Center else TextAlign.Start,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            stringResource(R.string.join_code_example),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Join, enabled once six characters are in; the cursor jumps to it then, as a seventh key would be refused. */
@Composable
internal fun JoinAction(entry: CodeEntry, big: Boolean, modifier: Modifier = Modifier, busy: Boolean = false) {
    val complete = entry.complete && !busy
    if (complete) NavLanding(Unit)
    key(complete) {
        Pill(
            label = when {
                complete -> stringResource(R.string.join_action)
                entry.complete -> stringResource(R.string.sessions_joining)
                else -> pluralStringResource(R.plurals.join_code_remaining, CODE_LENGTH - entry.code.length, CODE_LENGTH - entry.code.length)
            },
            onClick = entry.submit,
            tone = Tone.Teal,
            enabled = complete,
            preferred = complete,
            big = big,
            modifier = modifier.widthIn(min = 220.dp)
        )
    }
}

@Composable
internal fun CodeSlots(code: String, modifier: Modifier = Modifier, scale: Float = 1f, caret: Boolean = true) {
    val spoken = stringResource(R.string.sessions_code_typed, code.length, CODE_LENGTH)
    BoxWithConstraints(modifier.semantics { contentDescription = spoken }) {
        // Never wider than its column: at the Thor's width the landscape column squeezed the sixth box.
        val fit = minOf(scale, (maxWidth - 4.dp) / ((46.dp + 8.dp) * CODE_LENGTH + 10.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp * fit),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(CODE_LENGTH) { i ->
                CodeSlot(
                    char = code.getOrNull(i),
                    active = caret && i == code.length && code.length < CODE_LENGTH,
                    scale = fit
                )
                if (i == 2) CodeSeparator(fit)
            }
        }
    }
}

@Composable
private fun CodeSlot(char: Char?, active: Boolean, scale: Float) {
    val dark = LocalEmufiiDarkTheme.current
    val accent = eu.emufii.app.ui.theme.accentUi()
    val shape = RoundedCornerShape(14.dp * scale)
    val edge by animateColorAsState(if (active) accent else Color.Transparent, label = "slot-edge")
    Box(
        modifier = Modifier
            .size(width = 46.dp * scale, height = 58.dp * scale)
            .socket(shape, dark)
            .then(if (char != null) Modifier.background(accent.copy(alpha = 0.10f), shape) else Modifier)
            .border(2.dp, edge, shape),
        contentAlignment = Alignment.Center
    ) {
        if (char != null) {
            key(char) {
                CodeGlyph(
                    char.toString(),
                    style = TextStyle(fontSize = 28.sp * scale, fontWeight = FontWeight.Black, fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        } else if (active) {
            Caret(accent, 28.dp * scale)
        }
    }
}

@Composable
private fun Caret(color: Color, height: Dp) {
    val blink = rememberInfiniteTransition(label = "caret")
    val alpha by blink.animateFloat(
        initialValue = 1f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(600, easing = LinearEasing), RepeatMode.Reverse),
        label = "caret-blink"
    )
    Box(Modifier.size(width = 3.dp, height = height).background(color.copy(alpha = alpha), RoundedCornerShape(2.dp)))
}

@Composable
private fun CodeSeparator(scale: Float) {
    Box(
        modifier = Modifier
            .padding(horizontal = 2.dp)
            .size(width = 10.dp * scale, height = 3.dp * scale)
            .clip(PillShape)
            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
    )
}

/** A hardware keyboard types straight into the boxes; only the keypad's own characters get through. */
internal fun typedKey(event: KeyEvent, type: (Char) -> Unit, erase: () -> Unit): Boolean {
    if (event.type != KeyEventType.KeyDown || event.isCtrlPressed || event.isAltPressed) return false
    if (event.key == Key.Backspace || event.key == Key.Delete) {
        erase()
        return true
    }
    val c = event.utf16CodePoint.toChar().uppercaseChar()
    if (CODE_ROWS.none { row -> row.any { it.first() == c } }) return false
    type(c)
    return true
}
