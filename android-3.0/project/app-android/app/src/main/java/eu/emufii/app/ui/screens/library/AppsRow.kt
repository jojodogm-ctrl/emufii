package eu.emufii.app.ui.screens.library

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import eu.emufii.app.R
import eu.emufii.app.ui.beat
import eu.emufii.app.ui.nav.NavDir
import eu.emufii.app.ui.nav.NavOwner
import eu.emufii.app.ui.nav.navItem
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.tapOrHold
import eu.emufii.app.ui.theme.accentUi
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.min

/** The apps' row as the library screen holds it: its selection outlives a change of screen mode and a trip to an app. */
internal class AppsShelf {
    var selected by mutableIntStateOf(0)
    var recents by mutableStateOf<List<String>>(emptyList())
    var favoritesOnly by mutableStateOf(false)
    var wanted: String? = null
    var current: LauncherApp? = null

    /** Each opening puts the row back at its start without a glide. */
    var opens by mutableIntStateOf(0)
        private set
    var listed: Any? = null

    /** The row is opened: the recent apps as they stand now, the first of them selected. */
    fun open(recents: List<String>) {
        this.recents = recents
        favoritesOnly = false
        wanted = null
        selected = 0
        opens++
    }
}

/**
 * The apps as a row of the shelf, where the cases stand: icons on the floor [feet] over the foot of this area, the
 * selected one grown to [icon], its name and the letters under it. It moves as the games' row does, by the same
 * drive; [presence] sinks it into the floor and raises it, the icons following in a cascade from the selected one.
 * [inert]: on its way out or under the games, it answers nothing; it stays composed there, so showing it builds
 * nothing. [caps] and [back] letter LB, RB and B beside the letters, where no line of keys stands under the row.
 */
