package eu.emufii.app.ui.nav

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import eu.emufii.app.secondscreen.PanelLent
import android.view.MotionEvent
import android.view.View
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import eu.emufii.app.ui.Sfx
import kotlin.math.abs

/** A container that moves its own cursor (a lazy shelf, grid or list) and hands off at its edges. */
@Stable
abstract class NavOwner {
    var focused by mutableStateOf(false)
        internal set

    /** Its selection stays ringed under the finger. A line that only turns a value has none to keep. */
    internal open val rests: Boolean get() = true

    /** The cursor's ring is on this list: focused, or its selection kept under the finger. */
    internal val ringed: Boolean get() = focused || rests && Nav.resting?.owner === this

    internal var coordinates: LayoutCoordinates? = null

    /** Changes when the owner's own cursor moves: the ring glides to the new item. Read from snapshot state. */
    open val cursorKey: Any? get() = null

    /** False at the edge, or on an axis the owner does not hold: the navigator then looks around it. */
    abstract fun move(dir: NavDir): Boolean

    /** The items scrolled under a container that did not move: the ring is redrawn on them. */
    fun contentMoved() {
        Nav.moved.intValue++
    }

    /** The selected item in window coordinates, where a move leaving the owner starts from. */
    open fun origin(): Rect? = null

    /** The cursor arrives from elsewhere; [from] is the origin it left, in window coordinates. */
    open fun enter(from: Rect?, dir: NavDir?) {}

    /** A on the owner. False lets the key fall through to the focused container. */
    open fun activate(): Boolean = false

    /** B on the owner, before the layer's own back: true when it was spent inside (a mode left). */
    open fun back(): Boolean = false

    protected fun containerBounds(): Rect? = coordinates?.windowRect()

    /** Item coordinates registered with `Modifier.navItem`: the drawn bounds, the item's own scale included. */
    internal val items = HashMap<Int, LayoutCoordinates>()

    /** The selected item as drawn, when it registered itself; owners prefer it to bounds computed from layout. */
    fun itemRect(index: Int): Rect? = items[index]?.windowRect()

    /** The container's visible part: the ring is cut only where the item leaves it. */
    internal fun viewport(): Rect? = coordinates?.takeIf { it.isAttached }?.boundsInRoot()
}

internal fun LayoutCoordinates.windowRect(): Rect? {
    if (!isAttached || size.width == 0 || size.height == 0) return null
    return findRootCoordinates().localBoundingBoxOf(this, clipBounds = false)
}

/** [entry]: entered from outside, the cursor lands on the group's preferred stop (a section list's open one). */
class NavGroupKey internal constructor(internal val contain: NavAxis?, internal val chrome: Boolean, internal val entry: Boolean = false)

class NavTarget internal constructor(internal val layer: NavLayerState, internal val seq: Long, internal val key: Any?) {
    internal val requester = FocusRequester()
    internal var coordinates: LayoutCoordinates? = null
    internal var preferred = false
    /** Observable: a list's ring kept under the finger goes out when the list is disabled under a card. */
    internal var enabled by mutableStateOf(true)
    internal var owner: NavOwner? = null
    internal var group: NavGroupKey? = null
    internal var reshape: ((Rect) -> Rect)? = null
    internal var onActivate: (() -> Unit)? = null
    internal var onTextKey: ((KeyEvent) -> Boolean)? = null
    internal var registered = false
    internal var shape: Shape = DefaultRingShape
    internal var ringWidth: Dp = 4.dp
    internal var ringMax: Dp = 24.dp
    internal var ringHost: NavRingHost? = null
    internal var ringAbove: NavRingHost? = null
    /** A window the ring never crosses above or below, even whole on a stop near its edge: a list that scrolls under a header. */
    internal var ringClip: (() -> Rect?)? = null
    /** The scrolled box it sits in, if any: its ring is held inside. */
    internal var window: (() -> Rect?)? = null
    /** A bar under the stop instead of a ring round it: the carousel's covers, which a ring hid the edges of. */
    internal var bar = false
    internal var drawsOwnCursor by mutableStateOf(false)
    internal var softIn = false
    internal var held: androidx.compose.runtime.State<Boolean>? = null
    internal var cursorOpacity: androidx.compose.runtime.State<Float>? = null
    internal var lands = true
    /** What an icon without a word is called, for [CursorName]. Observable: it changes under the cursor. */
    internal var name by mutableStateOf<String?>(null)
    internal var nameBar: NavRingHost? = null

    internal fun bounds(): Rect? {
        val rect = coordinates?.windowRect() ?: return null
        return reshape?.invoke(rect) ?: rect
    }

    internal fun navBounds(): Rect? = bounds()?.let { layer.toNav(it) }

    internal val usable: Boolean get() = registered && enabled && (virtual || !PanelLent.upperApp) && bounds() != null

    /** Where the ring goes: the owner's selected item (none while it is scrolled away), else the element. */
    internal fun ringRect(): Rect? {
        if (held?.value == true) return null
        return owner?.let { return it.origin() } ?: ringHost?.coordinates?.windowRect() ?: coordinates?.windowRect()
    }

    /** What may cut the ring: the owner's viewport, else the element as its ancestors clip it. */
    internal fun visible(): Rect? = owner?.viewport() ?: (ringHost?.coordinates ?: coordinates)?.takeIf { it.isAttached }?.boundsInRoot()
}

private val DefaultRingShape = RoundedCornerShape(16.dp)

internal class NavBackEntry {
    var enabled = true
    var onBack: () -> Unit = {}
}

enum class NavKey {
    L1, R1, L2, R2, Start, Select, X, Y, L3, R3,

    /** LB and RB pressed together. Only where a layer asks for it are the two held back a moment, to tell them apart. */
    Shoulders,
}

internal class NavShortcutEntry {
    var keys: Set<NavKey> = emptySet()
    var priority = 0
    var enabled = true
    var global = false
    var onPress: (NavKey) -> Unit = {}
}

class NavLayerState internal constructor(internal val seq: Long) {
    internal val targets = mutableListOf<NavTarget>()
    internal var lastFocused: NavTarget? = null
    internal var lastPage: NavTarget? = null
    /** Per screen, for crossing between them: the top screen's last page stop, the panel's last stop. */
    internal var lastTopPage: NavTarget? = null
    internal var lastBottom: NavTarget? = null
    internal var onBack: (() -> Unit)? = null
    internal val backs = mutableListOf<NavBackEntry>()
    internal val shortcuts = mutableListOf<NavShortcutEntry>()
    internal var view: View? = null
    internal var composedIn: View? = null
    /** Set on the rear panel's layer: it belongs to the page layer below the top screen. */
    internal var panelOf: NavLayerState? = null
    internal var modes: InputModeManager? = null
    internal var focusManager: FocusManager? = null
    internal val park = FocusRequester()
    internal var hasFocus = false
    internal val panels = mutableListOf<NavLayerState>()
    /** Its own overlay draws its ring, in its own place among the window's layers. */
    internal var ringed = false
    /** A [NavCursorPlane] composed in the page: the page's ring is drawn there instead of over everything. */
    internal var planes by androidx.compose.runtime.mutableIntStateOf(0)

