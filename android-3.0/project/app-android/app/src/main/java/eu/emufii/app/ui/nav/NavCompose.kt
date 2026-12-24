package eu.emufii.app.ui.nav

import android.view.InputDevice
import androidx.compose.foundation.focusable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.layout
import androidx.compose.ui.modifier.modifierLocalConsumer
import androidx.compose.ui.modifier.modifierLocalOf
import androidx.compose.ui.modifier.modifierLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput

val LocalNavLayer = staticCompositionLocalOf<NavLayerState?> { null }

private val LocalNavGroup = staticCompositionLocalOf<NavGroupKey?> { null }

/** The page layer, once, around the whole app. */
@Composable
fun NavRoot(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val modes = LocalInputModeManager.current
    val density = LocalDensity.current.density
    LaunchedEffect(density) { Nav.setDensity(density) }
    val mode = modes.inputMode
    // The window starts in touch mode before any touch: only a change of mode is news.
    val seen = remember { arrayOf<InputMode?>(null) }
    LaunchedEffect(mode) {
        if (seen[0] != null) Nav.setKeyboard(mode == InputMode.Keyboard)
        seen[0] = mode
    }
    // With a pad attached the cursor is there from the start and on every return to the app, not after a first key.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) Nav.keysLost()
            if (event == Lifecycle.Event.ON_RESUME && hasPad()) {
                modes.requestInputMode(InputMode.Keyboard)
                Nav.setKeyboard(true)
                Nav.resumed()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LayerHost(onBack = null, modifier = modifier, content = content)
}

/**
 * A dialog, sheet, menu or picker: while composed it is the top layer, the cursor lands on its preferred
 * target, the pad cannot reach what lies under it, and B calls [onBack] (else the window's back).
 * Wrap the content of every `Dialog` and `Popup` in one: those are windows with their own key dispatch.
 */
@Composable
fun NavLayer(
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    active: Boolean = true,
    exitCursorAlpha: (() -> Float)? = null,
    content: @Composable () -> Unit,
) {
    LayerHost(onBack = onBack, modifier = modifier, active = active, exitCursorAlpha = exitCursorAlpha, content = content)
}

/** [active] false keeps the content composed (a popup kept warm off screen) without a layer: no stop, no key, no landing. */
@Composable
private fun LayerHost(
    onBack: (() -> Unit)?,
    modifier: Modifier,
    active: Boolean = true,
    exitCursorAlpha: (() -> Float)? = null,
    content: @Composable () -> Unit,
) {
    val layer = remember { Nav.newLayer() }
    val back = rememberUpdatedState(onBack)
    layer.onBack = if (onBack != null) ({ back.value?.invoke() }) else null
    val view = LocalView.current
    layer.modes = LocalInputModeManager.current
    layer.focusManager = LocalFocusManager.current
    val parent = LocalNavLayer.current
    val ownsWindow = parent == null || parent.composedIn !== view
    layer.composedIn = view
    layer.ringed = true
    DisposableEffect(layer, view, active) {
        if (!active) return@DisposableEffect onDispose {}
        layer.view = view
        Nav.push(layer)
        val root = view.rootView
        if (ownsWindow) root.setOnGenericMotionListener { _, event -> Nav.motion(event, view) }
        onDispose {
            if (ownsWindow) root.setOnGenericMotionListener(null)
            Nav.pop(layer)
        }
    }
    Box(
        modifier
            .onFocusChanged { layer.hasFocus = it.hasFocus }
            .onPreviewKeyEvent { Nav.pre(it.nativeKeyEvent, view) }
            .onKeyEvent { Nav.post(it.nativeKeyEvent, view) }
            .then(if (ownsWindow) Modifier.pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type == PointerEventType.Press) Nav.touched()
                    }
                }
            } else Modifier),
        propagateMinConstraints = true
    ) {
        CompositionLocalProvider(
            LocalNavLayer provides layer.takeIf { active }, LocalNavGroup provides null, LocalNavRingClip provides null, LocalNavNameBar provides null,
            content = content,
        )
        if (parent == null) Box(Modifier.requiredSize(0.dp).focusRequester(layer.park).focusable())
        if (layer.planes == 0) {
            CursorOverlay(
                view, layer, wide = ownsWindow, Modifier.matchParentSize().zIndex(Float.MAX_VALUE),
                enabled = { layer.planes == 0 }, exitAlpha = if (active) null else exitCursorAlpha,
            )
            CursorName(view, layer, wide = ownsWindow, Modifier.matchParentSize().zIndex(Float.MAX_VALUE))
        }
    }
}

