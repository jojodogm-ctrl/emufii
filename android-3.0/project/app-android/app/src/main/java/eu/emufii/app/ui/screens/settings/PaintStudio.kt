package eu.emufii.app.ui.screens.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush as Gradient
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import eu.emufii.app.ui.FrostKind
import eu.emufii.app.ui.frostFace
import eu.emufii.app.ui.frostOver
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.onAccentUi
import eu.emufii.app.ui.wallpaper.rememberClipPlayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import eu.emufii.app.R
import eu.emufii.app.theme.*
import eu.emufii.app.ui.screens.music.MusicCover
import eu.emufii.app.ui.wallpaper.ArtScenePreview
import eu.emufii.app.ui.wallpaper.ModelArt
import eu.emufii.app.ui.wallpaper.SavedStrip
import kotlin.math.abs
import kotlin.math.roundToInt
import eu.emufii.app.gameart.wavePreview
import eu.emufii.app.ui.Motion
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.wallpaper.ClipPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

private val corner = RoundedCornerShape(18.dp)
private val ink @Composable get() = MaterialTheme.colorScheme.onSurface
private val mint @Composable get() = accentUi()
private val tile @Composable get() = ink.copy(alpha = 0.065f)

@Composable
private fun Tool(icon: SettingGlyph, name: String, active: Boolean = false, mirror: Boolean = false, click: () -> Unit) {
    val tint by animateColorAsState(if (active) mint else Color.Transparent)
    Box(Modifier.size(39.dp).clip(RoundedCornerShape(14.dp)).background(tint)
        .semantics { contentDescription = name }.clickable(onClick = click), contentAlignment = Alignment.Center) {
        SettingGlyphIcon(icon, if (active) onAccentUi() else ink, Modifier.graphicsLayer { scaleX = if (mirror) -1f else 1f }, size = 21.dp)
    }
}

private fun shade(alpha: Float) =
    Gradient.verticalGradient(0f to Color.Transparent, 0.08f to Color.Black.copy(alpha = alpha))

private enum class Brush(val label: Int) { Badge(R.string.badge_place), Paint(R.string.paint_draw), Move(R.string.paint_move), Erase(R.string.paint_erase) }

@Composable
private fun Chip(text: String, on: Boolean = false, click: () -> Unit) {
    val tint by animateColorAsState(if (on) mint else tile)
    Box(Modifier.clip(corner).background(tint).clickable(onClick = click)
        .heightIn(min = 35.dp).padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
        Text(text, color = if (on) onAccentUi() else ink, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
            lineHeight = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Strip(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(5.dp), Alignment.CenterVertically, content)
}

@Composable
private fun Swatch(
    store: ThemeArtStore, item: ThemeArtAsset, active: Boolean, playing: Boolean,
    drag: (Offset?) -> Unit, drop: (Offset) -> Unit, click: () -> Unit,
) {
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val onDrag by rememberUpdatedState(drag)
    val onDrop by rememberUpdatedState(drop)
    val file = store.picture(item)
    val zoom by animateFloatAsState(if (active) 1f else 0.9f)
    val shape = RoundedCornerShape(14.dp)
    Box(Modifier.size(46.dp).scale(zoom).clip(shape).background(if (active) mint.copy(alpha = 0.18f) else tile)
        .border(2.dp, if (active) mint else Color.Transparent, shape).semantics { contentDescription = item.label }
        .onGloballyPositioned { coords = it }
        .pointerInput(item.id) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                var held = false
                try {
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                        if (change.isConsumed) break
                        val delta = change.position - down.position
                        if (!held && abs(delta.x) > viewConfiguration.touchSlop && abs(delta.x) > abs(delta.y)) break
                        if (delta.y > viewConfiguration.touchSlop) held = true
                        if (held) {
                            change.consume()
                            val point = coords?.localToRoot(change.position) ?: break
                            if (change.pressed) onDrag(point) else onDrop(point)
                        }
                        if (!change.pressed) break
                    }
                } finally {
                    if (held) onDrag(null)
                }
            }
        }
        .clickable(onClickLabel = item.label, onClick = click).padding(5.dp)) {
        when {
            item.ext == "wav" -> {
                val pulse by animateFloatAsState(if (playing) 1.24f else 1f)
                SettingGlyphIcon(SettingGlyph.Sound, mint, Modifier.align(Alignment.Center).scale(pulse))
            }
            item.ext == "obj" -> ModelArt(file, Modifier.fillMaxSize())
            item.ticks.isNotEmpty() -> SavedStrip(file, item.ticks, Modifier.fillMaxSize(), active && rememberAnimationsEnabled())
            else -> AsyncImage(file, item.label, Modifier.fillMaxSize())
        }
    }
}