    /** A panel stop in the navigator's plane: the rear panel sits centred below the top screen. */
    internal fun toNav(rect: Rect): Rect {
        val host = panelOf?.composedIn ?: return rect
        val mine = composedIn ?: return rect
        return rect.translate((host.width - mine.width) / 2f, host.height + PANEL_GAP_PX)
    }
}

private const val PANEL_GAP_PX = 48f

/** In the layer itself, or on the rear panel attached below it. */
internal fun NavTarget.within(layer: NavLayerState?): Boolean = this.layer === layer || this.layer.panelOf === layer

internal val NavTarget.virtual: Boolean get() = layer.panelOf != null

/**
 * The one navigator, on the desktop's model: the D-pad and stick pick among the targets of the topmost layer,
 * an owner moves inside itself first, A presses, B closes the top layer or goes back.
 */
/** The right stick, which moves no cursor: whatever is on screen may turn with it, the shelf's case first. */
object RightStick {
    @Volatile var x = 0f
        private set
    @Volatile var y = 0f
        private set

    /** Called on every reading off centre: whatever sleeps at rest wakes to turn. */
    val listeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    fun read(event: MotionEvent) {
        x = dead(event.getAxisValue(MotionEvent.AXIS_Z))
        y = dead(event.getAxisValue(MotionEvent.AXIS_RZ))
        if (x != 0f || y != 0f) listeners.forEach { it() }
    }

    private fun dead(value: Float) = if (abs(value) < DEAD_ZONE) 0f else value

    private const val DEAD_ZONE = 0.15f
}

object Nav {
    private val layers = mutableListOf<NavLayerState>()
    private var seq = 0L

    /** When the player last pressed a key or touched the screen, uptime ms: heavy one-off work waits for a rest. */
    @Volatile
    var lastInputAt = 0L

    /** Observable: the cursor overlay of each window draws this one. */
    internal var current: NavTarget? by mutableStateOf(null)
        private set

    /** Observable: the last stop the cursor stood on, kept through a touch, so a list's selection stays ringed under the finger. */
    internal var resting: NavTarget? by mutableStateOf(null)
        private set

    /** Observable: the splash covers the app, and the cursor overlays, drawn above everything, would show through it. */
    var veiled by mutableStateOf(true)

    /** Observable: a case held up close covers its row, and the row's cursor would show through it. */
    var lifted by mutableStateOf(false)

    /**
     * Observable: a page changing under the ring. It goes out where it stood, as under the finger, and comes back on
     * the new page's stop only once the page has arrived: landed during the page's entrance, it slid and faded with it.
     */
    var paused by mutableStateOf(false)

    /** What the ring passes under: see [RingCover]. */
    internal val covers = java.util.concurrent.CopyOnWriteArrayList<RingCover>()

    /** When the last direction was taken, `System.nanoTime`: the ring's flight is timed from the press. */
    @Volatile
    internal var steppedAt = 0L

    /** Bumped when the focused target moves on screen, so the overlay redraws while a page scrolls. */
    internal val moved = mutableIntStateOf(0)


    /** Observable: the rear panel's display stays in touch mode, so its ring follows the top screen's input. */
    internal var keyboard by mutableStateOf(false)
        private set

    private var density = 1f

    private val main = Handler(Looper.getMainLooper())

    internal fun newLayer(): NavLayerState = NavLayerState(++seq)

    internal fun newTarget(layer: NavLayerState, key: Any?): NavTarget = NavTarget(layer, ++seq, key)

    private val top: NavLayerState? get() = layers.lastOrNull()

    /** Observable: a ring only shows in the top layer, the page's goes out under a dialog. */
    internal var topLayer by mutableStateOf<NavLayerState?>(null)
        private set

    internal fun setDensity(value: Float) {
        density = value
    }

    internal fun setKeyboard(on: Boolean) {
        val was = keyboard
        keyboard = on
        if (on && !was) {
            val layer = top ?: return
            // The rail's first row is where Android puts focus on the first key after a touch, not a choice.
            current?.takeIf { it.group?.chrome == true }?.let { moveCursor(it, false) }
            if (current?.within(layer) != true) requestLanding(layer, mark = 0L, force = false)
        }
    }

    /** A finger on the rear panel: the top screen's input mode never hears of it. */
    internal fun touched() {
        if (keyboard) keyboard = false
    }

    private val rootLayer: NavLayerState? get() = layers.firstOrNull()

    internal fun attachPanel(layer: NavLayerState) {
        val root = rootLayer ?: return
        layer.panelOf = root
        root.panels += layer
        // The panel window opens once the app is in front, after the page's landing: land again on its stops.
        if (keyboard && top === root && (current == null || current?.group?.chrome == true)) {
            requestLanding(root, mark = layer.seq, force = true)
        }
    }

    internal fun detachPanel(layer: NavLayerState) {
        val home = layer.panelOf
        home?.panels?.remove(layer)
        if (current?.layer === layer) {
            current = null
            (home ?: rootLayer)?.let { requestLanding(it, mark = 0L, force = false) }
        }
    }

    /** A layer over the page that owns the rear panel while it is up: Down and Up cross to it as they do for the page. */
    internal fun attachPanelTo(layer: NavLayerState, home: NavLayerState) {
        layer.panelOf = home
        if (layer !in home.panels) home.panels += layer
    }

    /** Observable: the cursor is on the rear panel of the top layer. */
    val onPanel: Boolean get() = current?.let { it.virtual && it.within(top) } == true

    /** The top layer's rear panel, on its remembered stop; false when it has none. */
    fun toPanel(): Boolean {
        val layer = top ?: return false
        if (onPanel) return true
        val to = enterPanel(layer) ?: return false
        if (!focus(to)) return false
        Sfx.hover()
        return true
    }

    /** Back up from the rear panel to the top screen's last stop. */
    fun toTop(): Boolean {
        val layer = top ?: return false
        if (!onPanel) return false
        val to = enterTop(layer) ?: return false
        if (!focus(to)) return false
        Sfx.hover()
        return true
    }

    internal fun panelHost(): NavLayerState? = rootLayer

    internal fun push(layer: NavLayerState) {
        stopHold()
        settle()
        layers += layer
        topLayer = layer
        requestLanding(layer, mark = 0L, force = true)
    }

    internal fun pop(layer: NavLayerState) {
        val wasTop = top === layer
        if (closing === layer) closing = null
        layers.remove(layer)
        topLayer = top
        if (current?.layer === layer) current = null
        if (landingLayer === layer) landingLayer = null
        if (!wasTop) return
        stopHold()
        settle()
        val below = top ?: return
        val back = below.lastFocused?.takeIf { it.usable }
        if (back != null && keyboard) {
            moveCursor(back, true)
            main.post { if (top === below) focus(back) }
        } else {
            requestLanding(below, mark = 0L, force = false)
        }
    }

