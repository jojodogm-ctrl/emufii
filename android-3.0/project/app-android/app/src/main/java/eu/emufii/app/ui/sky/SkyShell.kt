package eu.emufii.app.ui.sky

import eu.emufii.app.ui.FrostKind
import eu.emufii.app.ui.frostFace
import eu.emufii.app.ui.frostOver
import eu.emufii.app.ui.frostPane
import eu.emufii.app.ui.theme.LayoutBlocks
import eu.emufii.app.ui.theme.themeColor

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.heightIn
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.DpSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.ui.components.avatarTones
import eu.emufii.app.ui.theme.Coral
import eu.emufii.app.ui.theme.Teal
import androidx.compose.animation.core.snap
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawOutline
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.screens.library.KeyFace
import eu.emufii.app.ui.screens.library.wellInk
import eu.emufii.app.ui.theme.accentUi
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.tappableElementIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import eu.emufii.app.ui.nav.navRingHost
import eu.emufii.app.ui.nav.navTarget
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import eu.emufii.app.R
import eu.emufii.app.ui.Beat
import eu.emufii.app.ui.FriendsPopup
import eu.emufii.app.ui.Ease
import eu.emufii.app.ui.LocalGlassPane
import eu.emufii.app.ui.OnGlass
import eu.emufii.app.ui.PopupMotion
import eu.emufii.app.ui.rememberPopupClock
import eu.emufii.app.ui.beat
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.components.Avatar
import eu.emufii.app.ui.components.avatarFrame
import eu.emufii.app.profile.ProfileFrames
import eu.emufii.app.profile.ProfileSync
import eu.emufii.app.profile.ServerProfile
import eu.emufii.app.profile.Profile
import eu.emufii.app.profile.refusesGifs
import eu.emufii.app.party.LauncherVoice
import eu.emufii.app.ui.components.LampLabel
import eu.emufii.app.ui.components.VpsLamp
import eu.emufii.app.ui.nav.NavAxis
import eu.emufii.app.ui.nav.NavGroup
import eu.emufii.app.ui.nav.LocalNavHold
import eu.emufii.app.ui.nav.LocalNavNameBar
import eu.emufii.app.ui.nav.Nav
import eu.emufii.app.ui.nav.NavKey
import eu.emufii.app.ui.nav.NavRingHost
import eu.emufii.app.ui.nav.NavRoot
import eu.emufii.app.ui.nav.NavLayer
import eu.emufii.app.ui.nav.NavShortcut
import eu.emufii.app.ui.nav.NavTarget
import eu.emufii.app.ui.sky.friends.PLATE_WIDTH
import eu.emufii.app.ui.sky.friends.FriendsScene
import eu.emufii.app.ui.sky.friends.isKeyboard
import eu.emufii.app.ui.dual.DualOverlay
import eu.emufii.app.ui.theme.Day
import eu.emufii.app.ui.theme.GoodDark
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.PillShape
import eu.emufii.app.ui.theme.ThemeResetHold
import eu.emufii.app.ui.theme.themeBlock

/** Friends stays teal: the desktop tints only the sessions tab coral. */
enum class ShellTab(val glyph: SkyGlyph, val label: Int, val tone: SkyTone, val online: Boolean = false) {
    Library(SkyGlyph.Library, R.string.shell_tab_library, SkyTone.Teal),
    Music(SkyGlyph.Music, R.string.shell_tab_music, SkyTone.Teal),
    Sessions(SkyGlyph.Sessions, R.string.shell_tab_sessions, SkyTone.Coral, online = true),
    Friends(SkyGlyph.Friends, R.string.shell_tab_friends, SkyTone.Teal, online = true),
    Settings(SkyGlyph.Settings, R.string.shell_tab_settings, SkyTone.Teal),
}

internal val RAIL_TABS = listOf(ShellTab.Library, ShellTab.Sessions, ShellTab.Friends, ShellTab.Music, ShellTab.Settings)

/** What a page needs to know of the navigation; moves between page and rail belong to `Nav`. */
@Stable
class ShellNavigation internal constructor() {
    internal val selectedItem = FocusRequester()

    var isShown by mutableStateOf(false)
        internal set

    var style by mutableStateOf(NavStyle.Bottom)
        internal set

    /** Moves the cursor onto the current tab. False when the page has no navigation. */
    fun enter(): Boolean = isShown && runCatching { selectedItem.requestFocus() }.isSuccess
}

val LocalShellNavigation = staticCompositionLocalOf<ShellNavigation?> { null }

/** The safe area left to a page once the shell's chrome, the system bars and the cutouts are taken out. */
val LocalShellPadding = compositionLocalOf { PaddingValues(0.dp) }

@Composable
fun Modifier.shellPadding(): Modifier = this.padding(LocalShellPadding.current)

/**
 * A page's margin above and below its plates, the same at both ends: the navigation bar's reserve at the foot alone left
 * them sitting high on the screen. A rail a theme has moved off the edge keeps it too.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun railMargin(): Dp {
    val safe = safePadding()
    val top = safe.calculateTopPadding()
    // A tablet's taskbar or a 3-button bar is drawn opaque: the halved inset left the rail's foot under it.
    val bar = if (!LocalSkyLayout.current.hasRail) 0.dp
    else WindowInsets.tappableElementIgnoringVisibility.asPaddingValues().calculateBottomPadding()
    return RAIL_GAP + maxOf((top + safe.calculateBottomPadding()) / 2, top, bar)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun safePadding(): PaddingValues =
    // The status bar is hidden for good (the notch shows what it showed): only the navigation bar and a cutout hold room.
    WindowInsets.navigationBarsIgnoringVisibility.union(WindowInsets.displayCutout).asPaddingValues()

/** Outermost: measures the window, owns the sky and the navigator's page layer. */
@Composable
fun SkyHost(content: @Composable () -> Unit) {
    val sky = remember { SkyState() }
    val nav = remember { ShellNavigation() }
    ProvideSkyLayout {
        val skyGlass = if (LocalSkyLayout.current.hasRail || !oledInk()) rememberLayerBackdrop() else null
        CompositionLocalProvider(
            LocalSky provides sky,
            LocalSkyBehind provides true,
            LocalGlassPane provides skyGlass,
            LocalShellNavigation provides nav,
            LocalShellPadding provides safePadding(),
        ) {
            SkyBackdrop(Modifier.fillMaxSize().then(skyGlass?.let { Modifier.layerBackdrop(it) } ?: Modifier))
            val picture = skyPicture()
            if (picture.value > 0f && !sky.covered) HomePictureVeil { picture.value }
            ThemeResetHold()
            NavRoot(Modifier.fillMaxSize(), content = content)
        }
    }
}