/**
 * Where the page's ring is drawn, placed in the page's own tree: above the page and its rail, under what the app puts
 * over them (the status box, the popups, the notices). Without one the ring is drawn over the whole window.
 */
@Composable
fun NavCursorPlane(modifier: Modifier = Modifier) {
    val layer = LocalNavLayer.current ?: return
    DisposableEffect(layer) {
        layer.planes++
        onDispose { layer.planes-- }
    }
    CursorOverlay(LocalView.current, layer, wide = true, modifier)
    CursorName(LocalView.current, layer, wide = true, modifier)
}

/**
 * Targets inside share a group: a move looks among them first. [contain] keeps moves on that axis inside the
 * group even at its end, as the desktop's rail does vertically. [chrome] marks the app's own navigation: the
 * cursor never lands there on its own while the page has a stop.
 */
@Composable
fun NavGroup(contain: NavAxis? = null, chrome: Boolean = false, entry: Boolean = false, content: @Composable () -> Unit) {
    val key = remember(contain, chrome, entry) { NavGroupKey(contain, chrome, entry) }
    CompositionLocalProvider(LocalNavGroup provides key, content = content)
}

/** Stops under it grow their ring in slowly when the cursor lands on them. */
val LocalNavSoftIn = androidx.compose.runtime.staticCompositionLocalOf { false }

/**
 * Makes this element a stop for the pad. Put it before `clickable`/`focusable` in the chain (the requester binds
 * to the focus node after it). [owner] turns it into a container that moves its own cursor; it is then made
 * focusable itself. [bounds] reshapes the measured rectangle the geometry sees (a rail that widens on focus
 * keeps its folded width). [onActivate] runs on A instead of the element's click. [landing] false: reached by
 * moving only, never where a page lands on its own (a face's back chevron above its first line). [name] is shown by the
 * cursor on an icon that has no word of its own.
 */
@Composable
fun Modifier.navTarget(
    preferred: Boolean = false,
    enabled: Boolean = true,
    owner: NavOwner? = null,
    focusable: Boolean = owner != null,
    bounds: ((Rect) -> Rect)? = null,
    onActivate: (() -> Unit)? = null,
    shape: Shape? = null,
    ringWidth: Dp = 4.dp,
    ringMax: Dp = 24.dp,
    ringHost: NavRingHost? = null,
    ringAbove: NavRingHost? = null,
    ringClip: (() -> Rect?)? = null,
    bar: Boolean = false,
    renew: Any? = null,
    landing: Boolean = true,
    onTextKey: ((android.view.KeyEvent) -> Boolean)? = null,
    name: String? = null,
    focusIndicator: (@Composable (Boolean) -> Modifier)? = null,
): Modifier {
    val layer = LocalNavLayer.current ?: return this
    val group = LocalNavGroup.current
    // A new [renew] registers the stop afresh, so a landing asked for now can pick it: no need to rebuild the element.
    val target = remember(layer, renew) { Nav.newTarget(layer, renew) }
    target.preferred = preferred
    target.enabled = enabled
    target.owner = owner
    target.group = group
    target.reshape = bounds
    target.softIn = LocalNavSoftIn.current
    target.onActivate = onActivate
    target.onTextKey = onTextKey
    if (shape != null) target.shape = shape
    target.ringWidth = ringWidth
    target.ringMax = ringMax
    target.ringHost = ringHost
    target.ringAbove = ringAbove
    target.ringClip = ringClip ?: LocalNavRingClip.current
    target.bar = bar
    target.drawsOwnCursor = focusIndicator != null
    target.held = LocalNavHold.current
    target.cursorOpacity = LocalNavCursorOpacity.current
    target.lands = landing
    target.name = name
    target.nameBar = LocalNavNameBar.current
    DisposableEffect(target) {
        Nav.register(target)
        onDispose { Nav.unregister(target) }
    }
    return this
        .modifierLocalConsumer { target.window = ModifierLocalRingWindow.current }
        .onGloballyPositioned {
            target.coordinates = it
            owner?.coordinates = it
            if (Nav.current === target) Nav.moved.intValue++
        }
        .focusRequester(target.requester)
        .onFocusChanged { Nav.composeFocus(target, it.hasFocus) }
        .then(focusIndicator?.invoke(visibleCursorTarget() === target) ?: Modifier)
        .then(if (focusable) Modifier.focusable(enabled) else Modifier)
}