    internal fun register(target: NavTarget) {
        target.registered = true
        target.layer.targets += target
        // A page's (or the panel's) preferred stop composed late, the rear panel's carousel above all: it takes the
        // cursor from the rail's first row, where Android left it, as long as the player has not moved yet.
        val home = target.layer.panelOf ?: target.layer
        if (target.preferred && target.group?.chrome != true && keyboard && !playerMoved && top === home &&
            (current == null || current?.group?.chrome == true)
        ) {
            requestLanding(home, mark = target.seq - 1, force = true)
        }
    }

    /** Whether the player has moved the cursor since the last page change. */
    private var playerMoved = false

    internal fun unregister(target: NavTarget) {
        target.registered = false
        target.layer.targets.remove(target)
        if (target.layer.lastFocused === target) target.layer.lastFocused = null
        if (target.layer.lastPage === target) target.layer.lastPage = null
        target.layer.panelOf?.let {
            if (it.lastFocused === target) it.lastFocused = null
            if (it.lastPage === target) it.lastPage = null
        }
        target.layer.panelOf?.let {
            if (it.lastBottom === target) it.lastBottom = null
        }
        if (target.layer.lastTopPage === target) target.layer.lastTopPage = null
        if (railReturn === target) railReturn = null
        if (resting === target) resting = null
        if (current === target) {
            current = null
            target.owner?.focused = false
            landAfter(target)
        }
    }

    private fun landAfter(target: NavTarget) {
        val home = target.layer.panelOf ?: target.layer
        if (top === home) requestLanding(home, mark = 0L, force = false)
    }

    /** [stop] went with its face or page while its surface stays up with other stops: a sub-menu left, not a popup closing. */
    internal fun leftForSibling(stop: NavTarget): Boolean =
        (!stop.registered || !stop.enabled) && canFadeOn(stop.layer) &&
            stop.layer.targets.any { it !== stop && it.registered && it.enabled && it.group?.chrome != true }

    internal fun canFadeOn(layer: NavLayerState): Boolean {
        val front = topLayer ?: return false
        return layer !== closing && (layer === front || layer.panelOf === front) &&
            (current?.layer ?: layer) === layer
    }

    /** Back from another app: a stop switched off or gone while it was away left the cursor nowhere. */
    internal fun resumed() {
        val layer = top ?: return
        if (current?.let { it.within(layer) && it.usable } != true) requestLanding(layer, mark = 0L, force = false)
    }

    internal fun focusChanged(target: NavTarget, has: Boolean) = moveCursor(target, has)

    /** From Compose's focus: the rear panel's window hands its first row focus by itself, which is not a move. */
    internal fun composeFocus(target: NavTarget, has: Boolean) {
        if (target.virtual || has && PanelLent.upperApp) return
        // The first key after a touch: Android leaves touch mode by giving the window's first control focus, and keeps the
        // key. Taken as a move, the cursor woke on the back button.
        if (has && !keyboard && target !== expecting && target.layer.modes?.inputMode == InputMode.Keyboard) {
            main.post {
                if (keyboard) return@post
                setKeyboard(true)
                top?.let { wake(it, moving = false) }
            }
            return
        }
        // The rail is entered by the navigator only: Android hands it focus as the window's first control when the
        // focused one goes (a popup closing), and taken as a move, the cursor stayed on the rail and opened it.
        if (has && keyboard && target.group?.chrome == true && target !== expecting) {
            val previous = current
            main.post {
                if (current !== previous) return@post
                val layer = top ?: return@post
                val back = current?.takeIf { it.usable && it.within(layer) && it.group?.chrome != true }
                if (back != null) focus(back) else {
                    rootLayer?.park?.let { runCatching { it.requestFocus() } }
                    requestLanding(layer, mark = 0L, force = false)
                }
            }
            return
        }
        val cur = current
        // A dialog window closing, or the cursor parking on the panel, makes Android hand the top window's focus to
        // its first control (the rail): for a moment after, a focus move the navigator did not ask for is undone.
        if (keyboard && SystemClock.uptimeMillis() < settleUntil && target !== expecting && cur != null && cur.usable && cur.within(top)) {
            if (cur === target && !has) return
            if (cur !== target) {
                if (has) main.post { if (current === cur) focus(cur) }
                return
            }
        }
        moveCursor(target, has)
    }

    private var expecting: NavTarget? = null
    private var settleUntil = 0L

    private fun settle() {
        settleUntil = SystemClock.uptimeMillis() + SETTLE_MS
    }

    /** Observable: the cursor left the rail for a page still coming; its ring goes out at once, not over the folding rail. */
    internal var departing by mutableStateOf(false)
        private set

    /** Observable: the layer B is dismissing; its ring goes out at once instead of riding its exit down the screen. */
    internal var closing by mutableStateOf<NavLayerState?>(null)
        private set

    private fun moveCursor(target: NavTarget, has: Boolean) {
        if (has) {
            departing = false
            if (target.layer !== closing) closing = null
            if (current !== target) current?.owner?.focused = false
            current = target
            target.layer.lastFocused = target
            if (target.group?.chrome != true) target.layer.lastPage = target
            // A panel stop is the page's too: closing a menu over the page brings the cursor back to it.
            target.layer.panelOf?.let {
                it.lastFocused = target
                it.lastPage = target
                it.lastBottom = target
            }
            if (!target.virtual && target.group?.chrome != true) {
                target.layer.lastTopPage = target
                if (target.layer === rootLayer) railReturn = null
            }
            target.owner?.focused = true
            resting = target
        } else if (current === target) {
            current = null
            target.owner?.focused = false
            // Switched off under the cursor (a session's step done), it hands the cursor on as a stop that goes does.
            if (!target.enabled) landAfter(target)
        }
    }

    /** Lands the cursor on the newest page's preferred target; called when the screen changes. */
    fun land() {
        playerMoved = false
        val layer = top ?: return
        requestLanding(layer, mark = seq, force = true)
    }

    /** Lands on the page's preferred stop among those already there: a layer over the page held the cursor while it changed. */
    fun landOnPage() {
        playerMoved = false
        val layer = top ?: return
        requestLanding(layer, mark = 0L, force = true)
    }

    private var landingLayer: NavLayerState? = null
    private var landingMark = 0L
    private var landingForce = false
    private var landingFrames = 0

    private val landingFrame = Choreographer.FrameCallback { tryLand() }

    private fun requestLanding(layer: NavLayerState, mark: Long, force: Boolean) {
        if (landingLayer === layer && landingForce && !force) return
        landingLayer = layer
        landingMark = mark
        landingForce = force
        landingFrames = 0
        Choreographer.getInstance().removeFrameCallback(landingFrame)
        Choreographer.getInstance().postFrameCallback(landingFrame)
    }