/** One page's frame: its bounds leave the navigation out, and the insets it covers are consumed. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShellPage(withNav: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val layout = LocalSkyLayout.current
    val safe = safePadding()
    val dir = LocalLayoutDirection.current
    val density = LocalDensity.current
    val rail = withNav && layout.hasRail
    val bar = withNav && !layout.hasRail
    val reserve = when {
        rail -> PaddingValues(start = safe.calculateStartPadding(dir) + railFootprint(if (eu.emufii.app.ui.dual.dualScreen()) layout.nav else NavStyle.RailFolded))
        bar -> PaddingValues(bottom = safe.calculateBottomPadding() + barFootprint(density))
        else -> PaddingValues(0.dp)
    }
    val page = PaddingValues(
        start = if (rail) 0.dp else safe.calculateStartPadding(dir),
        top = safe.calculateTopPadding(),
        end = safe.calculateEndPadding(dir),
        bottom = if (bar) 0.dp else safe.calculateBottomPadding(),
    )
    Box(modifier.fillMaxSize().padding(reserve).consumeWindowInsets(reserve)) {
        CompositionLocalProvider(LocalShellPadding provides page, content = content)
    }
}

/** The floating navigation: a rail on the start side, or a plate at the bottom of a portrait phone. L2 and R2 step through it. */
@Composable
internal fun SkyNavigation(
    visible: Boolean,
    selected: ShellTab?,
    onSelect: (ShellTab) -> Unit,
    profile: Profile,
    profileMenu: ProfileMenu,
    onlineFriends: Int = 0,
    friendRequests: Int = 0,
    requestFrom: String? = null,
    gameCount: Int? = null,
    music: @Composable (Boolean, () -> Unit, () -> Float) -> Unit,
) {
    val friendsOpen = FriendsPopup.open
    val musicOpen = selected == ShellTab.Music && !friendsOpen && !profileMenu.open
    val panelOpen = profileMenu.open || friendsOpen || musicOpen
    val layout = LocalSkyLayout.current
    val nav = LocalShellNavigation.current
    SideEffect {
        nav?.isShown = visible
        nav?.style = layout.nav
    }
    // Start opens the rail on the top screen from anywhere, the bottom screen included; B or Start brings the cursor back.
    LaunchedEffect(visible, friendsOpen) { if (!visible || friendsOpen) profileMenu.close() }
    NavShortcut(NavKey.Start, enabled = visible && !panelOpen, priority = 1) { Nav.openRail() }
    val choose: (ShellTab) -> Unit = { tab ->
        if (!panelOpen) {
            if (!layout.hasRail || tab != ShellTab.Friends && tab != ShellTab.Music) Nav.leaveRail(changes = tab != selected || tab == ShellTab.Friends)
            onSelect(tab)
        }
    }
    // Pages change with the cursor on the rail; ZR opens the notch's quick settings, as its key cap says.
    NavShortcut(NavKey.R2, enabled = visible && !panelOpen, global = true) { QuickPanel.toggle() }
    if (layout.hasRail) {
        val dual = eu.emufii.app.ui.dual.dualScreen()
        val hover = remember { MutableInteractionSource() }
        val hovered by hover.collectIsHoveredAsState()
        var focusInside by remember { mutableStateOf(false) }
        val friendsScene = remember { FriendsScene() }
        var returnTab by remember { mutableStateOf<ShellTab?>(null) }
        val dismissFriends = {
            returnTab = ShellTab.Friends
            FriendsPopup.close()
        }
        val dismissMusic = {
            returnTab = ShellTab.Music
            onSelect(ShellTab.Library)
        }
        val face = when {
            visible && friendsOpen -> RailFace.Friends
            visible && profileMenu.open -> RailFace.Profile
            visible && musicOpen -> RailFace.Music
            dual && (profileMenu.returningToRail || returnTab != null || layout.nav == NavStyle.RailOpen || hovered ||
                focusInside && (!Nav.keyboard || Nav.current?.group?.chrome == true)) -> RailFace.Tabs
            else -> RailFace.Folded
        }
        val moving = rememberAnimationsEnabled()
        val rail = remember { RailMotion(face) }
        LaunchedEffect(face, moving) { rail.moveTo(face, moving) }
        val panelShown by remember(rail) { derivedStateOf { rail.panel > 0f } }
        if (visible && (panelOpen || panelShown)) {
            val dismiss = {
                if (FriendsPopup.open) friendsScene.back(dismissFriends) else if (profileMenu.open) profileMenu.back() else if (musicOpen) dismissMusic()
                Unit
            }
            RailPopupScrim({ rail.panel }, dismiss)
            if (profileMenu.open || rail.profile.floatValue > 0f) {
                DualOverlay { RailPopupScrim({ rail.profile.floatValue }, dismiss) }
            }
        }
        AnimatedVisibility(
            visible = visible,
            // On the page's own beats: a spring this stiff took the rail away in 100 ms, before the page had begun to go.
            enter = fadeIn(beat(Beat.PAGE_IN, Ease.Dissolve, Beat.PAGE_OVERLAP)) + slideInHorizontally(beat(Beat.PAGE_IN + Beat.PAGE_OVERLAP)) { -it / 4 },
            exit = fadeOut(beat(Beat.PAGE_OUT, Ease.Dissolve)) + slideOutHorizontally(beat(Beat.PAGE_OUT, Ease.Dissolve)) { -it / 4 },
        ) {
            NavGroup(contain = NavAxis.Vertical, chrome = true) {
                Row {
                    OnGlass {
                        Rail(layout, face, rail, hover, { focusInside = it }, selected, choose, profile, profileMenu,
                            friendsScene, dismissFriends, returnTab, { returnTab = null }, music, dismissMusic,
                            visible, onlineFriends, friendRequests, requestFrom, gameCount, nav)
                    }
                    if (!panelOpen) LauncherVoice(Modifier.padding(start = 8.dp, top = railMargin() + 4.dp, end = 8.dp))
                }
            }
        }
    } else {
        var musicAnchor by remember { mutableStateOf<Rect?>(null) }
        AnimatedVisibility(
            visible = visible,
            modifier = Modifier.fillMaxSize(),
            enter = fadeIn(beat(Beat.PAGE_IN, Ease.Dissolve, Beat.PAGE_OVERLAP)) + slideInVertically(beat(Beat.PAGE_IN + Beat.PAGE_OVERLAP)) { it / 2 },
            exit = fadeOut(beat(Beat.PAGE_OUT, Ease.Dissolve)) + slideOutVertically(beat(Beat.PAGE_OUT, Ease.Dissolve)) { it / 2 },
        ) {
            BottomBar(if (friendsOpen) ShellTab.Friends else selected, choose, friendRequests, onlineFriends, nav) { musicAnchor = it }
        }
        val clock = rememberPopupClock(musicOpen)
        if (visible && (musicOpen || !clock.gone)) {
            val close = { onSelect(ShellTab.Library) }
            NavLayer(onBack = close, active = musicOpen, modifier = Modifier.fillMaxSize()) {
                RailPopupScrim({ clock.value }, close)
                Box(Modifier.fillMaxSize().padding(railPopupInsets(true))) {
                    Box(Modifier.widthIn(max = MUSIC_WIDTH).fillMaxSize().grownRailPlate(clock, { musicAnchor }, { false }, satin = true)) {
                        OnGlass { music(musicOpen, close) { clock.value } }
                    }
                }
            }
        }
        if (visible) {
            val safe = safePadding()
            NavGroup(chrome = true) {
                LauncherVoice(Modifier.padding(start = safe.calculateStartPadding(LocalLayoutDirection.current) + 12.dp,
                    top = safe.calculateTopPadding() + 8.dp)) {
                    if (musicOpen && musicIdentityOpacity(clock.value) == 0f) return@LauncherVoice
                    Box(Modifier.onGloballyPositioned { profileMenu.anchor = it.boundsInRoot() }
                        .graphicsLayer { alpha = musicIdentityOpacity(clock.value) }
                        .skyTap(CircleShape, enabled = !musicOpen && clock.gone, name = stringResource(R.string.settings_page_profile),
                            onClick = { Nav.leaveRail(changes = true); profileMenu.show() }),
                        contentAlignment = Alignment.Center) {
                        Avatar(name = profile.name, imageFile = profile.avatarFile, size = 38.dp)
                    }
                }
            }
        }
    }
}