/** The window a scrolled box holds the rings of the stops inside it in: see [ringWindow]. */
internal val ModifierLocalRingWindow = modifierLocalOf<(() -> Rect?)?> { null }

/** What a ring reaches past its stop at a list's end, and the room [ringWindow] gives it. */
val RING_ROOM = 6.dp

/**
 * A scrolled box that reaches [room] into the gaps above and below it, its content to be padded by as much: nothing moves
 * at rest, a line at either end has its ring's room, and every ring inside is held in this window. Unheld, a ring on a
 * line at the edge of a list ran over the field and the hints around it. The game card's body did this first.
 */
@Composable
fun Modifier.ringWindow(room: Dp = RING_ROOM): Modifier {
    val at = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val window = remember { { at[0]?.windowRect() } }
    return this
        .layout { measurable, constraints ->
            val pad = room.roundToPx()
            val max = if (constraints.hasBoundedHeight) constraints.maxHeight + 2 * pad else constraints.maxHeight
            val min = if (constraints.minHeight > 0) (constraints.minHeight + 2 * pad).coerceAtMost(max) else 0
            val placeable = measurable.measure(constraints.copy(minHeight = min, maxHeight = max))
            layout(placeable.width, (placeable.height - 2 * pad).coerceAtLeast(0)) { placeable.place(0, -pad) }
        }
        .onGloballyPositioned { at[0] = it }
        .modifierLocalProvider(ModifierLocalRingWindow) { window }
}

/** The window a scrolled list holds its stops' rings in, for stops that name none themselves: see `navTarget`'s `ringClip`. */
val LocalNavRingClip = staticCompositionLocalOf<(() -> Rect?)?> { null }

/** True while a surface is still opening: its stops take the cursor at once, but the ring waits for it to settle. */
val LocalNavHold = androidx.compose.runtime.compositionLocalOf<androidx.compose.runtime.State<Boolean>?> { null }
internal val LocalNavCursorOpacity = staticCompositionLocalOf<androidx.compose.runtime.State<Float>?> { null }

/**
 * The element whose outline the cursor takes when the focus itself sits inside it (a text field in its pill), or,
 * as `ringAbove`, a round badge the cursor leaves a hole for so it stays on top (the avatar's status dot).
 */
class NavRingHost {
    internal var coordinates: LayoutCoordinates? = null
}

fun Modifier.navRingHost(host: NavRingHost): Modifier = onGloballyPositioned {
    host.coordinates = it
    if (Nav.current?.ringHost === host) Nav.moved.intValue++
}

/** B on this layer, before the layer's own dismissal and the window's back; the newest enabled one wins. */
@Composable
fun NavBack(enabled: Boolean = true, onBack: () -> Unit) {
    val layer = LocalNavLayer.current ?: return
    val entry = remember { NavBackEntry() }
    entry.enabled = enabled
    entry.onBack = onBack
    DisposableEffect(layer, entry) {
        layer.backs += entry
        onDispose { layer.backs -= entry }
    }
}

/** Shoulder, Start, Select, X and Y on this layer; a dialog's shortcuts mute the page's while it is up. */
@Composable
fun NavShortcut(vararg keys: NavKey, enabled: Boolean = true, priority: Int = 0, global: Boolean = false, onPress: (NavKey) -> Unit) {
    val layer = LocalNavLayer.current ?: return
    val entry = remember { NavShortcutEntry() }
    entry.keys = keys.toSet()
    entry.priority = priority
    entry.enabled = enabled
    entry.global = global
    entry.onPress = onPress
    DisposableEffect(layer, entry) {
        layer.shortcuts += entry
        onDispose { layer.shortcuts -= entry }
    }
}

/** LB / RB, the desktop's `emufii:bumper`: -1 or +1. */
@Composable
fun NavBumpers(enabled: Boolean = true, onStep: (Int) -> Unit) =
    NavShortcut(NavKey.L1, NavKey.R1, enabled = enabled) { onStep(if (it == NavKey.L1) -1 else 1) }