    private fun tryLand() {
        val layer = landingLayer ?: return
        if (top !== layer) {
            landingLayer = null
            return
        }
        landingFrames++
        // Under the finger nothing takes focus, but a list coming back still shows its selection ringed.
        if (!keyboard) {
            val list = layer.landable().firstOrNull { it.owner?.rests == true && it.lands && it.usable && it.seq > landingMark }
            if (list != null) {
                resting = list
                landingLayer = null
            } else if (landingFrames < LANDING_FRAMES) Choreographer.getInstance().postFrameCallback(landingFrame)
            else landingLayer = null
            return
        }
        val settled = current?.takeIf {
            it.layer === layer && it.usable && it.seq > landingMark && it.lands && it.group?.chrome != true &&
                (it.preferred || playerMoved)
        }
        // Never settled on the rail: Android hands its first row the focus on the first key after a touch.
        val kept = current?.takeIf { it.within(layer) && it.usable && it.group?.chrome != true }
        if (settled != null || (!landingForce && kept != null)) {
            landingLayer = null
            return
        }
        val fresh = layer.landable().filter { it.seq > landingMark }
        val pool = pageFirst(fresh.filter { it.usable })
        // The page's own stop, there but held off by something over it (a case flying back to the row), is waited for:
        // landed elsewhere meanwhile, the cursor showed on the apps door for the frames before the row took it back.
        val awaited = fresh.any { it.preferred && it.registered && !it.enabled && it.group?.chrome != true }
        // The rail's tab is preferred too: picked while the panel's stops were a frame away, it opened the rail for three frames.
        val pick = pool.lastOrNull { it.preferred && it.group?.chrome != true }
            ?: if (landingFrames >= LANDING_PATIENCE && !awaited) pool.lastOrNull { it.preferred } ?: firstOf(pool) else null
        // B on a popup's inner face (the card's Images or Infos) marks the layer closing, then only swaps the face: a
        // landing inside the layer says it stays, and its ring comes back.
        if (pick != null && pick.layer === closing) closing = null
        // A dialog's window may refuse the first request while it is still being shown.
        if (pick != null && focus(pick)) {
            landingLayer = null
            return
        }
        if (landingFrames < LANDING_FRAMES) Choreographer.getInstance().postFrameCallback(landingFrame)
        else landingLayer = null
    }

    /** A page may put its landing stop on the rear panel (the Join keypad): the panel's stops count as the page's. */
    private fun NavLayerState.landable(): List<NavTarget> = targets + panels.flatMap { it.targets }

    /** The rail and the bottom plate are reached by moving, never landed on while the page has a stop. */
    private fun pageFirst(pool: List<NavTarget>): List<NavTarget> =
        pool.filter { it.group?.chrome != true && it.lands }.ifEmpty { pool }

    private fun firstOf(pool: List<NavTarget>): NavTarget? {
        val rects = pool.map { it.navBounds() ?: Rect.Zero }
        return pool.getOrNull(NavGeometry.first(rects, ROW_SLACK_DP * density))
    }

    private fun landNow(layer: NavLayerState): Boolean {
        val pool = pageFirst(layer.landable().filter { it.usable })
        val pick = layer.lastPage?.takeIf { it.usable }
            ?: pool.lastOrNull { it.preferred }
            ?: firstOf(pool)
            ?: return false
        focus(pick)
        Sfx.hover()
        return true
    }

    private fun focus(target: NavTarget): Boolean {
        if (PanelLent.upperApp && !target.virtual) return false
        // Focus does not cross windows, and the panel's never takes keys: its stops hold a virtual cursor.
        if (target.virtual) {
            // Left without focus, the top screen gets it back from Android on its first control (the rail opened).
            settle()
            target.layer.panelOf?.park?.let { runCatching { it.requestFocus() } }
            focusChanged(target, true)
            return true
        }
        // A dialog's window starts in touch mode for Compose, where a clickable cannot take focus.
        if (keyboard) target.layer.modes?.let { if (it.inputMode != InputMode.Keyboard) it.requestInputMode(InputMode.Keyboard) }
        expecting = target
        val ok = runCatching { target.requester.requestFocus() }.getOrDefault(false)
        expecting = null
        if (ok) focusChanged(target, true)
        return ok
    }

    /** One step in [dir]; true when the press is spent, moved or not. */
    /**
     * One step in [dir]; true when the press is spent, moved or not. Each screen is its own space: the current group
     * first (the open rail, a menu), then the rest of this screen, and only when nothing lies that way on it, the
     * other screen (Down off the top screen, Up off the panel), entered on its remembered or preferred stop.
     */
    fun move(dir: NavDir): Boolean {
        playerMoved = true
        steppedAt = System.nanoTime()
        val layer = top ?: return false
        val cur = current?.takeIf { it.within(layer) && it.usable }
        if (cur != null && cur.layer === closing) closing = null
        if (cur == null) {
            // Parked between the rail and the page it chose: Compose's traversal would take the press back to the rail.
            if (departing) return true
            if (layer.hasFocus && !PanelLent.upperApp) return false
            return landNow(layer)
        }
        val owner = cur.owner
        if (owner != null && owner.move(dir)) {
            Sfx.hover()
            return true
        }
        val from = (owner?.origin() ?: cur.bounds())?.let { cur.layer.toNav(it) } ?: return owner != null
        val tolerance = EDGE_TOLERANCE_DP * density
        val onPanel = cur.virtual
        val screen = (layer.targets + layer.panels.flatMap { it.targets })
            .filter { it !== cur && it.usable && it.virtual == onPanel }
        val group = cur.group

        if (group != null) {
            val siblings = screen.filter { it.group === group }
            // Only the rail's head opens sideways onto voice. Right from a tab still returns to the page.
            val candidates = if (group.chrome && group.contain == NavAxis.Vertical && dir.isHorizontal) {
                siblings.filter { target -> target.navBounds()?.let { it.top < from.bottom && it.bottom > from.top } == true }
            } else siblings
            pick(from, candidates, dir, tolerance)?.let { return go(cur, it, dir, from) }
        }
        // Out of the rail, back to where this screen's page was left, as the desktop's rail returns to the game.
        if (group?.chrome == true && dir.isHorizontal && !onPanel) {
            val page = layer.lastTopPage?.takeIf { it.usable && it !== cur && !it.virtual }
            val rect = page?.navBounds()
            if (page != null && rect != null && NavGeometry.score(from, rect, dir, tolerance, page.owner != null) != null) {
                return go(cur, page, dir, from, returning = true)
            }
        }
        if (group?.contain?.holds(dir) != true) {
            // The rail is entered sideways and the bottom plate from above, never along their own axis from the page.
            val rest = (if (group == null) screen else screen.filter { it.group !== group })
                .filter { t -> t.group === group || t.group?.chrome != true || t.group?.contain?.holds(dir) != true }
            pick(from, rest, dir, tolerance)?.let { best ->
                val into = best.group
                if (into != null && (into.chrome || into.entry) && into !== group) {
                    rest.lastOrNull { it.group === into && it.preferred }?.let { return go(cur, it, dir, from) }
                }
                return go(cur, best, dir, from)
            }
        }
        // A group held both ways is a popup's: the cursor stays on its screen.
        if (layer.panels.isNotEmpty() && group?.contain != NavAxis.Both) {
            // A two-screen page may leave nothing on the top screen but its art: Right out of the rail goes below.
            if (group?.chrome == true && !onPanel && dir == NavDir.Right) enterPanel(layer)?.let { return go(cur, it, dir, from, returning = true) }
            if (!onPanel && dir == NavDir.Down) enterPanel(layer)?.let { return go(cur, it, dir, from, returning = true) }
            if (onPanel && dir == NavDir.Up && !PanelLent.upperApp) enterTop(layer)?.let { return go(cur, it, dir, from, returning = true) }
        }
        // The panel lent to an app: Down off the top screen takes it back, as Down would reach it.
        if (!onPanel && dir == NavDir.Down && PanelLent.lent) {
            PanelLent.lent = false
            Sfx.hover()
            return true
        }
        // A dead end stays put, as on the desktop: handing the key to Compose's traversal let the cursor leap.
        return true
    }

