package eu.emufii.app.ui.components

import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import eu.emufii.app.ui.nav.NavLayer
import eu.emufii.app.ui.nav.NavRingHost
import eu.emufii.app.ui.nav.navRingHost
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.sky.skyTap
import eu.emufii.app.ui.components.CheckIcon
import eu.emufii.app.ui.components.CrossIcon
import eu.emufii.app.ui.components.LensMark
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import eu.emufii.app.R
import eu.emufii.app.ui.theme.liftShadow
import eu.emufii.app.ui.Motion
import eu.emufii.app.library.LibraryLayout
import eu.emufii.app.library.LibrarySort
import eu.emufii.app.ui.theme.CardShape
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.frost
import eu.emufii.app.ui.frostFace
import eu.emufii.app.ui.theme.PlateDark
import eu.emufii.app.ui.theme.PlateLight
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.SolidColor
import eu.emufii.app.ui.theme.PillShape
import eu.emufii.app.ui.theme.SurfaceNames
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme
import eu.emufii.app.ui.theme.plate
import eu.emufii.app.ui.theme.plateColors
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.edgeColor

@Composable
fun SortChip(
    current: LibrarySort,
    onPick: (LibrarySort) -> Unit,
    modifier: Modifier = Modifier,
    onFocused: (Boolean) -> Unit = {}
) {
    var open by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        BankCell(onClick = { open = true }, onFocused = onFocused, label = stringResource(R.string.lib_sort)) {
            val tint = MaterialTheme.colorScheme.onSurface
            Canvas(Modifier.size(21.dp)) { drawSortGlyph(current, tint) }
        }
        ChipMenu(
            expanded = open,
            title = stringResource(R.string.lib_sort),
            onDismiss = { open = false }
        ) {
            LibrarySort.entries.forEach { sort ->
                val selected = sort == current
                TrayMenuRow(
                    label = stringResource(sort.labelRes),
                    onClick = { open = false; onPick(sort) },
                    glyph = { tint -> drawSortGlyph(sort, tint) },
                    landing = LocalMenuLanding.current.takeIf { selected },
                    trailing = {
                        if (selected) CheckIcon(size = 14.dp, color = MaterialTheme.colorScheme.primary)
                        else Spacer(Modifier.size(14.dp))
                    }
                )
            }
        }
    }
}

/** Layout and sort under one cell: a phone's header cannot spare two. */
@Composable
fun ViewChip(
    layout: LibraryLayout,
    onPickLayout: (LibraryLayout) -> Unit,
    sort: LibrarySort,
    onPickSort: (LibrarySort) -> Unit,
    modifier: Modifier = Modifier,
    onFocused: (Boolean) -> Unit = {}
) {
    var open by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        BankCell(onClick = { open = true }, onFocused = onFocused, label = stringResource(R.string.lib_layout)) {
            val tint = MaterialTheme.colorScheme.onSurface
            Canvas(Modifier.size(21.dp)) { drawLayoutGlyph(layout, tint) }
        }
        ChipMenu(
            expanded = open,
            title = stringResource(R.string.lib_layout),
            onDismiss = { open = false }
        ) {
            LibraryLayout.entries.forEach { option ->
                val selected = option == layout
                TrayMenuRow(
                    label = stringResource(option.labelRes),
                    onClick = { open = false; onPickLayout(option) },
                    glyph = { tint -> drawLayoutGlyph(option, tint) },
                    landing = LocalMenuLanding.current.takeIf { selected },
                    trailing = {
                        if (selected) CheckIcon(size = 14.dp, color = MaterialTheme.colorScheme.primary)
                        else Spacer(Modifier.size(14.dp))
                    }
                )
            }
            Text(
                stringResource(R.string.lib_sort),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 6.dp)
            )
            LibrarySort.entries.forEach { option ->
                val selected = option == sort
                TrayMenuRow(
                    label = stringResource(option.labelRes),
                    onClick = { open = false; onPickSort(option) },
                    glyph = { tint -> drawSortGlyph(option, tint) },
                    trailing = {
                        if (selected) CheckIcon(size = 14.dp, color = MaterialTheme.colorScheme.primary)
                        else Spacer(Modifier.size(14.dp))
                    }
                )
            }
        }
    }
}

@Composable
fun AddGamesChip(onClick: () -> Unit) {
    BankCell(onClick = onClick, label = stringResource(R.string.library_add_games)) {
        eu.emufii.app.ui.screens.library.AddGamesMark(21.dp, MaterialTheme.colorScheme.onSurface)
    }
}