internal fun railFootprint(style: NavStyle): Dp =
    (if (docked(LayoutBlocks.RAIL)) 0.dp else RAIL_GAP) + (if (style == NavStyle.RailOpen) RAIL_OPEN else RAIL_FOLDED) + RAIL_GAP

/** What the rail's content keeps clear at the screen's foot: a taskbar or a 3-button bar is drawn opaque, a gesture bar is not. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun barInset(): Dp =
    WindowInsets.tappableElementIgnoringVisibility.union(WindowInsets.displayCutout).asPaddingValues().calculateBottomPadding()

/** Follows the font scale: the labels under the icons grow with it. */
internal fun barFootprint(density: Density): Dp = BAR_GAP + barHeight(density) + BAR_GAP

private fun barHeight(density: Density): Dp = BAR_BASE + with(density) { BAR_LABEL_LINE.toDp() }

internal enum class RailFace(val unfold: Float, val profile: Float = 0f, val friends: Float = 0f, val music: Float = 0f) {
    Folded(0f), Tabs(1f), Profile(1f, profile = 1f), Friends(1f, friends = 1f), Music(1f, music = 1f)
}

@Stable
internal class RailMotion(initial: RailFace) {
    val unfold = mutableFloatStateOf(initial.unfold)
    val profile = mutableFloatStateOf(initial.profile)
    val friends = mutableFloatStateOf(initial.friends)
    val music = mutableFloatStateOf(initial.music)
    val panel: Float get() = (profile.floatValue + friends.floatValue + music.floatValue).coerceIn(0f, 1f)

    fun identityOpened(tabOpened: Float): Float =
        tabOpened + (1f - tabOpened) * profileExtent(profile.floatValue + friends.floatValue)

    suspend fun moveTo(face: RailFace, moving: Boolean) {
        val fromUnfold = unfold.floatValue
        val fromProfile = profile.floatValue
        val fromFriends = friends.floatValue
        val fromMusic = music.floatValue
        val distance = maxOf(abs(face.unfold - fromUnfold), abs(face.profile - fromProfile), abs(face.friends - fromFriends), abs(face.music - fromMusic))
        if (distance == 0f) return
        if (!moving) {
            unfold.floatValue = face.unfold
            profile.floatValue = face.profile
            friends.floatValue = face.friends
            music.floatValue = face.music
            return
        }
        val (duration, easing) = when {
            face.profile + face.friends + face.music > 0f -> 320 to LinearEasing
            panel > 0f -> 270 to Ease.Settle
            face == RailFace.Tabs -> RAIL_MS to FaceEase
            else -> RAIL_CLOSE_MS to Ease.Settle
        }
        animate(0f, 1f, animationSpec = tween((duration * sqrt(distance)).roundToInt(), easing = easing)) { t, _ ->
            unfold.floatValue = fromUnfold + (face.unfold - fromUnfold) * t
            profile.floatValue = fromProfile + (face.profile - fromProfile) * t
            friends.floatValue = fromFriends + (face.friends - fromFriends) * t
            music.floatValue = fromMusic + (face.music - fromMusic) * t
        }
    }
}