    /** The panel where the cursor last was on it, else its preferred stop, else its first. */
    private fun enterPanel(root: NavLayerState): NavTarget? {
        val pool = root.panels.flatMap { it.targets }.filter { it.usable }
        return root.lastBottom?.takeIf { it.usable && it in pool }
            ?: pool.lastOrNull { it.preferred }
            ?: firstOf(pool.filter { it.lands }.ifEmpty { pool })
    }

    /** The top screen's last page stop, else its preferred one, else the active rail tab. */
    private fun enterTop(root: NavLayerState): NavTarget? {
        val pool = root.targets.filter { it.usable }
        val page = pool.filter { it.group?.chrome != true }
        return root.lastTopPage?.takeIf { it.usable && it in page }
            ?: page.lastOrNull { it.preferred }
            ?: pool.lastOrNull { it.group?.chrome == true && it.preferred }
            ?: firstOf(page.filter { it.lands }.ifEmpty { page }.ifEmpty { pool })
    }

    /** Start: the rail on the top screen, from wherever the cursor is; Start again or B goes back there. */
    fun openRail(): Boolean {
        if (PanelLent.upperApp) return false
        val root = rootLayer ?: return false
        if (top !== root) return false
        val cur = current
        if (cur?.group?.chrome == true) {
            val back = railReturn?.takeIf { it.usable } ?: pageOf(root)
            railReturn = null
            if (back != null) {
                focus(back)
                Sfx.hover()
            }
            return true
        }
        val tab = root.targets.lastOrNull { it.group?.chrome == true && it.preferred && it.usable }
            ?: root.targets.firstOrNull { it.group?.chrome == true && it.usable }
            ?: return false
        if (!focus(tab)) return false
        railReturn = cur
        if (landingLayer === root) landingLayer = null
        Sfx.hover()
        return true
    }

    private var railReturn: NavTarget? = null

    internal fun railOrigin(): NavTarget? = railReturn?.takeIf { it.usable } ?: rootLayer?.let(::pageOf)

    internal fun restoreRailItem(key: Any, origin: NavTarget?): Boolean {
        val root = rootLayer?.takeIf { it === top } ?: return false
        val item = root.targets.firstOrNull { it.key == key && it.group?.chrome == true && it.usable } ?: return false
        if (!focus(item)) return false
        if (landingLayer === root) landingLayer = null
        railReturn = origin?.takeIf { it.usable }
        return true
    }

    /**
     * A tab chosen on the rail: the rail folds at once and the cursor leaves it, the new page or popup landing it.
     * Off the rail, or when the tab changes nothing, the cursor goes back where the rail was opened from.
     */
    fun leaveRail(changes: Boolean) {
        val root = rootLayer ?: return
        val cur = current ?: return
        if (top !== root || cur.group?.chrome != true || !cur.within(root)) return
        val back = railReturn?.takeIf { it.usable } ?: pageOf(root)
        railReturn = null
        if (!changes) {
            back?.let { focus(it) }
            return
        }
        // A popup closing returns to lastFocused: the tab that opened it would open the rail again.
        root.lastFocused = back
        departing = true
        moveCursor(cur, false)
        settle()
        runCatching { root.park.requestFocus() }
    }

    /** Where B or Start sends the cursor out of a rail it was not opened onto: the page, on whichever screen holds it. */
    private fun pageOf(root: NavLayerState): NavTarget? =
        root.lastTopPage?.takeIf { it.usable && !it.virtual }
            ?: root.lastBottom?.takeIf { it.usable }
            ?: pageFirst(root.landable().filter { it.usable }).let { pool -> pool.lastOrNull { it.preferred && it.group?.chrome != true } ?: firstOf(pool) }
                ?.takeIf { it.group?.chrome != true }

    internal fun focusPageBelow(): Boolean {
        val root = rootLayer?.takeIf { it === top } ?: return false
        val target = enterPanel(root) ?: pageOf(root) ?: return false
        return focus(target)
    }

    private fun pick(from: Rect, pool: List<NavTarget>, dir: NavDir, tolerance: Float): NavTarget? {
        if (pool.isEmpty()) return null
        val rects = pool.map { it.navBounds() ?: Rect.Zero }
        return pool.getOrNull(NavGeometry.best(from, rects, dir, tolerance) { pool[it].owner != null })
    }

    private fun go(from: NavTarget, to: NavTarget, dir: NavDir, origin: Rect, returning: Boolean = false): Boolean {
        if (!returning) to.owner?.enter(origin, dir)
        if (!focus(to)) return true
        Sfx.hover()
        return true
    }

    /** Android recycles input event objects: a new press is often the previous one's object, so events are told apart by content. */
    private data class Stamp(val time: Long, val action: Int, val code: Int, val repeat: Int, val device: Int, val scan: Int)

    private fun KeyEvent.stamp() = Stamp(eventTime, action, keyCode, repeatCount, deviceId, scanCode)

    private var lastPre: Stamp? = null
    private var lastPreResult = false
    private var lastPost: Stamp? = null
    private var lastPostResult = false
    private val swallowUp = mutableSetOf<Int>()

    /**
     * When the last pad key no shortcut took went down. Android sends it again under the same time as another key, for
     * most of them a centre press on what the cursor is on, and does not always mark it as a fallback. The one it
     * sends for X only erases, which a text wants.
     */
    private var untaken = 0L

