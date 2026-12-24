package eu.emufii.app.meet

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.CONFIRM_KEYS
import eu.emufii.app.ui.nav.Nav
import eu.emufii.app.ui.nav.NavBack
import eu.emufii.app.ui.nav.NavDir
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.nav.rememberListNavOwner
import eu.emufii.app.ui.screens.library.CardHeader
import eu.emufii.app.ui.screens.library.CardLine
import eu.emufii.app.ui.screens.library.CardRow
import eu.emufii.app.ui.screens.library.CoverArt
import eu.emufii.app.ui.screens.library.PopupHeader
import eu.emufii.app.ui.screens.library.PopupTokens
import eu.emufii.app.ui.screens.library.wellInk
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.screens.settings.drawSettingGlyph
import eu.emufii.app.ui.sky.friends.Glyphs
import eu.emufii.app.ui.sky.skyTap
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.accentUi
import org.json.JSONObject

@Composable
internal fun MeetHeading(game: JSONObject, tag: String, rom: Rom? = null) {
    val sub = listOf(rom?.console?.label ?: game.text("platform").uppercase(), tag)
        .filter(String::isNotBlank).joinToString("  ·  ")
    if (rom != null) {
        CardHeader(rom, game.text("title")) { Caption(sub) }
    } else {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(game.text("title"), fontSize = 19.sp, lineHeight = 22.sp, fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Caption(sub)
        }
    }
}

@Composable
internal fun Caption(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, fontSize = 12.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun Line(text: String, modifier: Modifier = Modifier, ink: Color = MaterialTheme.colorScheme.onSurface) {
    Text(text, modifier, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, color = ink)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MeetField(
    text: String, @StringRes hint: Int, modifier: Modifier = Modifier,
    glyph: SettingGlyph = SettingGlyph.Search, onChange: (String) -> Unit
) {
    var editing by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val colors = MaterialTheme.colorScheme
    val label = stringResource(hint)
    val clear = stringResource(R.string.meet_clear)
    val shape = if (glyph == SettingGlyph.Search) CircleShape else RoundedCornerShape(PopupTokens.itemCorner)
    val activate = if (editing) Modifier.navTarget(preferred = true, shape = shape)
        else Modifier.skyTap(shape) { editing = true }
    Row(modifier.fillMaxWidth().heightIn(min = 42.dp).then(activate).background(wellInk(), shape)
        .padding(start = 14.dp, end = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(17.dp)) { drawSettingGlyph(glyph, colors.onSurfaceVariant) }
        Box(Modifier.weight(1f)) {
            if (text.isEmpty() || !editing) {
                Text(text.ifEmpty { label }, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    color = if (text.isEmpty()) colors.onSurfaceVariant else colors.onSurface,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (editing) {
                fun done() { keyboard?.hide(); editing = false }
                NavBack { done() }
                LaunchedEffect(Unit) { focus.requestFocus(); keyboard?.show() }
                val visible = WindowInsets.isImeVisible
                var opened by remember { mutableStateOf(false) }
                LaunchedEffect(visible) {
                    if (visible) opened = true else if (opened) editing = false
                }
                BasicTextField(
                    value = text, onValueChange = onChange, singleLine = true,
                    cursorBrush = SolidColor(accentUi()),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface, fontWeight = FontWeight.Bold),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { done() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus)
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (event.key) {
                                Key.DirectionDown, Key.DirectionUp -> {
                                    done()
                                    Nav.move(if (event.key == Key.DirectionDown) NavDir.Down else NavDir.Up)
                                    true
                                }
                                in CONFIRM_KEYS -> { done(); true }
                                else -> false
                            }
                        }.semantics { contentDescription = label }
                )
            }
        }
        if (text.isNotEmpty()) Box(Modifier.size(34.dp).clip(CircleShape)
            .semantics { contentDescription = clear }.tap(role = Role.Button) { onChange("") },
            contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(15.dp)) { Glyphs.cross(this, colors.onSurfaceVariant) }
        }
    }
}

@Composable
internal fun MeetGroup(
    @StringRes label: Int, glyph: DrawScope.(Color) -> Unit, expanded: Boolean, toggle: () -> Unit,
    summary: String? = null, content: @Composable ColumnScope.() -> Unit
) {
    val reveal = remember { BringIntoViewRequester() }
    Column(Modifier.fillMaxWidth().bringIntoViewRequester(reveal), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        CardLine(stringResource(label), glyph, toggle, enabled = true, plain = true, sub = summary, trailing = {
            val ink = MaterialTheme.colorScheme.onSurfaceVariant
            Canvas(Modifier.padding(end = 8.dp).size(12.dp, 7.dp)) {
                val tip = if (expanded) 0f else size.height
                val path = Path().apply {
                    moveTo(0f, size.height - tip)
                    lineTo(size.width / 2f, tip)
                    lineTo(size.width, size.height - tip)
                }
                drawPath(path, ink, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        })
        if (expanded) {
            content()
            LaunchedEffect(Unit) {
                withFrameNanos { }
                reveal.bringIntoView()
            }
        }
    }
}

private val platforms = setOf("3ds", "ds", "switch", "psp", "ps2", "gamecube", "wii", "nes", "snes", "n64")

@Composable
internal fun ColumnScope.GamePicker(library: List<Rom>, @StringRes title: Int, onPick: (Rom) -> Unit) {
    var query by remember { mutableStateOf("") }
    val games = remember(library) {
        library.filter { it.console.wireName in platforms }.sortedBy { it.displayName.lowercase() }
    }
    val choices = remember(games, query) {
        val term = query.trim()
        games.filter { it.displayName.contains(term, true) || it.console.label.contains(term, true) ||
            it.sessionId?.contains(term, true) == true }
    }
    PopupHeader(stringResource(title), choices.size.toString())
    MeetField(query, R.string.meet_search) { query = it }
    if (choices.isEmpty()) {
        Caption(stringResource(R.string.meet_no_games), Modifier.padding(vertical = 12.dp))
        return
    }
    val list = rememberLazyListState()
    var index by remember(choices) { mutableIntStateOf(0) }
    LaunchedEffect(query) { list.scrollToItem(0) }
    val owner = rememberListNavOwner(list, choices.size, index, { index = it },
        onActivate = { choices.getOrNull(index)?.let(onPick) }, margin = 6.dp)
    val shape = RoundedCornerShape(PopupTokens.itemCorner)
    LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 410.dp)
        .navTarget(owner = owner, preferred = true, shape = shape), state = list,
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        itemsIndexed(choices, key = { _, rom -> rom.libraryKey }) { i, rom ->
            CardRow(rom.displayName, Modifier.clip(shape).tap(role = Role.Button) {
                index = i
                onPick(rom)
            }, sub = listOfNotNull(rom.console.label, rom.sessionId?.takeIf(String::isNotBlank)).joinToString("  ·  "),
                leading = { CoverArt(rom, Modifier.size(44.dp), RoundedCornerShape(8.dp), 15.sp) },
                trailing = {
                    Text("›", Modifier.padding(end = 8.dp), fontSize = 18.sp,
                        fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                })
        }
    }
}