/** Called during composition, before the new page's targets exist: the newest preferred one gets the cursor. */
@Composable
fun NavLanding(key: Any?) {
    remember(key) {
        Nav.land()
        key
    }
}

/**
 * The rear panel's content, placed by the navigator below the top screen: Down off the bottom of the page
 * reaches it, Up comes back. Its stops hold a virtual cursor (the panel window never takes keys), A runs the
 * stop's `onActivate` (skyTap passes its click), and the ring is drawn on the panel.
 */
@Composable
fun NavPanel(modifier: Modifier = Modifier, home: NavLayerState? = null, content: @Composable () -> Unit) {
    val layer = remember(home) { Nav.newLayer() }
    val view = LocalView.current
    layer.composedIn = view
    layer.view = view
    if (layer.panelOf == null) layer.panelOf = home ?: Nav.panelHost()
    DisposableEffect(layer) {
        if (home == null) Nav.attachPanel(layer) else Nav.attachPanelTo(layer, home)
        onDispose { Nav.detachPanel(layer) }
    }
    Box(
        modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type == PointerEventType.Press) Nav.touched()
                }
            }
        },
        propagateMinConstraints = true
    ) {
        CompositionLocalProvider(
            LocalNavLayer provides layer, LocalNavGroup provides null, LocalNavRingClip provides null, LocalNavNameBar provides null, content = content,
        )
        CursorOverlay(view, layer, wide = true, Modifier.matchParentSize().zIndex(Float.MAX_VALUE))
        CursorName(view, layer, wide = true, Modifier.matchParentSize().zIndex(Float.MAX_VALUE))
    }
}

/**
 * The rear panel's stops of a layer over the page (a popup that puts its own table there): composed inside a
 * `DualOverlay`, they belong to [home], so Down from its last row and Up from the panel cross as they do for the page.
 */
@Composable
fun NavPanelOf(home: NavLayerState?, content: @Composable () -> Unit) {
    val layer = remember(home) { Nav.newLayer() }
    val view = LocalView.current
    layer.composedIn = view
    layer.view = view
    if (home != null) Nav.attachPanelTo(layer, home)
    DisposableEffect(layer) {
        if (home == null) return@DisposableEffect onDispose {}
        Nav.attachPanelTo(layer, home)
        onDispose { Nav.detachPanel(layer) }
    }
    CompositionLocalProvider(
        LocalNavLayer provides layer.takeIf { home != null }, LocalNavGroup provides null, LocalNavRingClip provides null, LocalNavNameBar provides null,
        content = content,
    )
}

/**
 * On an owner's item, after its `graphicsLayer`: the cursor then wraps the item as drawn, its scale animation
 * included, instead of bounds rebuilt from the lazy layout. Read through `NavOwner.itemRect(index)`.
 */
@Composable
fun Modifier.navItem(owner: NavOwner, index: Int): Modifier {
    DisposableEffect(owner, index) {
        onDispose {
            owner.items.remove(index)
            if (owner.ringed) Nav.moved.intValue++
        }
    }
    return this.onGloballyPositioned {
        owner.items[index] = it
        // An item scrolled or scaled inside a list that did not move: the ring follows it, under the finger too.
        if (owner.ringed) Nav.moved.intValue++
    }
}

private fun hasPad(): Boolean = InputDevice.getDeviceIds().any { id ->
    val sources = InputDevice.getDevice(id)?.sources ?: 0
    sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
        sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK
}

/**
 * Something laid over a stop that the ring passes under, a stamp across a line's corner: the cursor, drawn above
 * everything, leaves its outline out. [tilt] is the element's own rotation, in degrees, about its centre.
 */
class RingCover internal constructor() {
    internal var coordinates: LayoutCoordinates? = null
    internal var view: android.view.View? = null
    internal var radius = 0f
    internal var tilt = 0f
}

@Composable
fun Modifier.ringCover(radius: androidx.compose.ui.unit.Dp, tilt: Float = 0f): Modifier {
    val cover = remember { RingCover() }
    cover.view = LocalView.current
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { radius.toPx() }
    cover.radius = px
    cover.tilt = tilt
    DisposableEffect(cover) {
        Nav.covers += cover
        onDispose { Nav.covers -= cover }
    }
    return onGloballyPositioned {
        cover.coordinates = it
        Nav.moved.intValue++
    }
}