    /** Before any page handler: OS repeats, the held-direction timer, shortcuts, an unfocused layer. */
    internal fun pre(event: KeyEvent, view: View): Boolean {
        val stamp = event.stamp()
        if (stamp == lastPre) return lastPreResult
        lastPre = stamp
        lastPreResult = preOnce(event, view)
        return lastPreResult
    }

    private fun preOnce(event: KeyEvent, view: View): Boolean {
        val code = event.keyCode
        bothHeld(event)
        val dir = dirOf(code)
        val synthetic = event.scanCode == SYNTHETIC_SCAN
        if (event.action == KeyEvent.ACTION_UP) {
            // The repeat's own key-up must not end the hold that sent it.
            if (dir != null && heldKey == code && !synthetic) stopHold()
            shoulderUp(code)
            return swallowUp.remove(code)
        }
        if (event.action != KeyEvent.ACTION_DOWN) return false
        lastInputAt = android.os.SystemClock.uptimeMillis()
        // Under the splash the app is still loading: nothing behind it may move, on either screen.
        if (veiled) {
            swallowUp += code
            return true
        }
        if (!keyboard && !synthetic) {
            setKeyboard(true)
            val layer = top
            if ((dir != null || code in WAKE_KEYS) && layer != null && wake(layer, moving = dir != null)) {
                swallowUp += code
                if (dir != null) padEcho(dir, event.eventTime, fromMotion = false)
                return true
            }
        }
        val textTarget = current
        if (!synthetic && event.isFromSource(InputDevice.SOURCE_KEYBOARD) && textTarget?.onTextKey != null &&
            textTarget.within(top) && textTarget.usable && textTarget.onTextKey?.invoke(event) == true) {
            swallowUp += code
            return true
        }
        if (event.downTime == untaken && dir == null && navKeyOf(code) == null && code != KeyEvent.KEYCODE_DEL) {
            swallowUp += code
            return true
        }
        if (dir != null && !synthetic) {
            if (event.repeatCount > 0) return true
            if (padEcho(dir, event.eventTime, fromMotion = false)) {
                swallowUp += code
                return true
            }
            startHold(dir, code, view)
        }
        // A held B repeats, and an unhandled repeat comes back from Android as a fallback BACK that finishes the app.
        if (code in B_KEYS && !synthetic) {
            swallowUp += code
            if (event.repeatCount > 0) return true
            // Some pads send BACK with B, or Android's fallback BACK follows it: the second within the window is the same press.
            if (SystemClock.uptimeMillis() - lastBackAt < BACK_ECHO_MS && code != lastBackCode) return true
            lastBackAt = SystemClock.uptimeMillis()
            lastBackCode = code
            // BACK never reaches the activity: at the root, Android would finish it.
            if (code == KeyEvent.KEYCODE_BACK) {
                back(view)
                return true
            }
        }
        if (event.repeatCount > 0) return false
        val layer = top ?: return false
        if (dir != null && current?.layer !== layer && !layer.hasFocus) return move(dir)
        // The top screen keeps its focus while the cursor is on the panel (clearing it made Android hand it to
        // the first control and open the rail): the page's own handlers must not see these keys.
        if (dir != null && current?.virtual == true && current?.within(layer) == true) return move(dir)
        // On the rear panel no window of ours holds focus: A and B are answered here.
        if (current?.virtual == true && current?.within(layer) == true) {
            when (code) {
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    swallowUp += code
                    press(view)
                    return true
                }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_ESCAPE -> {
                    swallowUp += code
                    return back(view)
                }
            }
        }
        val key = navKeyOf(code) ?: return false
        if ((key == NavKey.L1 || key == NavKey.R1) && shoulderDown(code, key, layer)) return true
        val entry = shortcutFor(layer, key)
        if (entry == null) {
            untaken = event.downTime
            return false
        }
        swallowUp += code
        if (echo(key)) return true
        Sfx.click()
        entry.onPress(key)
        return true
    }

    /** Start and Select held together for [BOTH_HOLD_MS]; each one's own press has already been answered. */
    var onStartSelectHeld: (() -> Unit)? = null
    private val bothDown = mutableSetOf<Int>()
    private val bothFire = Runnable { onStartSelectHeld?.invoke() }

    private fun bothHeld(event: KeyEvent) {
        val code = event.keyCode
        if (code != KeyEvent.KEYCODE_BUTTON_START && code != KeyEvent.KEYCODE_BUTTON_SELECT) return
        if (event.action == KeyEvent.ACTION_UP) {
            bothDown -= code
            main.removeCallbacks(bothFire)
        } else if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && bothDown.add(code) && bothDown.size == 2) {
            main.postDelayed(bothFire, BOTH_HOLD_MS)
        }
    }

    /** The window left with a key down never sees it come up. */
    internal fun keysLost() {
        bothDown.clear()
        main.removeCallbacks(bothFire)
    }

    private val shouldersHeld = mutableSetOf<Int>()
    private var heldBack: NavKey? = null
    private var heldBackCode = 0
    private val letGo = Runnable { releaseHeldBack() }

    /**
     * LB or RB down where the top layer answers both together: held back up to [CHORD_MS] for the other one. Released
     * first, or past the wait, it is a plain bumper. The other arriving while it is down is the chord, even after the
     * wait: the first then stepped once already.
     */
    private fun shoulderDown(code: Int, key: NavKey, layer: NavLayerState): Boolean {
        shouldersHeld += code
        val chord = shortcutFor(layer, NavKey.Shoulders) ?: return false
        swallowUp += code
        if (shouldersHeld.size >= 2) {
            main.removeCallbacks(letGo)
            heldBack = null
            Sfx.click()
            chord.onPress(NavKey.Shoulders)
            return true
        }
        heldBack = key
        heldBackCode = code
        main.removeCallbacks(letGo)
        main.postDelayed(letGo, CHORD_MS)
        return true
    }

    private fun shoulderUp(code: Int) {
        shouldersHeld -= code
        if (heldBack != null && heldBackCode == code) {
            main.removeCallbacks(letGo)
            releaseHeldBack()
        }
    }

    private fun releaseHeldBack() {
        val key = heldBack ?: return
        heldBack = null
        val entry = top?.let { shortcutFor(it, key) } ?: return
        if (echo(key)) return
        Sfx.click()
        entry.onPress(key)
    }

    /** The highest priority, then the newest: the shell's Start outranks a page's. A [NavShortcutEntry.global] one of
     * any layer answers when the top layer has none for the key: the notch's ZR, over a popup or a settings face. */
    private fun shortcutFor(layer: NavLayerState, key: NavKey): NavShortcutEntry? =
        best(layer.shortcuts, key) ?: best(layers.filter { it !== layer }.flatMap { it.shortcuts }.filter { it.global }, key)

    private fun best(entries: List<NavShortcutEntry>, key: NavKey): NavShortcutEntry? =
        entries.withIndex()
            .filter { it.value.enabled && key in it.value.keys }
            .maxWithOrNull(compareBy<IndexedValue<NavShortcutEntry>> { it.value.priority }.thenBy { it.index })
            ?.value

    private var lastShortcut: NavKey? = null
    private var lastShortcutAt = 0L

    /** The Odin Controller sends a trigger as a key and as an axis: the second within 150 ms is the same pull. */
    private fun echo(key: NavKey): Boolean {
        val now = SystemClock.uptimeMillis()
        val same = key == lastShortcut && now - lastShortcutAt < SHORTCUT_ECHO_MS
        lastShortcut = key
        lastShortcutAt = now
        return same
    }

    /** After the page's own handlers declined: geometric moves, A, B. */
    internal fun post(event: KeyEvent, view: View): Boolean {
        val stamp = event.stamp()
        if (stamp == lastPost) return lastPostResult
        lastPost = stamp
        lastPostResult = postOnce(event, view)
        return lastPostResult
    }

    private fun postOnce(event: KeyEvent, view: View): Boolean {
        val code = event.keyCode
        if (event.action == KeyEvent.ACTION_UP) {
            if (code == KeyEvent.KEYCODE_BUTTON_A && pressing) {
                pressing = false
                synthesize(view, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.ACTION_UP)
                return true
            }
            return swallowUp.remove(code)
        }
        if (event.action != KeyEvent.ACTION_DOWN) return false
        dirOf(code)?.let { dir ->
            if (event.repeatCount > 0 && event.scanCode != SYNTHETIC_SCAN) return true
            return move(dir)
        }
        if (event.repeatCount > 0) return false
        return when (code) {
            KeyEvent.KEYCODE_BUTTON_A -> press(view)
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_ESCAPE -> {
                swallowUp += code
                back(view)
            }
            else -> false
        }
    }

    private var pressing = false

    private fun press(view: View): Boolean {
        val cur = current?.takeIf { it.within(top) } ?: return false
        cur.onActivate?.let {
            Sfx.click()
            it()
            swallowUp += KeyEvent.KEYCODE_BUTTON_A
            return true
        }
        if (cur.owner?.activate() == true) {
            Sfx.click()
            swallowUp += KeyEvent.KEYCODE_BUTTON_A
            return true
        }
        if (cur.virtual) return true
        pressing = true
        synthesize(view, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.ACTION_DOWN)
        return true
    }

    /** B: the top layer's own handlers, then its dismissal, then the window's back. */
    fun back(view: View? = null): Boolean {
        val layer = top ?: return false
        if (current?.takeIf { it.within(layer) }?.owner?.back() == true) {
            Sfx.click()
            return true
        }
        if (current?.group?.chrome == true && layer === rootLayer) {
            (railReturn?.takeIf { it.usable } ?: pageOf(layer))?.let {
                railReturn = null
                focus(it)
                Sfx.hover()
                return true
            }
        }
        layer.backs.lastOrNull { it.enabled }?.let {
            it.onBack()
            return true
        }
        layer.onBack?.let {
            if (layer !== rootLayer) closing = layer
            it()
            return true
        }
        // A BACK key would be dropped: with `enableOnBackInvokedCallback` Android 13 only runs the dispatcher.
        val dispatcher = (layer.view ?: view)?.findViewTreeOnBackPressedDispatcherOwner()?.onBackPressedDispatcher
            ?: return false
        // Nothing to go back to: the desktop stays put, and B is the button a pad presses most.
        if (dispatcher.hasEnabledCallbacks()) main.post {
            systemBack = true
            try {
                dispatcher.onBackPressed()
            } finally {
                systemBack = false
            }
        }
        return true
    }

    private var systemBack = false
    private var lastBackAt = 0L
    private var lastBackCode = 0

    /**
     * The activity's last back callback: the gesture and any BACK that got past [pre] go through the navigator, and
     * one the navigator itself sent on finds nothing below, so the app never quits from its root.
     */
    fun backFromSystem(view: View) {
        if (!systemBack) back(view)
    }

    /** Posted, never nested in the dispatch of the key that caused it. */
    private fun synthesize(view: View, code: Int, action: Int) {
        main.post {
            val now = SystemClock.uptimeMillis()
            val event = KeyEvent(
                now, now, action, code, 0, 0,
                KeyCharacterMap.VIRTUAL_KEYBOARD, SYNTHETIC_SCAN, 0, InputDevice.SOURCE_KEYBOARD
            )
            view.rootView.dispatchKeyEvent(event)
        }
    }

    private var held: NavDir? = null
    private var heldKey = 0
    private var heldView: View? = null
    private var heldCount = 0

    private val repeater = object : Runnable {
        override fun run() {
            val dir = held ?: return
            heldCount++
            step(dir)
            main.postDelayed(this, repeatDelay(heldCount))
        }
    }

    private fun startHold(dir: NavDir, key: Int, view: View) {
        stopHold()
        held = dir
        heldKey = key
        heldView = view
        heldCount = 0
        main.postDelayed(repeater, FIRST_REPEAT_MS)
    }

    internal fun stopHold() {
        held = null
        heldKey = 0
        heldView = null
        main.removeCallbacks(repeater)
    }

    private fun repeatDelay(count: Int): Long =
        (REPEAT_MS - (count - ACCELERATE_AFTER).coerceAtLeast(0) * ACCELERATE_STEP_MS).coerceAtLeast(REPEAT_FLOOR_MS)

    /** Through the window's key path, so a page's own handlers see the stick and the repeat like a press. */
    private fun step(dir: NavDir) {
        val view = top?.view ?: heldView
        if (view == null || current?.layer !== top) {
            move(dir)
            return
        }
        val code = keyOf(dir)
        val now = SystemClock.uptimeMillis()
        val root = view.rootView
        for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            root.dispatchKeyEvent(
                KeyEvent(now, now, action, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, SYNTHETIC_SCAN, 0, InputDevice.SOURCE_DPAD)
            )
        }
    }

    private data class MotionStamp(val time: Long, val device: Int, val values: List<Float>)

    private var lastMotion: MotionStamp? = null
    private var stickDir: NavDir? = null
    private val triggers = BooleanArray(2)

    /** Left stick and hat: first step at once, then the same repeat as a held D-pad. */
    fun motion(event: MotionEvent, view: View): Boolean {
        if (!event.isFromSource(InputDevice.SOURCE_JOYSTICK) && !event.isFromSource(InputDevice.SOURCE_GAMEPAD)) return false
        if (event.actionMasked != MotionEvent.ACTION_MOVE) return false
        if (veiled) return true
        RightStick.read(event)
        val stamp = MotionStamp(event.eventTime, event.deviceId, STAMP_AXES.map { event.getAxisValue(it) })
        if (stamp == lastMotion) return true
        lastMotion = stamp
        trigger(0, maxOf(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE)), NavKey.L2)
        trigger(1, maxOf(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS)), NavKey.R2)
        val x = axis(event.getAxisValue(MotionEvent.AXIS_HAT_X), event.getAxisValue(MotionEvent.AXIS_X))
        val y = axis(event.getAxisValue(MotionEvent.AXIS_HAT_Y), event.getAxisValue(MotionEvent.AXIS_Y))
        val threshold = if (stickDir == null) STICK_PRESS else STICK_RELEASE
        val dir = when {
            abs(x) < threshold && abs(y) < threshold -> null
            abs(x) >= abs(y) -> if (x < 0) NavDir.Left else NavDir.Right
            else -> if (y < 0) NavDir.Up else NavDir.Down
        }
        if (dir == stickDir) return true
        stickDir = dir
        if (dir == null) {
            if (heldKey == 0) stopHold()
            return true
        }
        if (padEcho(dir, event.eventTime, fromMotion = true)) return true
        // The d-pad's hat comes here, not as a key: moving without waking left the cursor on a stop drawn for keys only.
        if (!keyboard) {
            setKeyboard(true)
            val layer = top
            if (layer != null && wake(layer, moving = true)) return true
        }
        stopHold()
        step(dir)
        held = dir
        heldKey = 0
        heldView = view
        heldCount = 0
        main.postDelayed(repeater, FIRST_REPEAT_MS)
        return true
    }

    /** The Thor's triggers are analog only (ABS_GAS, ABS_BRAKE): no L2/R2 key ever arrives. */
    private fun trigger(index: Int, value: Float, key: NavKey) {
        val down = if (triggers[index]) value > TRIGGER_RELEASE else value > TRIGGER_PRESS
        if (down == triggers[index]) return
        triggers[index] = down
        if (!down) return
        if (!keyboard) keyboard = true
        val entry = top?.let { shortcutFor(it, key) } ?: return
        if (echo(key)) return
        Sfx.click()
        entry.onPress(key)
    }

    private fun axis(hatValue: Float, stick: Float): Float =
        if (abs(hatValue) > 0.5f) hatValue else stick

    private var padDir: NavDir? = null
    private var padAt = 0L
    private var padFromMotion = false

    /**
     * The first direction or A after a touch shows the cursor where it stands, as the old ring did: true when the press
     * is spent so. A list's selection stays drawn under the finger, so a direction from it moves at once: woken in
     * place, the press changed nothing on screen.
     */
    private fun wake(layer: NavLayerState, moving: Boolean): Boolean {
        layer.modes?.let { if (it.inputMode != InputMode.Keyboard) it.requestInputMode(InputMode.Keyboard) }
        val cur = (current ?: resting)?.takeIf { it.within(layer) && it.usable && it.group?.chrome != true }
        if (cur == null) {
            landNow(layer)
            return true
        }
        val shown = cur === resting && cur.owner?.rests == true
        if (current !== cur || !shown) focus(cur)
        if (moving && shown) return false
        Sfx.hover()
        return true
    }

    /**
     * A D-pad may send a key, a hat move, or both for one press, in either order, and what a device declares says
     * nothing of which arrives. The first one is the press; the other kind, the same way within [PAD_ECHO_MS], is dropped.
     */
    private fun padEcho(dir: NavDir, time: Long, fromMotion: Boolean): Boolean {
        if (dir == padDir && fromMotion != padFromMotion && abs(time - padAt) <= PAD_ECHO_MS) return true
        padDir = dir
        padAt = time
        padFromMotion = fromMotion
        return false
    }

    private fun dirOf(code: Int): NavDir? = when (code) {
        KeyEvent.KEYCODE_DPAD_UP -> NavDir.Up
        KeyEvent.KEYCODE_DPAD_DOWN -> NavDir.Down
        KeyEvent.KEYCODE_DPAD_LEFT -> NavDir.Left
        KeyEvent.KEYCODE_DPAD_RIGHT -> NavDir.Right
        else -> null
    }

    private fun keyOf(dir: NavDir): Int = when (dir) {
        NavDir.Up -> KeyEvent.KEYCODE_DPAD_UP
        NavDir.Down -> KeyEvent.KEYCODE_DPAD_DOWN
        NavDir.Left -> KeyEvent.KEYCODE_DPAD_LEFT
        NavDir.Right -> KeyEvent.KEYCODE_DPAD_RIGHT
    }

    private fun navKeyOf(code: Int): NavKey? = when (code) {
        KeyEvent.KEYCODE_BUTTON_L1 -> NavKey.L1
        KeyEvent.KEYCODE_BUTTON_R1 -> NavKey.R1
        KeyEvent.KEYCODE_BUTTON_L2 -> NavKey.L2
        KeyEvent.KEYCODE_BUTTON_R2 -> NavKey.R2
        KeyEvent.KEYCODE_BUTTON_START -> NavKey.Start
        KeyEvent.KEYCODE_BUTTON_SELECT -> NavKey.Select
        KeyEvent.KEYCODE_BUTTON_X -> NavKey.X
        KeyEvent.KEYCODE_BUTTON_Y -> NavKey.Y
        KeyEvent.KEYCODE_BUTTON_THUMBL -> NavKey.L3
        KeyEvent.KEYCODE_BUTTON_THUMBR -> NavKey.R3
        else -> null
    }

    /** Marks the events the navigator injects, so its own repeat is not taken for the OS's. */
    private const val SYNTHETIC_SCAN = 0x7E11

    private const val EDGE_TOLERANCE_DP = 4f
    private const val ROW_SLACK_DP = 24f

    /** The desktop repeats every 180 ms from the first press; slightly longer before the first repeat spares a tap. */
    private const val FIRST_REPEAT_MS = 220L
    private const val REPEAT_MS = 170L
    private const val ACCELERATE_AFTER = 5
    private const val ACCELERATE_STEP_MS = 10L
    private const val REPEAT_FLOOR_MS = 110L

    /** Key and hat of one press share an evdev frame; two real taps are never this close. */
    private const val PAD_ECHO_MS = 40L

    private val STAMP_AXES = listOf(
        MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_HAT_Y,
        MotionEvent.AXIS_GAS, MotionEvent.AXIS_BRAKE, MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_RTRIGGER,
    )

    private const val SHORTCUT_ECHO_MS = 150L
    private const val BOTH_HOLD_MS = 2000L

    /** Two shoulders pressed "together" by a thumb and a finger land within this of each other. */
    private const val CHORD_MS = 90L

    private val B_KEYS = setOf(KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BACK)
    private const val BACK_ECHO_MS = 150L

    /** Long enough for a dialog window's exit and the focus Android restores after it. */
    private val WAKE_KEYS = setOf(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER)

    private const val SETTLE_MS = 700L
    private const val TRIGGER_PRESS = 0.6f
    private const val TRIGGER_RELEASE = 0.3f

    private const val STICK_PRESS = 0.5f
    private const val STICK_RELEASE = 0.35f

    /** Lazy items compose a frame or two after their page; the preferred one is waited for that long. */
    private const val LANDING_PATIENCE = 4
    private const val LANDING_FRAMES = 30
}