@Composable
internal fun AppsRow(
    shelf: AppsShelf,
    favoritesOnly: Boolean,
    icon: Dp,
    feet: Dp,
    width: Dp,
    presence: () -> Float,
    enabled: Boolean,
    inert: Boolean,
    caps: Boolean,
    back: Boolean,
    navEpoch: Int,
    /** Down steps the letters; false where the strip stands under the row (the rear panel), Down going to it. */
    lettersDown: Boolean = true,
    stand: () -> Stand,
    onOwner: (NavOwner) -> Unit,
    onOpen: (LauncherApp) -> Unit,
    onMenu: (LauncherApp) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val moving = rememberAnimationsEnabled()
    val iconPx = rememberAppIconPx()
    val apps by LauncherApps.apps.collectAsStateWithLifecycle()
    val favorites by AppFavorites.keys.collectAsStateWithLifecycle()
    val recents = shelf.recents
    val slots = remember(apps, recents, favorites, favoritesOnly) {
        if (favoritesOnly) favoriteShelf(apps.orEmpty(), favorites, { it.key }, { it.label })
        else appShelf(apps.orEmpty(), recents, { it.key }, { it.label })
    }
    val listKey = shelf.opens to favoritesOnly
    remember(slots, listKey) {
        // Another shelf of apps starts at its first one, unless the selected app stands on it too.
        val fallback = if (shelf.listed == listKey) shelf.selected else 0
        shelf.listed = listKey
        clampSlot(slots, shelf.wanted, fallback).also { shelf.selected = it }
    }
    val selected = shelf.selected.coerceIn(0, (slots.size - 1).coerceAtLeast(0))
    shelf.current = slots.getOrNull(selected)?.app
    shelf.wanted = slots.getOrNull(selected)?.key
    // Read when a finger lands, not captured: the icons are not composed again each time the row goes in or out.
    val idle by rememberUpdatedState(inert)
    val select: (Int) -> Unit = { i -> if (!idle) shelf.selected = i.coerceIn(0, (slots.size - 1).coerceAtLeast(0)) }

    // After the row has risen, and again each time an app hands the screen back: an app installed or removed meanwhile.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, inert) {
        if (inert) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(REFRESH_AFTER_MS)
            LauncherApps.refresh(context, iconPx)
        }
    }

    val rest = icon * REST_SHARE
    val grown = 1f / REST_SHARE
    val gap = (icon - rest) / 2f + ICON_CLEAR
    val side = ((width - rest) / 2f).coerceAtLeast(0.dp)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = selected)
    val owner = remember(listState) { ShelfOwner(listState) }
    // In the floor it holds no move: a cursor the landing left on it walks off to the strip instead of being kept here.
    owner.count = if (inert) 0 else slots.size
    owner.selected = selected
    owner.onSelect = select
    // Down, under the row, is the letters': the next one, the first again after the last.
    owner.hold = if (inert) ({ presence() > 0f }) else if (!lettersDown) ({ false }) else ({ dir ->
        if (dir == NavDir.Down && slots.isNotEmpty()) select(sectionStep(slots, selected, 1).let { if (it == selected) 0 else it })
        dir == NavDir.Down
    })
    owner.onActivate = { if (!inert) shelf.current?.let(onOpen) }
    owner.grow = grown
    owner.bottomPad = with(density) { feet.toPx() }
    owner.itemHeight = with(density) { rest.toPx() }
    owner.stand = stand
    onOwner(owner)
    val drive = rememberRowDrive(owner, listState, slots.size, listKey = listKey, onSelect = select)
    // Switched off under a cursor still on it, the stop lost Compose's focus and Android handed it to the window's
    // first control: it stays a stop until the landing has taken the cursor to the games.
    val stop = enabled && (!inert || owner.focused)

    // A list read only once the row is already up rises on its own.
    val late = remember { Animatable(if (slots.isEmpty()) 0f else 1f) }
    LaunchedEffect(slots.isEmpty()) {
        if (slots.isEmpty()) return@LaunchedEffect
        if (moving) late.animateTo(1f, tween(LATE_IN_MS, easing = LinearOutSlowInEasing)) else late.snapTo(1f)
    }
    val shown = { presence() * late.value }
    val shadow = roomShadow()
    val reach = with(density) { (feet + icon).toPx() }

    // Not a fade: nothing of the row is drawn while it stands in the floor under the games.
    Box(modifier.graphicsLayer { alpha = if (presence() <= 0f) 0f else 1f }) {
        LazyRow(
            state = listState,
            userScrollEnabled = enabled && !inert,
            flingBehavior = drive.fling,
            contentPadding = PaddingValues(start = side, end = side, bottom = feet),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier
                .fillMaxSize()
                .touchClock(owner)
                .navTarget(owner = owner, preferred = !inert, enabled = stop, shape = CircleShape, bar = true, renew = navEpoch, bounds = { it.copy(top = it.bottom - reach) })
        ) {
            items(count = slots.size, key = { slots[it].key }) { i ->
                val slot = slots[i]
                val on = i == selected
                AppIcon(
                    app = slot.app,
                    size = rest,
                    grown = grown,
                    selected = on,
                    follow = { drive.focusOf(i) },
                    rise = { cascade(shown(), abs(i - owner.selected)) },
                    shadow = shadow,
                    onTap = { if (idle) Unit else if (on) onOpen(slot.app) else select(i) },
                    onHold = {
                        if (!idle) {
                            select(i)
                            onMenu(slot.app)
                        }
                    },
                    drawn = Modifier.navItem(owner, i),
                )
            }
        }
        if (apps != null && slots.isEmpty()) Text(
            stringResource(if (favoritesOnly) R.string.apps_favorites_empty else R.string.panel_apps_empty),
            fontSize = 14.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 24.dp).graphicsLayer { alpha = presence() }
        )
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(feet)
                .padding(top = BAR_ROOM)
                .wrapContentHeight(Alignment.Top, unbounded = true)
                .graphicsLayer { alpha = shown() }
        ) {
            if (slots.isNotEmpty()) {
                val sections = remember(slots) { sectionsOf(slots) }
                // A narrow row gives the hints' room to the letters: B and Down still do what they said.
                val letters = LETTER_MIN * sections.size
                val backShown = back && width - BACK_ROOM * 2 - (if (caps) CAP_ROOM * 2 else 0.dp) >= letters
                val capsShown = caps && width - NAME_MARGIN * 2 - CAP_ROOM * 2 >= letters
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    AppName(slots[selected].app.label, width - NAME_MARGIN * 2)
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        LetterIndex(
                            sections = sections,
                            at = sections.indexOf(slots[selected].section).coerceAtLeast(0),
                            caps = capsShown,
                            room = width - (if (backShown) BACK_ROOM else NAME_MARGIN) * 2,
                            enabled = enabled && !inert,
                            onPick = { s -> sectionStart(slots, sections[s])?.let(select) },
                        )
                        if (backShown) Row(
                            Modifier.align(Alignment.CenterStart).padding(start = NAME_MARGIN),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val ink = MaterialTheme.colorScheme.onSurface
                            KeyFace("B", 18.dp, ink.copy(alpha = 0.08f), ink.copy(alpha = 0.7f), 9.sp)
                            Text(stringResource(R.string.apps_hint_games), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = ink.copy(alpha = 0.7f), maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

/** How far an icon [slotsAway] from the selection has risen when the row stands at [presence]: the nearest first. */
internal fun cascade(presence: Float, slotsAway: Int): Float =
    (presence * (1f + CASCADE_LAG * CASCADE_REACH) - CASCADE_LAG * min(slotsAway, CASCADE_REACH)).coerceIn(0f, 1f)

@Composable
private fun AppIcon(
    app: LauncherApp,
    size: Dp,
    grown: Float,
    selected: Boolean,
    follow: () -> Float?,
    rise: () -> Float,
    shadow: Color,
    onTap: () -> Unit,
    onHold: () -> Unit,
    drawn: Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val grow by animateFloatAsState(if (selected) grown else 1f, beat(460, SHELF_SPRING), label = "app-grow")
    val press by animateFloatAsState(if (pressed) 0.97f else 1f, beat(120), label = "app-press")
    Box(
        Modifier
            .size(size)
            .zIndex(if (selected) 1f else 0f)
            // Sized, never faded: through a translucent icon its own shadow on the floor showed as a dark foot.
            .graphicsLayer {
                transformOrigin = TransformOrigin(0.5f, 1f)
                val g = (follow()?.let { 1f + (grown - 1f) * it } ?: grow) * press * rise().coerceAtLeast(0.001f)
                scaleX = g
                scaleY = g
            }
            .then(drawn)
            .drawBehind {
                val w = this.size.width * 0.86f
                val depth = 5.dp.toPx()
                val foot = Offset(this.size.width / 2f, this.size.height)
                scale(1f, depth * 2f / w, pivot = foot) {
                    drawCircle(Brush.radialGradient(0f to shadow, 1f to Color.Transparent, center = foot, radius = w / 2f), radius = w / 2f, center = foot)
                }
            }
            .semantics { contentDescription = app.label }
            .focusProperties { canFocus = false }
            .tapOrHold(interactionSource = interaction, indication = null, onLongClick = onHold, onClick = onTap)
    ) {
        Image(app.icon, contentDescription = null, modifier = Modifier.fillMaxSize())
    }
}

/**
 * The selected app's name, whole: on one line at its full size, on two smaller ones when it is too long. Its slot
 * keeps one height, so the letters under it never move.
 */
@Composable
private fun AppName(name: String, room: Dp) {
    val moving = rememberAnimationsEnabled()
    var shown by remember { mutableStateOf(name) }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(name) {
        if (shown == name) return@LaunchedEffect fade.snapTo(1f)
        if (moving) fade.animateTo(0f, tween(NAME_OUT_MS))
        shown = name
        if (moving) fade.animateTo(1f, tween(NAME_IN_MS)) else fade.snapTo(1f)
    }
    val measurer = rememberTextMeasurer()
    val ink = MaterialTheme.colorScheme.onSurface
    val large = TextStyle(fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.Black)
    val base = androidx.compose.material3.LocalTextStyle.current
    val roomPx = with(LocalDensity.current) { room.roundToPx() }.coerceAtLeast(0)
    val fits = remember(shown, roomPx) {
        !measurer.measure(shown, base.merge(large), maxLines = 1, softWrap = false, constraints = Constraints(maxWidth = roomPx)).hasVisualOverflow
    }
    Box(Modifier.width(room).height(NAME_SLOT), contentAlignment = Alignment.Center) {
        Text(
            shown,
            fontSize = if (fits) 21.sp else 14.5.sp,
            lineHeight = if (fits) 26.sp else 17.sp,
            fontWeight = FontWeight.Black,
            color = ink,
            textAlign = TextAlign.Center,
            maxLines = if (fits) 1 else 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.graphicsLayer { alpha = fade.value }
        )
    }
}

/** The star and the initials on the row, the current one marked; a finger on one goes to its first app. */
@Composable
private fun LetterIndex(sections: List<Char>, at: Int, caps: Boolean, room: Dp, enabled: Boolean, onPick: (Int) -> Unit) {
    val moving = rememberAnimationsEnabled()
    val ink = MaterialTheme.colorScheme.onSurface
    val accent = accentUi()
    val capsRoom = if (caps) CAP_ROOM * 2 else 0.dp
    val cell = ((room - capsRoom) / sections.size.coerceAtLeast(1)).coerceAtMost(LETTER_MAX)
    val mark = remember { Animatable(at.toFloat()) }
    LaunchedEffect(at) {
        if (moving) mark.animateTo(at.toFloat(), spring(1f, MARK_OMEGA * MARK_OMEGA)) else mark.snapTo(at.toFloat())
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (caps) Box(Modifier.width(CAP_ROOM), contentAlignment = Alignment.Center) {
            KeyFace(DOWN_KEY, 18.dp, ink.copy(alpha = 0.08f), ink.copy(alpha = 0.7f), 9.sp)
        }
        Row(
            Modifier.drawBehind {
                val w = cell.toPx()
                val line = MARK_WIDTH.toPx()
                drawRoundRect(
                    accent,
                    topLeft = Offset(w * (mark.value + 0.5f) - line / 2f, size.height - 6.dp.toPx()),
                    size = Size(line, 2.dp.toPx()),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.dp.toPx())
                )
            }
        ) {
            sections.forEachIndexed { i, section ->
                val on = i == at
                Box(
                    Modifier
                        .size(cell, LETTER_HEIGHT)
                        .focusProperties { canFocus = false }
                        .tap(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = enabled) { onPick(i) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        section.toString(),
                        fontSize = 11.5.sp,
                        fontWeight = if (on) FontWeight.Black else FontWeight.Bold,
                        color = if (on) ink else ink.copy(alpha = 0.45f),
                        maxLines = 1
                    )
                }
            }
        }
        if (caps) Spacer(Modifier.width(CAP_ROOM))
    }
}

internal const val DOWN_KEY = "↓"

/** What the row needs under its icons' feet: the cursor's bar, the name and the letters. */
internal val APPS_CAPTION = 77.dp

private const val REST_SHARE = 0.625f
private val ICON_CLEAR = 13.dp
/** The cursor's bar hangs 12 dp under the icon and is 5 dp thick, its glow beyond: the name starts clear of it. */
private val BAR_ROOM = 25.dp
private val NAME_SLOT = 30.dp
private val NAME_MARGIN = 24.dp
private val LETTER_HEIGHT = 30.dp
private val LETTER_MIN = 13.dp
private val LETTER_MAX = 26.dp
private val CAP_ROOM = 34.dp
private val BACK_ROOM = 104.dp
private val MARK_WIDTH = 12.dp
private const val MARK_OMEGA = 22f
private const val CASCADE_LAG = 0.12f
private const val CASCADE_REACH = 4
private const val NAME_OUT_MS = 70
private const val NAME_IN_MS = 110
private const val LATE_IN_MS = 280
private const val REFRESH_AFTER_MS = 500L