@Composable
internal fun PaintStudio(host: SettingsHost, close: () -> Unit) {
    val theme = assetTheme()
    val store = remember { ThemeArtStore.get(host.context) }
    val project = remember { store.project.value }
    val original = remember { project.layers.filter { it.theme == theme } }
    val art = project.assets
    val player = rememberClipPlayer()
    val moving = rememberAnimationsEnabled()
    fun listen(item: ThemeArtAsset) {
        player.play(store.picture(item))
    }
    var sounds by remember { mutableStateOf(false) }
    var surprise by remember { mutableStateOf<ThemeArtAsset?>(null) }
    var album by remember { mutableStateOf<String?>(null) }
    var pinnedOnly by remember { mutableStateOf(false) }
    var board by remember { mutableStateOf(Rect.Zero) }
    var carried by remember { mutableStateOf<ThemeArtAsset?>(null) }
    var finger by remember { mutableStateOf(Offset.Zero) }
    var landed by remember { mutableStateOf<String?>(null) }
    val prefs = remember { host.context.getSharedPreferences("paint_palette", 0) }
    var pins by remember { mutableStateOf(prefs.getString("pins", null)?.split(',')?.filter { project.asset(it) != null }
        ?: art.take(6).map { it.id }) }
    var assetId by remember { mutableStateOf(pins.firstOrNull()) }
    var bank by remember { mutableStateOf(pins.isEmpty()) }
    var rules by remember { mutableStateOf(false) }
    var grid by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var screen by remember { mutableStateOf(ArtScreen.Main) }
    var surface by remember { mutableStateOf(ArtSurface.Foreground) }
    var tool by remember { mutableStateOf(Brush.Badge) }
    var layers by remember { mutableStateOf(original) }
    var selected by remember { mutableStateOf<String?>(null) }
    var size by remember { mutableFloatStateOf(0.12f) }
    var replay by remember { mutableIntStateOf(0) }
    var scoped by remember { mutableStateOf(false) }
    val games = rememberGames(host)
    var gameIndex by remember(games) { mutableIntStateOf(games.indexOfFirst { it.preferenceKey == host.sample?.preferenceKey }.coerceAtLeast(0)) }
    val game = games.getOrNull(gameIndex) ?: host.sample
    val undo = remember { mutableStateListOf<List<ThemeArtLayer>>() }
    val redo = remember { mutableStateListOf<List<ThemeArtLayer>>() }
    val scope = rememberCoroutineScope()
    val visible = layers.filter { it.screen == screen && (it.game == null || it.game == game?.preferenceKey) &&
        (it.surface == surface || it.surface == ArtSurface.Background ||
            it.surface == ArtSurface.Foreground && surface == ArtSurface.Background) }
        .sortedWith(compareBy({ it.surface.ordinal }, { it.order }))
    val editable = visible.filter { it.surface == surface }
    val focus = editable.find { it.id == selected }
    val asset = assetId?.let(project::asset)
    var brush by remember { mutableStateOf(ThemeArtLayer("", theme, trigger = ArtTrigger.Enter)) }
    var presets by remember { mutableStateOf(prefs.getStringSet("effects", emptySet()).orEmpty().toList().sorted()) }
    val audio = asset?.ext == "wav"
    var cue by remember { mutableStateOf(ThemeArtLayer("", theme, trigger = ArtTrigger.Touch, scale = 0.18f)) }
    val subject = focus ?: (if (audio) cue else brush).copy(surface = surface, screen = screen)
    val chosen = project.asset(subject.asset) ?: asset
    val soundOnly = chosen?.ext == "wav"
    fun rememberChange(before: List<ThemeArtLayer>) {
        if (before == layers) return
        if (undo.size >= 40) undo.removeAt(0)
        undo.add(before)
        redo.clear()
    }
    fun update(next: ThemeArtLayer) {
        if (focus == null) {
            if (audio) cue = next else brush = next
        } else {
            val before = layers
            layers = layers.map { if (it.id == focus.id) next else it }
            rememberChange(before)
        }
    }
    fun reset() {
        replay = 0
        selected = null
    }
    fun put(item: ThemeArtAsset, x: Float, y: Float) {
        val sound = item.ext == "wav"
        val layer = (if (sound) cue else brush).copy(
            id = java.util.UUID.randomUUID().toString(), asset = item.id, label = item.label,
            x = x, y = y, screen = screen, surface = surface, scale = size,
            sound = if (sound) item.id else brush.sound, game = if (scoped) game?.preferenceKey else null,
        ).compatibleWith(item)
        if (sound) listen(item)
        layers = layers + layer
        selected = layer.id
    }
    fun drop(item: ThemeArtAsset, position: Offset) {
        val at = board.badgePoint(position, size, grid) ?: return
        val before = layers
        tool = Brush.Badge
        assetId = item.id
        replay = 0
        bank = false
        put(item, at.x, at.y)
        landed = selected
        rememberChange(before)
    }
    fun take(item: ThemeArtAsset) {
        assetId = item.id
        surprise = null
        bank = false
        tool = Brush.Badge
        reset()
    }
    fun leave() {
        when {
            saving -> Unit
            confirm -> confirm = false
            surprise != null -> surprise = null
            bank -> bank = false
            rules -> rules = false
            layers != original -> confirm = true
            else -> close()
        }
    }
    Dialog(onDismissRequest = ::leave, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        val pane = rememberLayerBackdrop()
        val frost = Modifier.frostFace(frostOver(pane, FrostKind.Menu), corner)
        val accent = mint
        Box(Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.fillMaxSize().layerBackdrop(pane).background(MaterialTheme.colorScheme.surface)) {
                HeroPreview(true, game, false, maxWidth / 2, maxHeight / 3, Modifier.fillMaxSize().blur(30.dp))
                Box(Modifier.fillMaxSize().background(Gradient.linearGradient(listOf(
                    accent.copy(alpha = 0.28f), Color.Transparent, Color(0x55758bfa)))))
            }
            Column(Modifier.fillMaxSize().padding(10.dp), Arrangement.spacedBy(7.dp)) {
                Row(frost.fillMaxWidth().padding(5.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Chip("×") { leave() }
                    Tool(SettingGlyph.Grid, stringResource(R.string.asset_bank), bank) { surprise = null; bank = !bank }
                    Text(stringResource(R.string.paint_palette), color = ink, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Box(Modifier.weight(1f)) {
                        Strip {
                            pins.mapNotNull(project::asset).forEach { item ->
                                Swatch(store, item, assetId == item.id, player.playing == store.picture(item),
                                    drag = { point ->
                                        carried = if (point == null) null else item
                                        if (point != null) {
                                            finger = point
                                            surprise = null
                                            bank = false
                                        }
                                    }, drop = { drop(item, it) }) {
                                    if (item.ext == "wav") listen(item)
                                    assetId = item.id
                                    if (tool != Brush.Paint) tool = Brush.Badge
                                    bank = false
                                    surprise = null
                                    reset()
                                }
                            }
                        }
                    }
                    Tool(SettingGlyph.Eye, stringResource(R.string.rack_preview), replay > 0) { replay = if (replay > 0) 0 else 1 }
                    Chip(stringResource(R.string.settings_entry_save), true) {
                        if (!saving) {
                            saving = true
                            scope.launch {
                                if (store.saveCanvas(theme, original, layers)) close() else failed = true
                                saving = false
                            }
                        }
                    }
                }
                if (confirm || failed) Strip {
                    if (failed) Chip(stringResource(R.string.asset_save_failed)) { failed = false }
                    Chip(stringResource(R.string.common_cancel)) { confirm = false; failed = false }
                    Chip(stringResource(R.string.paint_discard)) { close() }
                }
                Row(frost.align(Alignment.CenterHorizontally).padding(4.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(4.dp)) {
                    Tool(if (screen == ArtScreen.Main) SettingGlyph.Screen else SettingGlyph.Handheld, stringResource(screen.label)) { screen = if (screen == ArtScreen.Main) ArtScreen.Panel else ArtScreen.Main; reset() }
                    ArtSurface.entries.forEach { page ->
                        Chip(stringResource(when (page) {
                            ArtSurface.Background -> R.string.paint_back
                            ArtSurface.Foreground -> R.string.paint_front
                            else -> page.label
                        }), page == surface) { surface = page; reset() }
                    }
                    if (games.isNotEmpty()) {
                        Chip("‹") { gameIndex = (gameIndex - 1).mod(games.size); reset() }
                        Chip(game?.displayName.orEmpty().let { if (it.length > 23) it.take(22) + "…" else it } + "  ›") { gameIndex = (gameIndex + 1).mod(games.size); reset() }
                        Chip(stringResource(if (scoped) R.string.paint_game else R.string.asset_all), scoped) { scoped = !scoped; reset() }
                    }
                }
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Column(frost.align(Alignment.CenterVertically).padding(4.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(4.dp)) {
                        Brush.entries.forEach { mode ->
                            Tool(when (mode) {
                                Brush.Badge -> SettingGlyph.Heart
                                Brush.Paint -> SettingGlyph.Brush
                                Brush.Move -> SettingGlyph.Layout
                                Brush.Erase -> SettingGlyph.Trash
                            }, stringResource(mode.label), tool == mode) { tool = mode; reset() }
                        }
                        Tool(SettingGlyph.Grid, stringResource(R.string.paint_grid), grid) { grid = !grid }
                        Tool(SettingGlyph.Refresh, stringResource(R.string.asset_undo), mirror = true) {
                            if (undo.isNotEmpty()) { redo.add(layers); layers = undo.removeAt(undo.lastIndex); reset() }
                        }
                        Tool(SettingGlyph.Refresh, stringResource(R.string.asset_redo)) {
                            if (redo.isNotEmpty()) { undo.add(layers); layers = redo.removeAt(redo.lastIndex); reset() }
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        val ratio = if (screen == ArtScreen.Main) 16f / 9f else 1240f / 1080f
                        val current by rememberUpdatedState(editable)
                        val selectedSize = size
                        BoxWithConstraints(Modifier.aspectRatio(ratio).border(1.dp, Color.White.copy(alpha = 0.55f), corner).clip(corner).background(tile)
                            .onGloballyPositioned { board = it.boundsInRoot() }
                            .pointerInput(screen, surface, game, tool, assetId, grid, scoped, size, brush, cue, replay) {
                                if (replay > 0) return@pointerInput
                                awaitEachGesture {
                                    val first = awaitFirstDown()
                                    if (tool == Brush.Badge) {
                                        if (asset == null) {
                                            bank = true
                                            return@awaitEachGesture
                                        }
                                        first.consume()
                                        carried = asset
                                        finger = board.topLeft + first.position
                                        try {
                                            while (true) {
                                                val change = awaitPointerEvent().changes.firstOrNull { it.id == first.id } ?: break
                                                if (change.isConsumed) break
                                                change.consume()
                                                finger = board.topLeft + change.position
                                                if (!change.pressed) {
                                                    drop(asset, finger)
                                                    break
                                                }
                                            }
                                        } finally {
                                            carried = null
                                        }
                                        return@awaitEachGesture
                                    }
                                    val before = layers
                                    val width = this.size.width.toFloat()
                                    val height = this.size.height.toFloat()
                                    val side = minOf(width, height)
                                    val spacing = side * selectedSize
                                    var last: Offset? = null
                                    var moving: String? = null
                                    fun stamp(pos: Offset) {
                                        val px = if (grid) (pos.x / spacing).roundToInt() * spacing else pos.x
                                        val py = if (grid) (pos.y / spacing).roundToInt() * spacing else pos.y
                                        val x = (px / width).coerceIn(0f, 1f)
                                        val y = (py / height).coerceIn(0f, 1f)
                                        fun hit() = current.lastOrNull {
                                            it.fill || abs(it.x - x) * width <= side * it.scale / 2 &&
                                                abs(it.y - y) * height <= side * it.scale / 2
                                        }
                                        when (tool) {
                                            Brush.Badge -> Unit
                                            Brush.Paint -> if (asset != null && (last == null ||
                                                (Offset(px, py) - last!!).getDistance() >= spacing * 0.85f)) {
                                                if (audio && last != null) return
                                                put(asset, x, y)
                                                last = Offset(px, py)
                                            }
                                            Brush.Move -> {
                                                if (last == null) moving = hit()?.id
                                                selected = moving
                                                if (moving != null && last != null) layers = layers.map {
                                                    if (it.id == moving) it.copy(x = x, y = y) else it
                                                }
                                                last = pos
                                            }
                                            Brush.Erase -> hit()?.let { target -> layers = layers.filterNot { it.id == target.id } }
                                        }
                                    }
                                    first.consume()
                                    stamp(first.position)
                                    while (true) {
                                        val change = awaitPointerEvent().changes.firstOrNull { it.id == first.id } ?: break
                                        if (!change.pressed) break
                                        change.consume()
                                        val delta = change.position - change.previousPosition
                                        val count = if (tool == Brush.Move) 1 else (delta.getDistance() / spacing).toInt() + 1
                                        for (i in 1..count) stamp(change.previousPosition + delta * (i.toFloat() / count))
                                    }
                                    rememberChange(before)
                                }
                            }) {
                            HeroPreview(true, game, false, maxWidth * 0.5f, maxHeight * 0.36f, Modifier.fillMaxSize())
                            @Composable fun render(background: Boolean) {
                                val scene = visible.filter { (it.surface == ArtSurface.Background) == background }.mapNotNull { item ->
                                    val shown = if (replay > 0) item else item.copy(motion = ArtMotion.Still, steps = emptyList(),
                                        sound = null, trigger = ArtTrigger.Enter, repeat = false)
                                    project.asset(item.asset)?.let { shown to store.picture(it) }
                                }
                                ArtScenePreview(scene, preview = replay, editing = true, silent = replay == 0)
                            }
                            render(true)
                            val cover = maxHeight * if (surface == ArtSurface.Card) 0.48f else 0.24f
                            Row(Modifier.align(Alignment.BottomCenter).padding(bottom = maxHeight * 0.05f),
                                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                repeat(minOf(if (surface == ArtSurface.Card) 1 else 5, games.size)) {
                                    MusicCover(games[(gameIndex + it) % games.size], Modifier.size(cover))
                                }
                            }
                            render(false)
                            if (replay == 0) Canvas(Modifier.fillMaxSize()) {
                                val step = this.size.minDimension * selectedSize
                                if (grid) {
                                    for (i in 0..(this.size.width / step).toInt()) for (j in 0..(this.size.height / step).toInt())
                                        drawCircle(Color.White.copy(alpha = 0.6f), 1.dp.toPx(), Offset(i * step, j * step))
                                }
                                if (focus != null) drawCircle(accent, this.size.minDimension * focus.scale * 0.59f,
                                    Offset(this.size.width * focus.x, this.size.height * focus.y),
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                            }
                        }
                    }
                    AnimatedVisibility(rules,
                        enter = if (moving) expandHorizontally(Motion.enter()) + fadeIn() else EnterTransition.None,
                        exit = if (moving) shrinkHorizontally(Motion.exit()) + fadeOut() else ExitTransition.None,
                    ) {
                        Column(Modifier.width(208.dp).then(frost).padding(8.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(5.dp)) {
                            Text(chosen?.label.orEmpty(), color = ink, fontWeight = FontWeight.Bold, maxLines = 1)
                            if (!soundOnly) {
                                val clips = pins.mapNotNull(project::asset).filter { it.ext == "wav" }
                                if (clips.isNotEmpty()) Strip {
                                    clips.forEach { clip ->
                                        val linked = subject.sound == clip.id
                                        Chip((if (linked) "✓ " else "♫ ") + clip.label, linked) {
                                            if (!linked) listen(clip)
                                            update(subject.copy(sound = if (linked) null else clip.id))
                                        }
                                    }
                                }
                            }
                            PaintRules(subject, project, chosen, ::update)
                        }
                    }
                }
                Row(frost.align(Alignment.CenterHorizontally).padding(5.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                    if (tool == Brush.Badge && !rules) Chip(stringResource(R.string.badge_place), true) { tool = Brush.Paint }
                    Chip(stringResource(if (soundOnly) R.string.rack_trigger else R.string.paint_fx), rules) { rules = !rules; replay = 0 }
                    if (soundOnly) {
                        Tool(SettingGlyph.Sound, stringResource(R.string.rack_hear)) { listen(chosen) }
                        if (!rules) Chip(stringResource(subject.trigger.title)) { rules = true; replay = 0 }
                    }
                    if (!rules) Chip((focus?.label ?: asset?.label ?: "＋").take(18)) { selected = null; bank = asset == null }
                    fun resize(delta: Float) {
                        if (focus != null) update(focus.copy(scale = (focus.scale + delta).coerceIn(0.05f, 1f)))
                        else size = (size + delta).coerceIn(0.05f, 1f)
                    }
                    Chip("−") { resize(-0.02f) }
                    Chip("${((focus?.scale ?: size) * 100).roundToInt()}%  +") { resize(0.02f) }
                    if (focus != null) {
                        if (!soundOnly) Chip(stringResource(R.string.paint_copy)) {
                            brush = focus.copy(target = null, trigger = if (focus.trigger == ArtTrigger.Contact) ArtTrigger.Enter else focus.trigger)
                            assetId = focus.asset
                            size = focus.scale
                            tool = Brush.Paint
                            reset()
                        }
                        Tool(SettingGlyph.Trash, stringResource(R.string.asset_remove)) {
                            val before = layers
                            layers = layers.filterNot { it.id == focus.id }
                            rememberChange(before)
                            reset()
                        }
                        if (!soundOnly) Chip("↓") { update(focus.copy(order = (focus.order - 1).coerceAtLeast(-50))) }
                        if (!soundOnly) Chip("↑") { update(focus.copy(order = (focus.order + 1).coerceAtMost(50))) }
                    }
                    if (!soundOnly) {
                        val preset = subject.toPreset()
                        Chip(if (preset in presets) "★ −" else "☆ +") {
                            presets = if (preset in presets) presets - preset else presets + preset
                            prefs.edit().putStringSet("effects", presets.toSet()).apply()
                        }
                        presets.forEach { code ->
                            val saved = subject.applyPreset(code, project).compatibleWith(project.asset(subject.asset) ?: asset)
                            Chip("★ " + stringResource(saved.motion.brushLabel) + " · " + saved.sequence().size, code == preset) {
                                update(saved)
                                rules = true
                            }
                        }
                    }
                    if (replay > 0) Chip("↻  " + stringResource(R.string.rack_preview)) { replay++ }
                }
            }
            Box(Modifier.fillMaxSize().padding(top = 74.dp)) {
                AnimatedVisibility(bank, Modifier.align(Alignment.TopCenter),
                    enter = if (moving) fadeIn(tween(160)) + slideInVertically(Motion.morph()) { -it / 6 } else EnterTransition.None,
                    exit = if (moving) fadeOut(tween(140)) + slideOutVertically(Motion.exit()) { -it / 8 } else ExitTransition.None,
                ) {
                    Box(Modifier.fillMaxSize().background(shade(0.18f))
                        .clickable(interactionSource = null, indication = null) { bank = false })
                    val imported = stringResource(R.string.asset_imported)
                    val collections = remember(art, imported) { art.groupBy { it.source?.takeIf(String::isNotBlank) ?: imported } }
                    val pool = collections[album] ?: art
                    val candidates = pool.filter { it.ext != "wav" && (!pinnedOnly || it.id in pins) }
                    fun drawBadge() {
                        val others = candidates.filter { it != surprise }.ifEmpty { candidates }
                        val placed = layers.map { it.asset }.toSet()
                        surprise = others.filterNot { it.id in placed }.ifEmpty { others }.randomOrNull()
                    }
                    Box(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 10.dp), contentAlignment = Alignment.TopCenter) {
                        Column(Modifier.widthIn(max = 636.dp).then(frost).padding(12.dp), Arrangement.spacedBy(10.dp)) {
                            Strip {
                                val count = art.count { it.ext == "wav" }
                                Chip(stringResource(R.string.paint_images) + "  " + (art.size - count), !sounds) { sounds = false }
                                Chip(stringResource(R.string.paint_sounds) + "  " + count, sounds) { sounds = true }
                                Text(stringResource(R.string.paint_pin), color = ink, fontSize = 12.sp)
                            }
                            Strip {
                                if (!sounds && candidates.isNotEmpty()) Chip("✦  " + stringResource(R.string.badge_draw), true) { drawBadge() }
                                Chip(stringResource(R.string.asset_all), album == null && !pinnedOnly) {
                                    album = null
                                    pinnedOnly = false
                                }
                                Chip("★  " + pins.size, pinnedOnly) { album = null; pinnedOnly = !pinnedOnly }
                                collections.forEach { (source, pieces) ->
                                    Chip(source + "  ·  " + pieces.size, album == source) {
                                        album = if (album == source) null else source
                                        pinnedOnly = false
                                        if (pieces.none { (it.ext == "wav") == sounds }) sounds = !sounds
                                    }
                                }
                            }
                            Crossfade(sounds, animationSpec = tween(if (moving) 165 else 0)) { audioPage ->
                                val entries = pool.filter { (it.ext == "wav") == audioPage && (!pinnedOnly || it.id in pins) }
                                if (entries.isEmpty()) Text(stringResource(R.string.paint_empty), color = ink)
                                else LazyVerticalGrid(GridCells.Adaptive(if (audioPage) 320.dp else 136.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(entries, key = { it.id }) { item ->
                                        val pinned = item.id in pins
                                        ResourceCard(store, item, pinned, player, moving, take = { take(item) }) {
                                            pins = if (pinned) pins - item.id else pins + item.id
                                            prefs.edit().putString("pins", pins.joinToString(",")).apply()
                                            assetId = if (!pinned) item.id else if (assetId == item.id) pins.firstOrNull() else assetId
                                            tool = Brush.Badge
                                            reset()
                                        }
                                    }
                                }
                            }
                        }
                    }
                    val prize = surprise
                    if (prize != null) {
                        Box(Modifier.fillMaxSize().background(shade(0.42f))
                            .clickable(interactionSource = null, indication = null) { surprise = null }
                            .padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                            contentAlignment = Alignment.Center) {
                            key(prize.id) {
                                BadgeReveal(store, prize, frost, moving, candidates.size > 1, ::drawBadge) {
                                    if (prize.id !in pins) {
                                        pins = pins + prize.id
                                        prefs.edit().putString("pins", pins.joinToString(",")).apply()
                                    }
                                    take(prize)
                                }
                            }
                        }
                    }
                }
            }
            val placement = focus?.takeIf { it.id == landed && moving && replay == 0 }
            val piece = carried ?: placement?.let { project.asset(it.asset) }
            if (piece != null && !board.isEmpty) {
                val point = if (carried != null) board.badgePoint(finger, size, grid) else placement?.let { Offset(it.x, it.y) }
                val center = point?.let { board.topLeft + Offset(it.x * board.width, it.y * board.height) } ?: finger
                val side = minOf(board.width, board.height) * (placement?.scale ?: size)
                val bounce = remember(landed, carried) { Animatable(if (moving) 1.24f else 1f) }
                val settle = Motion.pop<Float>()
                LaunchedEffect(landed, carried) {
                    if (carried == null) {
                        bounce.animateTo(1f, settle)
                        landed = null
                    }
                }
                Box(Modifier.offset { IntOffset((center.x - side / 2).roundToInt(), (center.y - side / 2).roundToInt()) }
                    .size(with(androidx.compose.ui.platform.LocalDensity.current) { side.toDp() })
                    .graphicsLayer { scaleX = bounce.value; scaleY = bounce.value; alpha = if (point == null) 0.6f else 1f }
                    .border(2.dp, if (point == null) Color.White else accent, androidx.compose.foundation.shape.CircleShape),
                    contentAlignment = Alignment.Center) {
                    val file = store.picture(piece)
                    when {
                        piece.ext == "wav" -> SettingGlyphIcon(SettingGlyph.Sound, onAccentUi(), Modifier.background(accent, corner))
                        piece.ext == "obj" -> ModelArt(file, Modifier.fillMaxSize())
                        piece.ticks.isNotEmpty() -> SavedStrip(file, piece.ticks, Modifier.fillMaxSize(), moving)
                        else -> AsyncImage(file, piece.label, Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

@Composable
private fun BadgeReveal(
    store: ThemeArtStore, item: ThemeArtAsset, frost: Modifier, moving: Boolean,
    more: Boolean, again: () -> Unit, take: () -> Unit,
) {
    val reveal = remember { Animatable(if (moving) 0f else 1f) }
    val spring = Motion.pop<Float>()
    LaunchedEffect(item.id) { reveal.animateTo(1f, spring) }
    val gold = Color(0xffffb534)
    val file = store.picture(item)
    Column(Modifier.widthIn(max = 350.dp).then(frost).verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(item.source ?: stringResource(R.string.asset_imported), color = mint, fontWeight = FontWeight.Bold,
            fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(Modifier.size(144.dp).graphicsLayer {
            scaleX = reveal.value
            scaleY = reveal.value
            rotationZ = (reveal.value - 1f) * 22f
        }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val radius = size.minDimension / 2
                for (i in 0 until 16) {
                    val angle = i * Math.PI / 8
                    val direction = Offset(kotlin.math.cos(angle).toFloat(), kotlin.math.sin(angle).toFloat())
                    drawLine(gold, center + direction * radius * 0.86f,
                        center + direction * radius * (if (i % 2 == 0) 1f else 0.93f), 3.dp.toPx(),
                        androidx.compose.ui.graphics.StrokeCap.Round)
                }
                drawCircle(gold.copy(alpha = 0.22f), radius * 0.77f)
                drawCircle(gold, radius * 0.77f, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
            }
            val frame = Modifier.size(78.dp)
            when {
                item.ext == "obj" -> ModelArt(file, frame)
                item.ticks.isNotEmpty() -> SavedStrip(file, item.ticks, frame, moving)
                else -> AsyncImage(file, item.label, frame, filterQuality = androidx.compose.ui.graphics.FilterQuality.None)
            }
        }
        Text(item.label, color = ink, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Strip {
            if (more) Chip(stringResource(R.string.badge_again), click = again)
            Chip(stringResource(R.string.badge_take), true, take)
        }
    }
}

internal fun Rect.badgePoint(position: Offset, scale: Float, snap: Boolean): Offset? {
    if (isEmpty || !contains(position)) return null
    val step = minOf(width, height) * scale
    fun axis(value: Float, span: Float): Float {
        val px = if (snap && step > 0) (value / step).roundToInt() * step else value
        return (px / span).coerceIn(0f, 1f)
    }
    return Offset(axis(position.x - left, width), axis(position.y - top, height))
}

@Composable
private fun ResourceCard(
    store: ThemeArtStore, item: ThemeArtAsset, pinned: Boolean, player: ClipPlayer, moving: Boolean,
    take: () -> Unit, toggle: () -> Unit,
) {
    val file = store.picture(item)
    val color = mint
    val name = stringResource(if (pinned) R.string.paint_unpin else R.string.paint_pin_action, item.label)
    val tint by animateColorAsState(if (pinned) color else ink.copy(alpha = 0.12f), Motion.tint())
    val pop by animateFloatAsState(if (pinned) 1f else 0.84f, Motion.pop())
    val shape = RoundedCornerShape(15.dp)
    @Composable fun pin(modifier: Modifier) {
        Box(modifier.size(35.dp).scale(pop).clip(corner).background(if (pinned) tint else MaterialTheme.colorScheme.surface)
            .semantics { contentDescription = name }.clickable(onClick = toggle), contentAlignment = Alignment.Center) {
            if (pinned) SettingGlyphIcon(SettingGlyph.Check, onAccentUi(), size = 17.dp)
            else Text("+", color = ink, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
    }
    val card = Modifier.clip(shape).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.62f))
        .border(1.dp, tint.copy(alpha = if (pinned) 0.6f else 0.15f), shape)
    if (item.ext == "wav") {
        val preview by produceState<eu.emufii.app.gameart.WavePreview?>(null, file) {
            value = withContext(Dispatchers.IO) {
                if (file.length() in 44..2_000_000) runCatching { wavePreview(file.readBytes()) }.getOrNull() else null
            }
        }
        val playing = player.playing == file
        val progress = remember { Animatable(0f) }
        LaunchedEffect(playing, moving) {
            progress.snapTo(0f)
            if (playing && moving) progress.animateTo(1f, tween(player.duration, easing = LinearEasing))
        }
        Row(card.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tool(SettingGlyph.Sound, stringResource(R.string.rack_hear) + " " + item.label, playing) { player.play(file) }
            Column(Modifier.weight(1f).clickable(onClickLabel = stringResource(R.string.badge_place), onClick = take), Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(item.label, Modifier.weight(1f), fontSize = 14.sp, color = ink, fontWeight = FontWeight.Bold)
                    preview?.let { Text("${it.durationMs} ms", color = color, fontSize = 12.sp) }
                }
                preview?.let { wave ->
                    Canvas(Modifier.fillMaxWidth().height(32.dp)) {
                        val step = size.width / wave.peaks.size
                        wave.peaks.forEachIndexed { index, peak ->
                            val x = step * (index + 0.5f)
                            val h = maxOf(1f, kotlin.math.sqrt(peak) * size.height * 0.43f)
                            val lit = playing && (!moving || x <= size.width * progress.value)
                            drawLine(color.copy(alpha = if (lit) 1f else 0.42f), Offset(x, center.y - h),
                                Offset(x, center.y + h), step * 0.6f, androidx.compose.ui.graphics.StrokeCap.Round)
                        }
                    }
                }
                Text(item.source.orEmpty(), color = ink.copy(alpha = 0.68f), fontSize = 11.sp)
            }
            pin(Modifier)
        }
    } else {
        val hue = when {
            item.ext == "obj" -> Color(0xff8293ff)
            item.ticks.isNotEmpty() -> Color(0xffe6a336)
            else -> color
        }
        Column(card.clickable(onClickLabel = stringResource(R.string.badge_place), onClick = take)) {
            Box(Modifier.fillMaxWidth().height(78.dp).background(Gradient.linearGradient(
                listOf(hue.copy(alpha = 0.28f), hue.copy(alpha = 0.06f)))), contentAlignment = Alignment.Center) {
                val frame = Modifier.size(60.dp)
                when {
                    item.ext == "obj" -> ModelArt(file, frame)
                    item.ticks.isNotEmpty() -> SavedStrip(file, item.ticks, frame, moving)
                    else -> AsyncImage(file, item.label, frame, filterQuality = androidx.compose.ui.graphics.FilterQuality.None)
                }
                pin(Modifier.align(Alignment.TopEnd).padding(4.dp))
                if (item.ticks.isNotEmpty() || item.ext == "obj") {
                    Text(if (item.ext == "obj") "3D" else "▶ ${item.ticks.size}", Modifier.align(Alignment.BottomStart)
                        .padding(5.dp).background(MaterialTheme.colorScheme.surface, corner).padding(horizontal = 6.dp),
                        fontSize = 10.sp, color = ink, fontWeight = FontWeight.Bold)
                }
            }
            Text(item.label, Modifier.padding(horizontal = 10.dp, vertical = 6.dp), maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = ink, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
        }
    }
}

private val ArtMotion.brushLabel get() = when (this) {
    ArtMotion.Burst -> R.string.paint_burst
    ArtMotion.Appear -> R.string.paint_appear
    ArtMotion.Snow -> R.string.paint_snow
    else -> label
}

@Composable
private fun PaintRules(layer: ThemeArtLayer, project: ThemeArtProject, asset: ThemeArtAsset?, change: (ThemeArtLayer) -> Unit) {
    val steps = layer.sequence()
    var group by remember(layer.id) { mutableIntStateOf(0) }
    val index = group.coerceIn(0, steps.lastIndex)
    val triggers = listOf(ArtTrigger.Enter, ArtTrigger.Change, ArtTrigger.Touch, ArtTrigger.Idle, ArtTrigger.Hour, ArtTrigger.Month)
    Chip(stringResource(R.string.rack_trigger) + "  ›  " + stringResource(layer.trigger.title), true) {
        val trigger = triggers[(triggers.indexOf(layer.trigger) + 1) % triggers.size]
        change(layer.copy(trigger = trigger, target = null, condition = when (trigger) { ArtTrigger.Idle -> 5; ArtTrigger.Month -> 1; else -> 0 }))
    }
    val range = when (layer.trigger) {
        ArtTrigger.Hour -> 0..23
        ArtTrigger.Idle -> 1..60
        ArtTrigger.Month -> 1..12
        else -> null
    }
    if (range != null) Strip {
        Chip("−") { change(layer.copy(condition = maxOf(range.first, layer.condition - 1))) }
        Chip("${layer.condition}  +") { change(layer.copy(condition = minOf(range.last, layer.condition + 1))) }
    }
    if (asset?.ext == "wav") {
        Text(stringResource(if (layer.trigger == ArtTrigger.Touch) R.string.paint_touch else R.string.paint_event),
            color = ink, fontSize = 12.sp)
        Strip {
            Chip("−") { change(layer.copy(delayMs = maxOf(0, layer.delayMs - 100))) }
            Chip(stringResource(R.string.rack_delay) + " ${layer.delayMs} ms +") {
                change(layer.copy(delayMs = minOf(10000, layer.delayMs + 100)))
            }
        }
        return
    }
    steps.forEachIndexed { i, effects ->
        val label = effects.map { stringResource(it.brushLabel) }.joinToString(" + ")
        Chip("${i + 1}   $label", i == index) { group = i }
    }
    Strip {
        if (steps.size < 16) Chip(stringResource(R.string.paint_then)) {
            group = index + 1
            change(layer.withSteps(steps.toMutableList().apply { add(group, listOf(ArtMotion.Still)) }))
        }
        if (steps.size > 1) Chip("−") {
            group = maxOf(0, index - 1)
            change(layer.withSteps(steps.filterIndexed { i, _ -> i != index }))
        }
    }
    Text(stringResource(R.string.paint_together), color = mint, fontSize = 12.sp)
    val available = ArtMotion.entries.filter {
        it !in listOf(ArtMotion.Burst, ArtMotion.Snow) || asset != null && asset.ext != "obj" && asset.ticks.isEmpty() && !layer.fill
    }
    for (row in available.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (effect in row) {
            val old = steps[index]
            Chip(stringResource(effect.brushLabel), effect in old) {
                val next = when {
                    effect == ArtMotion.Still -> listOf(effect)
                    effect in old -> (old - effect).ifEmpty { listOf(ArtMotion.Still) }
                    else -> old.filterNot { it == ArtMotion.Still ||
                        it == ArtMotion.Hide && effect == ArtMotion.Appear ||
                        it == ArtMotion.Appear && effect == ArtMotion.Hide } + effect
                }
                change(layer.withSteps(steps.toMutableList().apply { set(index, next) }))
            }
        }
    }
    Strip {
        Chip("−") { change(layer.copy(duration = maxOf(200, layer.duration - 100))) }
        Chip("${layer.duration} ms  +") { change(layer.copy(duration = minOf(3000, layer.duration + 100))) }
    }
    Strip {
        Chip("−") { change(layer.copy(delayMs = maxOf(0, layer.delayMs - 100))) }
        Chip(stringResource(R.string.rack_delay) + " ${layer.delayMs} ms +") {
            change(layer.copy(delayMs = minOf(10000, layer.delayMs + 100)))
        }
    }
    Chip(stringResource(R.string.rack_repeat), layer.repeat) { change(layer.copy(repeat = !layer.repeat)) }
    val sounds = listOf(null) + project.assets.filter { it.ext == "wav" }
    val sound = project.asset(layer.sound.orEmpty())
    Chip(stringResource(R.string.rack_sound) + " · " + (sound?.label ?: stringResource(R.string.rack_none))) {
        change(layer.copy(sound = sounds[(sounds.indexOf(sound) + 1) % sounds.size]?.id))
    }
}