@Composable
private fun Rail(
    layout: SkyLayout,
    face: RailFace,
    rail: RailMotion,
    hover: MutableInteractionSource,
    onFocusInside: (Boolean) -> Unit,
    selected: ShellTab?,
    onSelect: (ShellTab) -> Unit,
    profile: Profile,
    profileMenu: ProfileMenu,
    friendsScene: FriendsScene,
    dismissFriends: () -> Unit,
    returnTab: ShellTab?,
    railRestored: () -> Unit,
    music: @Composable (Boolean, () -> Unit, () -> Float) -> Unit,
    dismissMusic: () -> Unit,
    railShown: Boolean,
    onlineFriends: Int,
    friendRequests: Int,
    requestFrom: String?,
    gameCount: Int?,
    nav: ShellNavigation?,
) {
    val safe = safePadding()
    val dir = LocalLayoutDirection.current
    val density = LocalDensity.current
    val dock = docked(LayoutBlocks.RAIL)
    val edge = safe.calculateStartPadding(dir)
    val margin = railMargin()
    val outer = if (dock) PaddingValues(0.dp) else PaddingValues(start = edge + RAIL_GAP, top = margin, bottom = margin)
    // Against the edge the plate runs under a cutout and the bars, and what it holds keeps clear of them.
    val inner = if (dock) PaddingValues(start = edge, top = safe.calculateTopPadding(), bottom = barInset()) else PaddingValues(0.dp)
    val fullHeight = (layout.height - if (dock) inner.calculateTopPadding() + inner.calculateBottomPadding() else margin * 2).coerceAtLeast(0.dp)
    val dual = eu.emufii.app.ui.dual.dualScreen()
    val avatarFocus = remember { FocusRequester() }
    val online by eu.emufii.app.settings.EmufiiOnline.enabled.collectAsStateWithLifecycle()
    val friendsOpen = FriendsPopup.open
    val compact = friendsOpen && friendsScene.second != null
    val keyboardReturn = friendsOpen && !compact && friendsScene.shown.isKeyboard
    val detailClock = rememberPopupClock(compact, closeTogether = if (keyboardReturn) KeyboardReturn else null)
    val detailVisible by remember(detailClock) { derivedStateOf { !detailClock.gone } }
    val profilePhase = rail.profile
    val profileOpen = profileMenu.open
    val musicOpen = face == RailFace.Music
    val returning = profileMenu.returningToRail
    var panelOrigin by remember { mutableStateOf<NavTarget?>(null) }
    LaunchedEffect(friendsOpen, musicOpen, returnTab) {
        if (friendsOpen || musicOpen) {
            panelOrigin = Nav.railOrigin()
            return@LaunchedEffect
        }
        if (returnTab != null) {
            androidx.compose.runtime.withFrameNanos { }
            if (railShown && !FriendsPopup.open && (dual || Nav.keyboard)) {
                if (!Nav.restoreRailItem(returnTab, panelOrigin) && dual && !Nav.keyboard) avatarFocus.requestFocus()
            }
            railRestored()
        }
        panelOrigin = null
    }
    LaunchedEffect(returning, dual) {
        if (!returning) return@LaunchedEffect
        if (dual) {
            // Let the profile layer release focus before returning to the rail on the top screen.
            androidx.compose.runtime.withFrameNanos { }
            if (!Nav.keyboard) avatarFocus.requestFocus()
            else if (Nav.current?.group?.chrome != true) Nav.openRail()
        }
        profileMenu.railRestored()
    }
    val availableWidth = layout.width - safe.calculateStartPadding(dir) - safe.calculateEndPadding(dir) - RAIL_GAP * 2
    val profileWidth = availableWidth.coerceIn(RAIL_FOLDED, PLATE_WIDTH)
    val short = fullHeight < SHORT_RAIL
    val head = if (short) HEAD_COMPACT else HEAD
    val headInset = if (short) 4.dp else 8.dp
    val portrait = if (short) 52.dp else 62.dp
    val context = LocalContext.current
    val server by remember(context) { ProfileSync.get(context) }.server.collectAsStateWithLifecycle()
    val framePhase = frameProgress(profileMenu)
    val bannerSize = DpSize(maxOf(profileWidth, MUSIC_WIDTH), if (profileOpen) maxOf(head, fullHeight * FRAME_ART_HEIGHT) else head)
    val header = ProfileHeader(
        profileWidth, head, portrait,
        (if (short) 12.dp else 16.dp) + portrait / 2 + AVATAR_RING,
        if (profile.bannerFile != null) head - 2.dp else (head + headInset) / 2,
        banner = rememberBanner(profile.bannerFile, bannerSize, !server.refusesGifs && framePhase == 0f),
    )
    val frameWidth = availableWidth.coerceIn(RAIL_FOLDED, FRAME_PICKER_WIDTH)
    val frames = FrameTransition(framePhase, header, frameWidth)
    val musicWidth = when {
        dual -> minOf(availableWidth, 480.dp)
        availableWidth >= 700.dp -> minOf(availableWidth, 1120.dp)
        else -> minOf(availableWidth, MUSIC_WIDTH)
    }
    val expansion = rail.unfold.floatValue.coerceIn(0f, 1f)
    val phase = rail.panel
    // Remove the profile's share of the expansion so even an interrupted fold keeps the tabs at their own width.
    val tabOpened = if (phase < 1f) ((expansion - phase) / (1f - phase)).coerceIn(0f, 1f)
        else if (face == RailFace.Tabs) 1f else 0f
    val tabWidth = lerp(RAIL_FOLDED, RAIL_OPEN, tabOpened)
    val extent = profileExtent(phase)
    val panelWidth = lerp(frames.width, musicWidth, if (phase > 0f) rail.music.floatValue / phase else 0f)
    val width = lerp(tabWidth, panelWidth, extent)
    val opened = tabOpened + (1f - tabOpened) * extent
    val identityOpened = rail.identityOpened(tabOpened)
    val tabLabels = smoothStep(0.18f, 0.90f, tabOpened)
    val outerHold = LocalNavHold.current
    val tabHold = remember(outerHold, rail) {
        derivedStateOf { outerHold?.value == true || rail.panel > 0.22f }
    }
    val title = stringResource(R.string.shell_navigation)
    // Opened over the page, the rail would hide the targets a move to the right has to find.
    val foldedPx = with(density) { (RAIL_FOLDED - RAIL_PAD * 2).toPx() }
    val stay: (Rect) -> Rect = { it.copy(right = minOf(it.right, it.left + foldedPx)) }
    val rooms by OpenSessions.rooms.collectAsStateWithLifecycle()
    val sessions = rooms?.size
    val client = remember { eu.emufii.app.network.CoordinatorClient() }
    LaunchedEffect(face, online) { if (face == RailFace.Tabs && online) OpenSessions.refreshIfStale(client) }

    val shape = if (dock) DockShape(RAIL_CORNER, start = true, top = true, bottom = !detailVisible) else RAIL_SHAPE
    val bar = remember { NavRingHost() }
    Box(
        Modifier
            .padding(outer)
            .themeBlock(LayoutBlocks.RAIL)
            .width(width + inner.calculateStartPadding(dir))
            .semantics { paneTitle = title }
            .hoverable(hover)
            .onFocusChanged { onFocusInside(it.hasFocus) }
    ) {
        Box(Modifier.matchParentSize().navRingHost(bar).railPlate(shape))
        val foot = if (short) FOOT_COMPACT else FOOT
        val identityHeight = if (profile.bannerFile != null) with(density) { 34.sp.toDp() } + 4.dp else 0.dp
        val friendsHeader = if (short) 48.dp else 58.dp
        val friendsExtent = profileExtent(rail.friends.floatValue)
        val musicHeader = musicHeaderHeight(short, !dual && profile.bannerFile != null)
        Box(
            Modifier.fillMaxWidth().clip(shape)
                .animateContentSize(
                    if (keyboardReturn && detailVisible) beat(Beat.PAGE_OUT - KEYBOARD_LEAD_MS, Ease.Dissolve, KEYBOARD_LEAD_MS)
                    else beat(PopupMotion.PLATE_IN_MS, FaceEase),
                    Alignment.TopStart,
                )
                .then(if (compact) Modifier else Modifier.fillMaxHeight())
                .padding(inner),
            propagateMinConstraints = true,
        ) {
            Box(Modifier.matchParentSize().wrapContentHeight(Alignment.Top, unbounded = true).height(fullHeight)
                .placedWhen { detailClock.friendsListOpacity > 0f }
                .graphicsLayer { alpha = detailClock.friendsListOpacity }) {
                Column(
                    Modifier.fillMaxHeight().padding(top = head + headInset + identityHeight * tabOpened)
                        .wrapContentWidth(Alignment.Start, unbounded = true).width(tabWidth)
                        .placedWhen { (!profileOpen && !friendsOpen && !musicOpen) || rail.panel < 1f }
                        .graphicsLayer { alpha = minOf(railListOpacity(rail.panel), musicIdentityOpacity(rail.music.floatValue)) }
                ) {
                    CompositionLocalProvider(LocalNavHold provides tabHold, LocalNavNameBar provides bar) {
                        RailTabs(selected, onSelect, online, tabLabels, { tabOpened }, friendRequests, nav, stay) { tab ->
                            RailValue(tab, gameCount, sessions, onlineFriends, friendRequests, requestFrom)
                        }
                        RailFoot(online, tabLabels, { tabOpened }, foot)
                    }
                }
                if (profileOpen || profilePhase.floatValue > 0f) {
                    RailProfileBody(
                        profileMenu, frames, head + headInset + identityHeight,
                        modifier = Modifier.fillMaxHeight().wrapContentWidth(Alignment.Start, unbounded = true)
                            .width(frames.width).graphicsLayer { alpha = railFaceOpacity(profilePhase.value) },
                        settled = { width >= frames.width - 3.dp && profilePhase.value >= 0.78f },
                        exitCursorAlpha = { railExitCursorAlpha(profilePhase.value) },
                    )
                }
                if (frames.headerAlpha > 0f) CompositionLocalProvider(LocalNavNameBar provides bar) {
                    RailHead(profile, onlineFriends, online, maxOf(tabLabels, friendsExtent), identityOpened, frames,
                        lerp(head + headInset + identityHeight * identityOpened, friendsHeader, friendsExtent),
                        server, maxOf(profileWidth, width),
                        rail, friendsHeader, friendsExtent, musicHeader, musicOpen, avatarFocus, stay, profileMenu)
                }
            }
            if (railShown) FriendsPopupHost(
                railShown = true, scene = friendsScene, railPhase = rail.friends, detailClock = detailClock, headerHeight = friendsHeader,
                modifier = Modifier.wrapContentWidth(Alignment.Start, unbounded = true)
                    .width(profileWidth).graphicsLayer { alpha = railFaceOpacity(rail.friends.floatValue) },
                onDismiss = dismissFriends,
            )
            if (railShown && (musicOpen || rail.music.floatValue > 0f)) {
                val hold = remember(rail) { derivedStateOf { rail.music.floatValue < 0.80f } }
                NavLayer(
                    onBack = dismissMusic, active = musicOpen, exitCursorAlpha = { railExitCursorAlpha(rail.music.floatValue) },
                    modifier = Modifier.fillMaxHeight().padding(top = musicHeader)
                        .wrapContentWidth(Alignment.Start, unbounded = true).width(musicWidth)
                        .graphicsLayer { alpha = musicPanelOpacity(rail.music.floatValue) },
                ) {
                    CompositionLocalProvider(LocalNavHold provides hold) {
                        music(musicOpen, dismissMusic) { rail.music.floatValue }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.RailTabs(
    selected: ShellTab?,
    onSelect: (ShellTab) -> Unit,
    online: Boolean,
    labels: Float,
    opened: () -> Float,
    friendRequests: Int,
    nav: ShellNavigation?,
    stay: (Rect) -> Rect,
    value: @Composable (ShellTab) -> Unit,
) {
    val divider = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.26f)
    val tabs = RAIL_TABS.size
    val extraGap = 3.dp * opened()
    val gapRoom = extraGap * (tabs - 1)
    BoxWithConstraints(
        Modifier.weight(1f).fillMaxWidth()
            .drawBehind {
                val progress = opened()
                val inset = lerp(20.dp, 16.dp, progress).toPx()
                val top = lerp(LINES_PAD, 4.dp, progress).toPx()
                val bottom = size.height - lerp(6.dp, 2.dp, progress).toPx()
                if (size.width > inset * 2 && bottom > top) {
                    val stroke = 0.7.dp.toPx()
                    drawLine(divider, Offset(inset, top), Offset(size.width - inset, top), stroke)
                    drawLine(divider, Offset(inset, bottom), Offset(size.width - inset, bottom), stroke)
                }
            }
            .padding(horizontal = RAIL_PAD, vertical = LINES_PAD - gapRoom / 2),
        contentAlignment = Alignment.TopCenter
    ) {
        val rowRoom = maxHeight - gapRoom
        val baseGap = if ((rowRoom - LINE_GAP * (tabs - 1)) / tabs < LINE_ROOMY) LINE_GAP_TIGHT else LINE_GAP
        val line = ((rowRoom - baseGap * (tabs - 1)) / tabs).coerceIn(0.dp, LINE_HEIGHT)
        val gap = baseGap + extraGap
        Box(Modifier.heightIn(max = (line + gap) * tabs).fillMaxHeight(), contentAlignment = Alignment.Center) {
            Column(Modifier.fillMaxWidth()) {
                RAIL_TABS.forEachIndexed { index, tab ->
                    AnimatedVisibility(
                        visible = online || !tab.online,
                        enter = expandVertically(tween(TAB_FOLD_MS, easing = FaceEase)) + fadeIn(tween(TAB_FOLD_MS)),
                        exit = shrinkVertically(tween(TAB_FOLD_MS, easing = FaceEase)) + fadeOut(tween(TAB_FOLD_MS / 2)),
                    ) {
                        Box((if (tab == ShellTab.Friends) Modifier.friendsAnchor() else Modifier)
                            .padding(top = if (index == 0) 0.dp else gap)) {
                            RailItem(
                                tab = tab,
                                selected = tab == selected,
                                labels = labels,
                                opened = opened,
                                badge = if (tab == ShellTab.Friends) friendRequests else 0,
                                requester = nav?.selectedItem?.takeIf { tab == selected },
                                stay = stay,
                                height = line,
                                onClick = { onSelect(tab) }
                            ) {
                                value(tab)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Modifier.railPlate(shape: Shape): Modifier {
    val frost = frostOver(LocalGlassPane.current, FrostKind.Rail)
    val surface = eu.emufii.app.ui.theme.themeSurfacePaint(eu.emufii.app.ui.theme.SurfaceNames.RAIL) ?: return frostFace(frost, shape)
    val fill = if (LocalEmufiiDarkTheme.current) labelInk() else Day.rail
    return frostPane(frost) { shape }
        .graphicsLayer { alpha = PICTURED_RAIL }
        .drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            onDrawBehind {
                drawOutline(outline, fill)
                surface.draw(this, outline)
            }
        }
}

private fun Modifier.bannerTrim(music: Float): Modifier {
    val top = if (docked(LayoutBlocks.RAIL)) 0.dp else RAIL_CORNER
    val bottom = RAIL_CORNER * (1f - music)
    val shape = RoundedCornerShape(top, top, bottom, bottom)
    return graphicsLayer {
        this.shape = shape
        clip = true
        if (music > 0f) compositingStrategy = CompositingStrategy.Offscreen
    }.drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val start = (size.height - RAIL_CORNER.toPx()).coerceAtLeast(0f)
        val silver = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0f), Color.White.copy(alpha = 0.55f)), start, size.height)
        val shade = Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.64f)), start, size.height)
        val fade = Brush.verticalGradient(listOf(Color.White, Color.White.copy(alpha = 1f - music)), start, size.height)
        val bevel = Stroke(3.6.dp.toPx())
        val seam = Stroke(1.5.dp.toPx())
        onDrawWithContent {
            drawContent()
            if (music < 1f) {
                drawOutline(outline, silver, alpha = 1f - music, style = bevel)
                drawOutline(outline, shade, alpha = 1f - music, style = seam)
            }
            if (music > 0f) drawRect(fade, blendMode = BlendMode.DstIn)
        }
    }
}

@Composable
private fun RailHead(
    profile: Profile,
    onlineFriends: Int,
    online: Boolean,
    tabLabels: Float,
    opened: Float,
    frames: FrameTransition,
    headHeight: Dp,
    server: ServerProfile,
    cropWidth: Dp,
    rail: RailMotion,
    friendsHeader: Dp,
    friendsExtent: Float,
    musicHeader: Dp,
    musicOpen: Boolean,
    avatarFocus: FocusRequester,
    stay: (Rect) -> Rect,
    profileMenu: ProfileMenu,
) {
    val onClick = { if (profileMenu.open) profileMenu.back() else profileMenu.show() }
    val height = frames.header.height
    val profileWidth = frames.header.width
    val banner = frames.header.banner
    val context = LocalContext.current
    val phase = rail.music.floatValue
    val opacity = musicIdentityOpacity(phase) * frames.headerAlpha
    val bannerAlpha = if (musicHeader == 0.dp) opacity else frames.headerAlpha
    if (banner != null && bannerAlpha > 0f) {
        val reveal = smoothStep(0f, 0.65f, phase)
        val artHeight = lerp(height, friendsHeader, friendsExtent)
        val visibleHeight = lerp(artHeight, musicHeader + 6.dp, reveal)
        val strip = if (frames.progress > 0f) Modifier.width(profileWidth) else Modifier.fillMaxWidth()
        banner(strip.graphicsLayer { alpha = bannerAlpha }
            .height(visibleHeight).bannerTrim(reveal)
            .wrapContentHeight(Alignment.Top, unbounded = true).height(artHeight),
            if (frames.progress > 0f) profileWidth else cropWidth)
    }
    if (musicOpen && opacity == 0f) return
    val profilePhase = rail.profile
    val labels = smoothStep(0.18f, 0.90f, opened)
    val panel = labelInk()
    val compact = height < HEAD
    val foldedAvatar = if (compact) AVATAR_COMPACT else AVATAR
    val avatar = frames.header.portrait
    val profileInset = if (compact) 4.dp else 8.dp
    val onArt = profile.bannerFile != null
    val fullSize = avatar + AVATAR_RING * 2
    val scale = lerp(lerp(foldedAvatar, avatar, opened), foldedAvatar, friendsExtent) / avatar
    val faceSize = fullSize * scale
    val openCentre = frames.header.centerX
    val centreX = lerp(lerp(DISC_CENTRE, openCentre, opened), DISC_CENTRE, friendsExtent)
    val centreY = lerp(lerp(height / 2 + profileInset / 2, frames.header.centerY, opened), friendsHeader / 2, friendsExtent)
    val nameStart = lerp(openCentre + fullSize / 2 + 12.dp, DISC_CENTRE + foldedAvatar / 2 + 10.dp, friendsExtent)
    val identityWidth = lerp(RAIL_OPEN, profileWidth, profileExtent(profilePhase.value))
    val subtitleSwitch = 0.45f * tabLabels
    val showCode = profilePhase.value > subtitleSwitch
    val me = (server as? ServerProfile.Known)?.me?.takeIf { online }
    val frame = me?.frame
    val frameFraction = remember(context, frame) { ProfileFrames.entry(context, frame)?.avatarFraction }
    val frameSize = frameFraction?.let { avatar * scale / it } ?: faceSize
    Box(
        Modifier
            .fillMaxWidth()
            .height(headHeight)
            .graphicsLayer {
                alpha = opacity
                translationY = -4.dp.toPx() * (1f - opacity)
            }
            .focusProperties { canFocus = false }
            .tap(enabled = !musicOpen && phase == 0f && frames.progress == 0f, onClick = onClick)
    ) {
        Box(
            Modifier
                .offset(x = centreX - faceSize / 2, y = centreY - faceSize / 2)
                .size(faceSize)
                .focusRequester(avatarFocus)
                .navTarget(
                    enabled = !musicOpen && frames.progress == 0f, focusable = true, bounds = stay, onActivate = onClick,
                    name = stringResource(R.string.settings_page_profile).takeIf { tabLabels == 0f && opened == 0f },
                ) { focused ->
                    profileGlow(focused, frameSize)
                },
            contentAlignment = Alignment.Center
        ) {
            // Decode the portrait and its frame at the open size once through the whole fold.
            Box(
                Modifier
                    .requiredSize(fullSize)
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .avatarFrame(frame, avatar)
                    .then(if (onArt) Modifier.graphicsLayer { shadowElevation = 4.dp.toPx(); shape = CircleShape; clip = false } else Modifier)
                    .clip(CircleShape)
                    .background(panel)
                    .padding(AVATAR_RING)
            ) {
                Avatar(name = profile.name, imageFile = profile.avatarFile, size = avatar, animate = !server.refusesGifs)
            }
            if (online) Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(1.5.dp, 1.5.dp)
                    .size(17.dp)
                    .clip(CircleShape)
                    .background(panel)
                    .padding(2.5.dp)
            ) { eu.emufii.app.ui.components.StatusMark(eu.emufii.app.ui.components.ownStatus(), Modifier.matchParentSize()) }
        }
        // Measured at the open width whatever the plate's: the words are uncovered as it widens, never wrapped again.
        ProfileIdentity(
            name = profile.name,
            detail = when {
                !online -> stringResource(R.string.online_rail_offline)
                showCode -> profile.friendCode
                else -> pluralStringResource(R.plurals.shell_friends_online, onlineFriends, onlineFriends)
            },
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset(x = nameStart, y = centreY - headHeight / 2 + 4.dp * opened)
                .wrapContentWidth(Alignment.Start, unbounded = true)
                .widthIn(max = (identityWidth - nameStart - 12.dp).coerceAtLeast(0.dp))
                .graphicsLayer { alpha = labels },
        ) {
            when {
                !online -> 1f
                showCode -> smoothStep(subtitleSwitch, 0.84f, profilePhase.value)
                subtitleSwitch > 0f -> tabLabels * (1f - smoothStep(0f, subtitleSwitch, profilePhase.value))
                else -> 0f
            }
        }
        if (me?.spark == true && profilePhase.value > 0f) {
            Box(Modifier.wrapContentWidth(Alignment.Start, unbounded = true).width(profileWidth)) {
                SparkBadge(Modifier.align(Alignment.TopEnd).padding(8.dp).graphicsLayer { alpha = railFaceOpacity(profilePhase.value) })
            }
        }
    }
}

@Composable
private fun profileGlow(focused: Boolean, frameSize: Dp): Modifier {
    val opacity = animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = if (rememberAnimationsEnabled()) tween(220, easing = FaceEase) else snap(),
        label = "Profile focus",
    )
    return Modifier.drawWithCache {
        val radius = frameSize.toPx() * 0.9f
        val mint = Color(0xFFA3ECD7)
        val light = Brush.sweepGradient(
            0f to mint.copy(alpha = 0.20f),
            0.10f to mint.copy(alpha = 0.16f),
            0.35f to mint.copy(alpha = 0.37f),
            0.60f to mint.copy(alpha = 0.58f),
            0.85f to mint.copy(alpha = 0.37f),
            1f to mint.copy(alpha = 0.20f),
        )
        val falloff = Brush.radialGradient(
            0f to Color.Transparent,
            0.28f to Color.White.copy(alpha = 0.53f),
            0.47f to Color.White,
            0.56f to Color.White.copy(alpha = 0.89f),
            0.67f to Color.White.copy(alpha = 0.53f),
            0.79f to Color.White.copy(alpha = 0.18f),
            0.92f to Color.White.copy(alpha = 0.04f),
            1f to Color.Transparent,
            radius = radius,
        )
        val glow = Brush.composite(light, falloff, BlendMode.DstIn)
        onDrawBehind {
            if (opacity.value > 0f) drawCircle(glow, radius, alpha = opacity.value)
        }
    }
}

@Composable
private fun RailItem(
    tab: ShellTab,
    selected: Boolean,
    labels: Float,
    opened: () -> Float,
    badge: Int,
    requester: FocusRequester?,
    stay: (Rect) -> Rect,
    height: Dp,
    onClick: () -> Unit,
    value: @Composable () -> Unit,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val plate = labelInk()
    Box(
        Modifier
            .fillMaxWidth()
            .height(height)
            .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
            .semantics { this.selected = selected }
            .skyTap(
                ITEM_SHAPE, role = Role.Tab, preferred = selected, navBounds = stay, renew = tab,
                name = stringResource(tab.label).takeIf { labels == 0f }, onClick = onClick,
            )
    ) {
        EmbossedSkyIcon(
            tab.glyph,
            Modifier.align(Alignment.CenterStart)
                .offset(x = DISC_CENTRE - RAIL_PAD - GLYPH / 2)
                .size(GLYPH)
        )
        Text(
            stringResource(tab.label),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = ink,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = NAME_START - RAIL_PAD)
                .wrapContentWidth(Alignment.Start, unbounded = true)
                .graphicsLayer { alpha = labels }
        )
        // The value waits for a plate wide enough not to cross the label.
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 14.dp)
                .wrapContentWidth(Alignment.End, unbounded = true)
                .graphicsLayer { alpha = minOf(labels, smoothStep(0.85f, 1f, opened())) }
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) {
                value()
            }
        }
        if (badge > 0) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .offset(BADGE_X, 2.dp)
                    .graphicsLayer { alpha = 1f - labels }
                    .drawBehind {
                        val ring = 2.dp.toPx()
                        drawRoundRect(plate, Offset(-ring, -ring), Size(size.width + ring * 2, size.height + ring * 2), CornerRadius(size.height / 2f + ring))
                        drawRoundRect(Coral.deep, cornerRadius = CornerRadius(size.height / 2f))
                    }
                    .heightIn(min = 17.dp)
                    .widthIn(min = 17.dp)
                    .padding(horizontal = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (badge > 99) "99+" else badge.toString(),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    fontSize = 10.5.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.Black,
                    color = Color.White,
                    maxLines = 1
                )
            }
        }
    }
}

