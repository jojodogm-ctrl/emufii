package eu.emufii.app.ui.screens.library

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.nav.Nav
import eu.emufii.app.ui.nav.NavOwner
import eu.emufii.app.ui.rememberAnimationsEnabled
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Where a row's cursor may show: on its selection, held where it stood while the row sinks, or nowhere. */
internal enum class Stand { Up, Leaving, Gone }

/** The apps' two shelves, in the consoles' place on the strip. */
internal enum class AppsRayon { All, Favorites }

/**
 * A row [shown] is the one the shelf holds; [settled], nothing else is wanted in its place; [held], the cursor was on
 * it when it started to sink. The cursor comes back only once the row has risen to [STAND_AT]: on a row still rising
 * it was drawn where the case was on its way up.
 */
internal fun rowStand(shown: Boolean, settled: Boolean, presence: Float, held: Boolean): Stand = when {
    !shown -> Stand.Gone
    !settled -> if (held) Stand.Leaving else Stand.Gone
    presence >= STAND_AT -> Stand.Up
    else -> Stand.Gone
}

/**
 * What the shelf shows between two rows. The games' row and the apps' are both there all along, each with its own
 * rise: one console for another, the row sinks, changes and rises; the games for the apps, one sinks as the other
 * rises, the two overlapping. Nothing is composed or dropped on the way, only layers move.
 */
@Stable
internal class ShelfSwap(first: Any, games: List<Rom>, index: Int) {
    val gamesRise = Animatable(if (first is AppsRayon) 0f else 1f)
    val appsRise = Animatable(if (first is AppsRayon) 1f else 0f)
    var showing by mutableStateOf(first)
        private set
    var want by mutableStateOf(first)
    var crossing by mutableStateOf(false)
    var epoch by mutableIntStateOf(0)
        private set

    /** The apps' shelf their row holds, kept while the row sinks under the games. */
    var rayon by mutableStateOf(first as? AppsRayon ?: AppsRayon.All)

    /** The games the row holds: the last shelf's while it sinks. */
    var games: List<Rom> = games
    var index = index

    /** The apps are asked for, whatever still shows. */
    var open = false

    var gamesOwner: ShelfOwner? = null
    var appsOwner: NavOwner? = null
    var cursorHeld by mutableStateOf(false)
    var pausing = false

    val apps: Boolean get() = showing is AppsRayon
    val gamesLive: Boolean get() = !apps && !open
    val steady: Boolean get() = showing == want

    val gamesPresence: () -> Float = { gamesRise.value }
    val appsPresence: () -> Float = { appsRise.value }

    /** What names each row (its label, its keys) fades with it across the two, and stays put between two consoles. */
    val gamesShown: () -> Float = { if (apps || crossing) gamesRise.value else 1f }
    val appsShown: () -> Float = { if (!apps || crossing) appsRise.value else 1f }

    private val gamesStanding by derivedStateOf { rowStand(!apps, steady, gamesRise.value, cursorHeld) }
    private val appsStanding by derivedStateOf { rowStand(apps, steady, appsRise.value, cursorHeld) }
    val gamesStand: () -> Stand = { gamesStanding }
    val appsStand: () -> Stand = { appsStanding }
    val busy by derivedStateOf { !steady || (if (apps) appsRise.value else gamesRise.value) < STAND_AT }

    fun flip(to: Any, incoming: List<Rom>, selected: Int) {
        if (apps && to !is AppsRayon) epoch++
        if (to is AppsRayon) rayon = to else {
            games = incoming
            index = selected
        }
        showing = to
    }
}

@Composable
internal fun rememberShelfSwap(tab: LibraryTab, games: List<Rom>, index: Int, apps: AppsRayon?): ShelfSwap {
    val want: Any = apps ?: tab
    val animate = rememberAnimationsEnabled()
    val currentGames by rememberUpdatedState(games)
    val currentIndex by rememberUpdatedState(index)
    val swap = remember { ShelfSwap(want, games, index) }
    swap.open = apps != null
    if (swap.showing == tab) {
        swap.games = games
        swap.index = index
    }
    LaunchedEffect(want) {
        // On a row that sinks under it the cursor goes out where it stood, as under a page that changes.
        swap.cursorHeld = swap.gamesOwner?.ringed == true || swap.appsOwner?.ringed == true
        swap.want = want
        val toApps = want is AppsRayon
        val into = if (toApps) swap.appsRise else swap.gamesRise
        val other = if (toApps) swap.gamesRise else swap.appsRise
        suspend fun awaitCovers() {
            if (!toApps && into.value == 0f) {
                while (currentGames.isNotEmpty() && swap.gamesOwner?.readyForRow?.invoke(want, currentGames, currentIndex) != true) {
                    withFrameNanos { }
                }
            }
        }
        if (!animate) {
            if (!toApps && swap.showing != want) into.snapTo(0f)
            swap.flip(want, currentGames, currentIndex)
            other.snapTo(0f)
            awaitCovers()
            into.snapTo(1f)
            swap.crossing = false
            return@LaunchedEffect
        }
        val rise = tween<Float>(SWAP_IN_MS, easing = LinearOutSlowInEasing)
        val sink = tween<Float>(SWAP_OUT_MS, easing = FastOutLinearInEasing)
        val crossing = swap.apps != toApps
        if (crossing) swap.crossing = true
        // Its apps are put on the row while it is still in the floor, not on the frame it starts up.
        if (want is AppsRayon && crossing && into.value == 0f) swap.rayon = want
        coroutineScope {
            launch { other.animateTo(0f, sink) }
            if (swap.showing != want) {
                if (crossing) snapshotFlow { other.value }.first { it <= SWAP_OVERLAP }
                else into.animateTo(0f, sink)
                swap.flip(want, currentGames, currentIndex)
            }
            awaitCovers()
            into.animateTo(1f, rise)
        }
        swap.crossing = false
    }
    LaunchedEffect(swap) {
        snapshotFlow { swap.cursorHeld && swap.busy }.collect { hide ->
            if (hide != swap.pausing) {
                swap.pausing = hide
                Nav.paused = hide
            }
        }
    }
    DisposableEffect(swap) {
        onDispose {
            if (swap.pausing) {
                swap.pausing = false
                Nav.paused = false
            }
        }
    }
    return swap
}

/** Counts each time [live] comes true again: a stop's `renew`, so a landing asked for at that moment finds it afresh. */
@Composable
internal fun rememberRounds(live: Boolean): Int {
    val rounds = remember { intArrayOf(0, if (live) 0 else 1) }
    if (live && rounds[1] == 1) rounds[0]++
    rounds[1] = if (live) 0 else 1
    return rounds[0]
}

internal const val STAND_AT = 0.9f
private const val SWAP_OUT_MS = 130
private const val SWAP_IN_MS = 280
/** The next row starts up when the one leaving has a third of its height left. */
private const val SWAP_OVERLAP = 0.34f