internal fun DrawScope.drawFolderGlyph(color: Color) {
    val s = size.minDimension
    val path = Path().apply {
        moveTo(s * 0.08f, s * 0.80f)
        lineTo(s * 0.08f, s * 0.22f)
        lineTo(s * 0.38f, s * 0.22f)
        lineTo(s * 0.48f, s * 0.34f)
        lineTo(s * 0.92f, s * 0.34f)
        lineTo(s * 0.92f, s * 0.80f)
        close()
    }
    drawPath(path, color, style = Stroke(width = s * 0.10f, cap = StrokeCap.Round))
}

internal val LibraryLayout.labelRes: Int
    get() = when (this) {
        LibraryLayout.GRID -> R.string.lib_layout_grid
        LibraryLayout.CAROUSEL -> R.string.library_layout_scene
        LibraryLayout.LIST -> R.string.lib_layout_list
    }

internal val LibrarySort.labelRes: Int
    get() = when (this) {
        LibrarySort.NAME -> R.string.lib_sort_name
        LibrarySort.RECENT -> R.string.lib_sort_recent
        LibrarySort.PLAYED -> R.string.lib_sort_played
        LibrarySort.MOST_PLAYED -> R.string.lib_sort_most_played
        LibrarySort.MANUAL -> R.string.lib_sort_manual
        LibrarySort.CONSOLE -> R.string.lib_sort_console
    }

private val LocalMenuLanding = compositionLocalOf<FocusRequester?> { null }

@Composable
private fun ChipMenu(
    expanded: Boolean,
    title: String,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    val dark = LocalEmufiiDarkTheme.current
    val surface = if (dark) PlateDark else PlateLight

    var present by remember { mutableStateOf(false) }
    LaunchedEffect(expanded) { if (expanded) present = true }
    if (!present) return

    Popup(
        popupPositionProvider = BelowChip,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true)
    ) {
        NavLayer(onBack = onDismiss) {
        var appeared by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { appeared = true }
        val opening = expanded && appeared

        val openSpec = Motion.morph<Float>()
        val closeSpec = Motion.exit<Float>()
        val reveal by animateFloatAsState(
            targetValue = if (opening) 1f else 0f,
            animationSpec = if (opening) openSpec else closeSpec,
            finishedListener = { if (!opening) present = false },
            label = "chip-menu-reveal"
        )

        val landing = remember { FocusRequester() }

        eu.emufii.app.ui.PopupGlass({ reveal }) {
        val shape = CardShape
        val frost = frost()
        Column(
            modifier = Modifier
                .graphicsLayer {
                    alpha = (reveal * 1.8f).coerceAtMost(1f)
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    translationY = (1f - reveal) * (-10.dp.toPx())
                }
                // Clip the drawing, not the layout, or the window slides every frame.
                .drawWithContent {
                    clipRect(bottom = size.height * reveal) {
                        this@drawWithContent.drawContent()
                    }
                }
                .width(210.dp)
                .liftShadow(
                    shape, 16.dp, dark, LocalEmufiiOledTheme.current && dark,
                    fade = { (reveal * 1.8f).coerceAtMost(1f) }
                )
                .then(if (frost == null) Modifier.clip(shape).background(surface) else Modifier.frostFace(frost, shape))
                .padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 6.dp)
            )
            CompositionLocalProvider(LocalMenuLanding provides landing) { content() }
        }
        }
        }
    }
}

private object BelowChip : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset {
        val gap = 10
        val x = anchorBounds.left
        val y = anchorBounds.bottom + gap
        return IntOffset(
            x.coerceIn(gap, (windowSize.width - popupContentSize.width - gap).coerceAtLeast(gap)),
            y.coerceIn(gap, (windowSize.height - popupContentSize.height - gap).coerceAtLeast(gap))
        )
    }
}