/** What each line says at its end, from what the app already holds: a figure it does not have is left out. */
@Composable
private fun RailValue(tab: ShellTab, games: Int?, sessions: Int?, online: Int, requests: Int, requestFrom: String?) {
    val tint = LocalContentColor.current
    val plain: @Composable (String) -> Unit = {
        Text(
            it,
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            fontSize = 12.5.sp,
            fontWeight = FontWeight(750),
            color = tint,
            maxLines = 1,
            softWrap = false
        )
    }
    when (tab) {
        ShellTab.Library -> games?.let { plain(it.toString()) }
        ShellTab.Music -> Unit
        ShellTab.Sessions -> sessions?.takeIf { it > 0 }?.let { plain(pluralStringResource(R.plurals.shell_sessions_open, it, it)) }
        ShellTab.Friends -> when {
            requests > 0 -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (requestFrom != null) RequesterDisc(requestFrom)
                Box(
                    Modifier.height(20.dp).clip(PillShape).background(Coral.deep).padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        pluralStringResource(R.plurals.shell_requests, requests, requests),
                        fontSize = 11.5.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight(850),
                        color = Color.White,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
            online > 0 -> plain(pluralStringResource(R.plurals.shell_online_short, online, online))
            else -> {}
        }
        ShellTab.Settings -> Canvas(Modifier.size(14.dp)) {
            val u = size.minDimension / 24f
            val chevron = Path().apply {
                moveTo(9f * u, 5f * u)
                lineTo(16f * u, 12f * u)
                lineTo(9f * u, 19f * u)
            }
            drawPath(chevron, tint, style = Stroke(2.6f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** The first asker's initial on their avatar's colours, ringed in the well's ink. */
@Composable
private fun RequesterDisc(name: String) {
    val (c1, c2) = avatarTones(name)
    val ring = wellInk()
    Box(
        Modifier
            .size(20.dp)
            .drawBehind {
                drawCircle(ring, radius = size.minDimension / 2f + 2.dp.toPx())
                drawCircle(Brush.linearGradient(listOf(c1, c2)))
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            name.trim().take(1).uppercase(),
            fontSize = 10.5.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Black,
            color = Color.White,
            maxLines = 1
        )
    }
}

/** The stub: the server's bars and, open, its name and figures; under them the Start key, which closes once open. */
@Composable
private fun RailFoot(online: Boolean, labels: Float, opened: () -> Float, height: Dp) {
    Box(Modifier.fillMaxWidth().height(height).clipToBounds()) {
        Box(Modifier.fillMaxWidth().height(height - KEYS_HEIGHT - KEYS_BOTTOM - SERVER_GAP), contentAlignment = Alignment.CenterStart) {
            // Offline the stub keeps its height: only the lamp fades, and its polling stops with it.
            AnimatedVisibility(online, enter = fadeIn(tween(TAB_FOLD_MS)), exit = fadeOut(tween(TAB_FOLD_MS / 2))) {
                VpsLamp(
                    dotSize = BARS,
                    bars = true,
                    shape = ITEM_SHAPE,
                    bare = DpSize(LAMP_WIDTH, LAMP_HEIGHT),
                    labelProgress = labels,
                    modifier = Modifier
                        .padding(start = lerp(DISC_CENTRE - LAMP_WIDTH / 2, RAIL_PAD, labels))
                        .widthIn(max = lerp(LAMP_WIDTH, RAIL_OPEN - RAIL_PAD, labels))
                )
            }
        }
        RailKeys(labels, opened, Modifier.align(Alignment.BottomStart).padding(bottom = KEYS_BOTTOM))
    }
}

/** The key that opens the rail and closes it. It stays composed: built on the fold, the cap cost the frame that starts it. */
@Composable
private fun RailKeys(labels: Float, opened: () -> Float, modifier: Modifier) {
    var cap by remember { mutableIntStateOf(0) }
    val slot = RAIL_FOLDED - RAIL_PAD * 2
    Row(
        modifier
            .padding(start = RAIL_PAD)
            .graphicsLayer {
                val folded = (slot.toPx() - cap) / 2f
                translationX = folded + (RAIL_PAD.toPx() - folded) * opened()
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(Modifier.onSizeChanged { cap = it.width }) {
            val accent = accentUi()
            val tint = if (LocalEmufiiDarkTheme.current) accent else Teal.ink
            KeyFace("Start", KEYS_HEIGHT, accent.copy(alpha = 0.12f).compositeOver(labelInk()), tint, 10.5.sp)
        }
        Text(
            stringResource(R.string.common_close),
            fontSize = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.graphicsLayer { alpha = labels }
        )
    }
}

internal fun smoothStep(from: Float, to: Float, x: Float): Float {
    val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun profileExtent(phase: Float) = Ease.Settle.transform((phase / 0.86f).coerceIn(0f, 1f))

internal fun musicIdentityOpacity(phase: Float) = 1f - smoothStep(0f, 0.42f, phase)

internal fun musicPanelOpacity(phase: Float) = smoothStep(0.42f, 0.86f, phase)

internal fun musicHeaderHeight(short: Boolean, hasBanner: Boolean) = when {
    !hasBanner -> 0.dp
    short -> 42.dp
    else -> 52.dp
}

internal fun railExitCursorAlpha(phase: Float) = smoothStep(0.74f, 1f, phase)

internal fun railListOpacity(phase: Float) = 1f - smoothStep(0.07f, 0.60f, phase)

internal fun railFaceOpacity(phase: Float) = smoothStep(0.26f, 0.86f, phase)

@Composable
private fun BottomBar(
    selected: ShellTab?,
    onSelect: (ShellTab) -> Unit,
    friendRequests: Int,
    onlineFriends: Int,
    nav: ShellNavigation?,
    onMusicAnchor: (Rect) -> Unit,
) {
    val safe = safePadding()
    val dir = LocalLayoutDirection.current
    val height = barHeight(LocalDensity.current)
    val title = stringResource(R.string.shell_navigation)
    val online by eu.emufii.app.settings.EmufiiOnline.enabled.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Box(
            Modifier
                .padding(
                    start = safe.calculateStartPadding(dir) + BAR_GAP,
                    end = safe.calculateEndPadding(dir) + BAR_GAP,
                    bottom = safe.calculateBottomPadding() + BAR_GAP
                )
                .themeBlock("shell.rail")
                .widthIn(max = BAR_MAX)
                .fillMaxWidth()
                .height(height)
                .semantics { paneTitle = title }
        ) {
            Box(Modifier.matchParentSize().labelPlate(BAR_SHAPE))
            NavGroup(contain = NavAxis.Horizontal, chrome = true) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ShellTab.entries.filter { online || !it.online }.forEach { tab ->
                        BarItem(
                            tab = tab,
                            selected = tab == selected,
                            badge = if (tab == ShellTab.Friends) friendRequests else 0,
                            dot = tab == ShellTab.Friends && onlineFriends > 0,
                            requester = nav?.selectedItem?.takeIf { tab == selected },
                            onClick = { onSelect(tab) },
                            modifier = Modifier.weight(1f).then(when (tab) {
                                ShellTab.Friends -> Modifier.friendsAnchor()
                                ShellTab.Music -> Modifier.onGloballyPositioned { onMusicAnchor(it.boundsInRoot()) }
                                else -> Modifier
                            })
                        )
                    }
                    if (online) Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        VpsLamp(dotSize = 12.dp, label = LampLabel.LATENCY)
                    }
                }
            }
        }
    }
}

@Composable
private fun BarItem(
    tab: ShellTab,
    selected: Boolean,
    badge: Int,
    dot: Boolean,
    requester: FocusRequester?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = tab.tone.color()
    val icon = if (selected) tab.tone.ink() else MaterialTheme.colorScheme.onSurfaceVariant
    val ink = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
    val pill by animateFloatAsState(if (selected) 1f else 0f, tween(MARKER_MS, easing = RailEase), label = "bar-pill")
    Column(
        modifier
            .fillMaxHeight()
            .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
            .semantics { this.selected = selected }
            .skyTap(ITEM_SHAPE, role = Role.Tab, preferred = selected, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
    ) {
        Box(
            Modifier
                .size(width = 52.dp, height = 30.dp)
                .drawBehind {
                    if (pill > 0f) {
                        val w = size.width * (0.6f + 0.4f * pill)
                        drawRoundRect(
                            accent.copy(alpha = ACTIVE_FILL * pill),
                            topLeft = Offset((size.width - w) / 2f, 0f),
                            size = Size(w, size.height),
                            cornerRadius = CornerRadius(size.height / 2f)
                        )
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            SkyIcon(tab.glyph, icon)
            if (badge > 0 || dot) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset((-10).dp, 3.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (badge > 0) CompatBroken else GoodDark)
                )
            }
        }
        Text(
            stringResource(tab.label),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.ExtraBold,
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** `--rail-ease`. */
private val RailEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/** The settings plate's face resize. */
private val FaceEase = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private val KeyboardReturn = tween<Float>(Beat.PAGE_OUT, easing = LinearEasing)
private const val KEYBOARD_LEAD_MS = 48

/** `--compat-broken`, the desktop's alert red behind the request count. */
private val CompatBroken: Color get() = themeColor("sky.shell.compat-broken", 0xFFE5604F)

private val RAIL_OPEN = 264.dp
private val MUSIC_WIDTH = 456.dp
private val RAIL_FOLDED = 76.dp
internal val RAIL_GAP = 14.dp
private val RAIL_PAD = 10.dp
private val RAIL_CORNER = 16.dp
private val RAIL_SHAPE = RoundedCornerShape(RAIL_CORNER)
private val ITEM_SHAPE = RoundedCornerShape(14.dp)
/** The discs, the avatar and the server's bars all sit on the folded rail's centre line, so folding moves none of them. */
private val DISC_CENTRE = RAIL_FOLDED / 2
private val HEAD = 92.dp
private val HEAD_COMPACT = 64.dp
private val SHORT_RAIL = 380.dp
private val AVATAR = 44.dp
private val AVATAR_COMPACT = 38.dp
private val AVATAR_RING = 3.dp
private val NAME_START = 70.dp
private val FOOT = 88.dp
private val FOOT_COMPACT = 74.dp
private val GLYPH = 25.dp
/** The card lines' and the head's gap between a disc and its words. */
private val BADGE_X = 38.dp
private val BARS = 20.dp
private val LAMP_WIDTH = 48.dp
private val LAMP_HEIGHT = 34.dp
private val LINE_HEIGHT = 46.dp
private val LINE_ROOMY = 38.dp
private val LINE_GAP_TIGHT = 2.dp
private const val TAB_FOLD_MS = 320
private val LINE_GAP = 4.dp
private val LINES_PAD = 14.dp
private val SERVER_GAP = 6.dp
private val KEYS_BOTTOM = 7.dp
private val KEYS_HEIGHT = 22.dp
private const val ACTIVE_FILL = 0.14f
private const val RAIL_MS = 260
private const val RAIL_CLOSE_MS = 280
private const val MARKER_MS = 300

private val BAR_GAP = 10.dp
private val BAR_MAX = 520.dp
private val BAR_SHAPE = RoundedCornerShape(15.dp)
private val BAR_BASE = 48.dp
private val BAR_LABEL_LINE = 15.sp

/** On the Friends tab: the popup grows out of its place and folds back into it. */
private fun Modifier.friendsAnchor(): Modifier = onGloballyPositioned {
    eu.emufii.app.ui.FriendsPopup.anchor = it.boundsInRoot()
}