internal fun DrawScope.drawLayoutGlyph(layout: LibraryLayout, color: Color) {
    val s = size.minDimension
    when (layout) {
        LibraryLayout.GRID -> {
            // At this size a 1 px outline on a 7 px cell closes up into a blob.
            val cell = s * 0.40f
            val gapv = s * 0.20f
            listOf(0f to 0f, (cell + gapv) to 0f, 0f to (cell + gapv), (cell + gapv) to (cell + gapv))
                .forEach { (x, y) ->
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(x, y),
                        size = Size(cell, cell),
                        cornerRadius = CornerRadius(s * 0.09f)
                    )
                }
        }

        LibraryLayout.CAROUSEL -> {
            val cardW = s * 0.46f
            val sideW = s * 0.16f
            drawRoundRect(
                color = color.copy(alpha = 0.35f),
                topLeft = Offset(0f, s * 0.24f),
                size = Size(sideW, s * 0.52f),
                cornerRadius = CornerRadius(s * 0.06f)
            )
            drawRoundRect(
                color = color,
                topLeft = Offset((s - cardW) / 2f, s * 0.12f),
                size = Size(cardW, s * 0.76f),
                cornerRadius = CornerRadius(s * 0.10f)
            )
            drawRoundRect(
                color = color.copy(alpha = 0.35f),
                topLeft = Offset(s - sideW, s * 0.24f),
                size = Size(sideW, s * 0.52f),
                cornerRadius = CornerRadius(s * 0.06f)
            )
        }

        LibraryLayout.LIST -> {
            val rowH = s * 0.20f
            repeat(3) { i ->
                val y = i * (rowH + s * 0.14f)
                drawRoundRect(
                    color = color,
                    topLeft = Offset(0f, y),
                    size = Size(rowH, rowH),
                    cornerRadius = CornerRadius(s * 0.05f)
                )
                drawRoundRect(
                    color = color,
                    topLeft = Offset(rowH + s * 0.14f, y + rowH * 0.28f),
                    size = Size(s - rowH - s * 0.14f, rowH * 0.44f),
                    cornerRadius = CornerRadius(rowH * 0.22f)
                )
            }
        }
    }
}

internal fun DrawScope.drawSortGlyph(sort: LibrarySort, color: Color) {
    val s = size.minDimension
    val stroke = Stroke(width = s * 0.11f, cap = StrokeCap.Round)

    fun bars(widths: List<Float>, right: Float) {
        widths.forEachIndexed { i, w ->
            val y = s * (0.22f + i * 0.28f)
            drawLine(
                color,
                start = Offset(s * 0.06f, y),
                end = Offset(s * 0.06f + (right - s * 0.06f) * w, y),
                strokeWidth = s * 0.11f,
                cap = StrokeCap.Round
            )
        }
    }

    when (sort) {
        LibrarySort.NAME -> bars(listOf(1f, 0.68f, 0.36f), s * 0.94f)

        LibrarySort.PLAYED -> {
            bars(listOf(1f, 0.66f, 0.32f), s * 0.56f)
            val play = androidx.compose.ui.graphics.Path().apply {
                moveTo(s * 0.62f, s * 0.54f)
                lineTo(s * 0.62f, s * 0.94f)
                lineTo(s * 0.96f, s * 0.74f)
                close()
            }
            drawPath(play, color)
        }

        LibrarySort.MOST_PLAYED -> {
            // Tallest first: the bars stand up, ranked.
            listOf(0.92f, 0.66f, 0.42f).forEachIndexed { i, h ->
                val x = s * (0.2f + i * 0.3f)
                drawLine(color, start = Offset(x, s * 0.94f), end = Offset(x, s * (0.94f - h * 0.86f)), strokeWidth = s * 0.14f, cap = StrokeCap.Round)
            }
        }

        LibrarySort.MANUAL -> {
            bars(listOf(1f, 1f, 1f), s * 0.6f)
            val x = s * 0.82f
            drawLine(color, start = Offset(x, s * 0.12f), end = Offset(x, s * 0.88f), strokeWidth = s * 0.10f, cap = StrokeCap.Round)
            drawLine(color, start = Offset(x, s * 0.12f), end = Offset(x - s * 0.12f, s * 0.26f), strokeWidth = s * 0.10f, cap = StrokeCap.Round)
            drawLine(color, start = Offset(x, s * 0.12f), end = Offset(x + s * 0.12f, s * 0.26f), strokeWidth = s * 0.10f, cap = StrokeCap.Round)
            drawLine(color, start = Offset(x, s * 0.88f), end = Offset(x - s * 0.12f, s * 0.74f), strokeWidth = s * 0.10f, cap = StrokeCap.Round)
            drawLine(color, start = Offset(x, s * 0.88f), end = Offset(x + s * 0.12f, s * 0.74f), strokeWidth = s * 0.10f, cap = StrokeCap.Round)
        }

        LibrarySort.RECENT -> {
            bars(listOf(1f, 0.66f, 0.32f), s * 0.56f)
            val c = Offset(s * 0.76f, s * 0.74f)
            val r = s * 0.21f
            drawCircle(color, radius = r, center = c, style = stroke)
            drawLine(
                color,
                start = c,
                end = Offset(c.x, c.y - r * 0.55f),
                strokeWidth = s * 0.10f,
                cap = StrokeCap.Round
            )
            drawLine(
                color,
                start = c,
                end = Offset(c.x + r * 0.5f, c.y),
                strokeWidth = s * 0.10f,
                cap = StrokeCap.Round
            )
        }

        LibrarySort.CONSOLE -> {
            val path = Path().apply {
                moveTo(s * 0.08f, s * 0.80f)
                lineTo(s * 0.08f, s * 0.26f)
                lineTo(s * 0.40f, s * 0.26f)
                lineTo(s * 0.50f, s * 0.40f)
                lineTo(s * 0.92f, s * 0.40f)
                lineTo(s * 0.92f, s * 0.80f)
                close()
            }
            drawPath(path, color, style = stroke)
        }
    }
}

val SEARCH_WIDTH = 430.dp

@Composable
fun SearchChip(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: (Boolean) -> Unit = {}
) {
    BankCell(onClick = onClick, modifier = modifier, onFocused = onFocused, label = stringResource(R.string.lib_search)) {
        val tint = MaterialTheme.colorScheme.onSurface
        LensMark(size = 21.dp, color = tint)
    }
}

@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onClose: () -> Unit,
    onTap: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val dark = LocalEmufiiDarkTheme.current
    val field = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        runCatching { field.requestFocus() }
        keyboard?.show()
    }
    val pill = remember { NavRingHost() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .heightIn(min = 44.dp)
            .widthIn(max = SEARCH_WIDTH)
            .navRingHost(pill)
            .then(
                run {
                    Modifier.plate(
                        PillShape,
                        dark,
                        LocalEmufiiOledTheme.current,
                        lift = 3.dp,
                        fill = plateColors(dark, LocalEmufiiOledTheme.current && dark).first().takeIf { frost(SurfaceNames.PLATE)?.pane == null }
                    )
                }
            )
            .padding(start = 14.dp, end = 6.dp)
    ) {
        val tint = MaterialTheme.colorScheme.onSurface
        val raise = Modifier.tap(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = {
                runCatching { field.requestFocus() }
                keyboard?.show()
                onTap()
            }
        )
        LensMark(size = 19.dp, color = tint, modifier = raise)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            // Search closes the keyboard, not the search: the list filters on every keystroke.
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = tint),
            cursorBrush = SolidColor(tint),
            modifier = Modifier.weight(1f).navTarget(preferred = true, shape = PillShape, ringHost = pill).focusRequester(field).then(raise)
        ) {
            if (value.isEmpty()) {
                Text(
                    stringResource(R.string.lib_search_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            it()
        }
        // The area grows, the glyph does not: 32 dp is what a 36 dp bar allows.
        Box(
            modifier = Modifier
                .size(32.dp)
                .tap(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClose
                ),
            contentAlignment = Alignment.Center
        ) {
            CrossIcon(size = 18.dp, color = tint)
        }
    }
}

@Composable
fun ToolBank(content: @Composable () -> Unit) {
    val dark = LocalEmufiiDarkTheme.current
    Row(
        modifier = Modifier
            .then(
                run {
                    Modifier.plate(
                        shape = PillShape,
                        dark = dark,
                        oled = LocalEmufiiOledTheme.current,
                        lift = 3.dp,
                        fill = plateColors(dark, LocalEmufiiOledTheme.current && dark).first().takeIf { frost(SurfaceNames.PLATE)?.pane == null }
                    )
                }
            )
            // The plate clips: this margin keeps the cursor glow from being cut square.
            .padding(BANK_MARGIN),
        verticalAlignment = Alignment.CenterVertically
    ) { content() }
}

@Composable
fun BankSeam() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(22.dp)
            .background(edgeColor(LocalEmufiiDarkTheme.current, LocalEmufiiOledTheme.current))
    )
}

@Composable
private fun BankCell(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") onFocused: (Boolean) -> Unit = {},
    label: String? = null,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .size(width = CELL_WIDTH, height = CELL_HEIGHT)
            .then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier)
            .skyTap(CellShape, name = label, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}

private val CELL_WIDTH = 52.dp
private val CELL_HEIGHT = 48.dp

private val BANK_MARGIN = 2.dp

private val CURSOR_INSET = 1.dp

private val CellShape = RoundedCornerShape(percent = 50)
