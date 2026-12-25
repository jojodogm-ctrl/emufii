package eu.emufii.app.ui.screens.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import eu.emufii.app.R
import eu.emufii.app.ui.nav.navTarget
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.ui.Ease
import eu.emufii.app.ui.beat
import eu.emufii.app.ui.components.fadingScroll
import eu.emufii.app.ui.nav.LocalNavHold
import eu.emufii.app.ui.nav.LocalNavLayer
import eu.emufii.app.ui.nav.NavLanding
import eu.emufii.app.ui.screens.library.GrowCard
import eu.emufii.app.ui.screens.library.PopupFooter
import eu.emufii.app.ui.tap
import kotlinx.coroutines.flow.collectLatest

/**
 * Every face of the settings plate. A section opens from Home and goes back to it; the rest open from a line of
 * their section and go back to that line. [lazy] faces hold a list the pad walks by itself, never scrolled with the face.
 */
internal enum class SettingsFace(val parent: SettingsFace?, val lazy: Boolean = false, val typing: Boolean = false) {
    Home(null),
    Profile(Home),
    Online(Home),
    Library(Home),
    Consoles(Home),
    ConsoleDetail(Consoles),
    ConsolePlayer(ConsoleDetail),
    ConsoleVideo(ConsolePlayer),
    SoloEmulator(ConsoleDetail),
    MultiEmulator(ConsoleDetail),
    Appearance(Home),
    GameVideo(Appearance),
    Artwork(Home),
    System(Home),
    About(Home),
    PreviewAccess(About, typing = true),
    Credits(About),
    CreditsTeam(Credits),
    CreditsEmulators(Credits),
    CreditsNetwork(Credits),
    CreditsData(Credits),
    CreditsCases(Credits),
    CreditsCompanion(Credits),
    CreditsType(Credits),
    CreditsLibraries(Credits),
    CreditsNotices(Credits),
    Name(Profile, typing = true),
    SignOut(Online),
    OnlineOff(Online),
    Language(System),
    Reset(System),
    Logs(System),
    LogsClear(Logs),
    Sources(Artwork),
    Fields(Artwork),
    Picks(Artwork, lazy = true),
    GameArt(Artwork, lazy = true),
    ArtKey(Artwork, typing = true),
    IiDbKey(Artwork, typing = true),
    JingleRepo(Artwork, typing = true),
    Themes(Appearance),
    ThemeDetail(Themes),
    AssetGames(Themes),
    Resources(AssetGames),
    Scene(AssetGames),
    Events(AssetGames),
    Behaviors(AssetGames),
    AssetTools(Resources),
    AssetGamePicker(Resources, lazy = true),
    AssetGroups(AssetGamePicker),
    AssetSounds(AssetGroups),
    AssetImages(AssetGroups),
    AssetUse(AssetImages),
    AssetPlace(AssetUse),
    AssetEditLayer(Scene),
    AssetBank(Resources),
    AssetBankItem(AssetBank),
    AssetBankPlace(AssetBankItem),
    AssetBankGame(AssetBankItem, lazy = true),
    AssetBankGameArt(AssetBankGame),
    AssetBankGamePlace(AssetBankGameArt),
    AssetArtworks(AssetGroups),
    AssetDump(AssetBank),
    ThemeDelete(ThemeDetail),
    ThemePublish(ThemeDetail);

    val consoleMenu: Boolean get() = this == Consoles || this == ConsoleDetail || parent == ConsoleDetail
    val section: Boolean get() = parent == Home

    companion object {
        val sections = listOf(Profile, Online, Library, Consoles, Appearance, Artwork, System, About)
    }
}

/**
 * The settings as one plate of the library card's family, grown out of the floor when the screen opens. A face that
 * changes keeps the plate and resizes it from its foot, or with [fill] keeps it [maxHeight] tall, the footer at its
 * foot. The ring comes in with the new lines on the face's preferred stop. [footer] stays under the lines when
 * they scroll.
 */
@Composable
internal fun SettingsPlate(
    nav: SettingsNav,
    focus: SettingsFocus,
    enabled: Boolean,
    width: Dp,
    maxHeight: Dp,
    modifier: Modifier = Modifier,
    fill: Boolean = false,
    footer: @Composable (SettingsFace) -> Unit,
    content: @Composable ColumnScope.(SettingsFace) -> Unit,
) {
    val delay = if (nav.face.consoleMenu) FACE_OUT_MS else FACE_IN_DELAY_MS
    val enter = beat<Float>(FACE_IN_MS, Ease.Settle, delay)
    val exit = beat<Float>(FACE_OUT_MS, Ease.Dissolve)
    val resize = beat<IntSize>(FACE_SIZE_MS, Ease.Land)
    GrowCard(
        open = true,
        anchor = null,
        edge = Color.Transparent,
        onProgress = {},
        modifier = modifier.width(width).then(if (fill) Modifier.height(maxHeight) else Modifier.heightIn(max = maxHeight))
    ) {
        val parent = LocalNavHold.current
        val layer = LocalNavLayer.current
        if (enabled && layer != null) NavLanding(nav.face)
        AnimatedContent(
            targetState = nav.face,
            // The faces fade per draw, never through a layer the size of the plate: a crossfade is two of them per frame.
            transitionSpec = {
                (EnterTransition.None togetherWith ExitTransition.None)
                    .using(SizeTransform(clip = false) { _, _ -> resize })
            },
            contentAlignment = Alignment.BottomCenter,
            label = "settings-face",
            modifier = if (fill) Modifier.weight(1f) else Modifier
        ) { face ->
            val opacity = transition.animateFloat(
                transitionSpec = { if (targetState == EnterExitState.Visible) enter else exit },
                label = "settings-face-opacity",
            ) { if (it == EnterExitState.Visible) 1f else 0f }
            val hold = remember(parent, opacity) {
                derivedStateOf { parent?.value == true || opacity.value < FACE_RING_AT }
            }
            val scroll = if (face == SettingsFace.Consoles) nav.consoleScroll else rememberScrollState()
            val reach = remember { FaceReach() }
            val live = enabled && face == nav.face
            val scope = LineScope(face, live, nav, focus, if (face.lazy) null else scroll, reach)
            CompositionLocalProvider(
                LocalNavLayer provides layer.takeIf { live },
                LocalNavHold provides hold,
                LocalLines provides scope,
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .then(if (fill) Modifier.fillMaxHeight() else Modifier)
                        .graphicsLayer {
                            alpha = opacity.value
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                        },
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (face.lazy) {
                        content(face)
                        if (fill) Spacer(Modifier.weight(1f))
                    } else {
                        Column(
                            Modifier
                                .weight(1f, fill = fill)
                                .fillMaxWidth()
                                .fadingScroll(scroll, EDGE_FADE)
                                .onGloballyPositioned { reach.content = it },
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) { content(face) }
                    }
                    Spacer(Modifier.height(1.dp))
                    footer(face)
                }
            }
        }
    }
}

/**
 * A face's head: its title, a line under it, and a back chevron that is a stop of its own, reached from the first
 * line, run by A or the finger (B goes back as well). The face never lands on it.
 */
@Composable
internal fun FaceHeader(title: String, sub: String?, onBack: (() -> Unit)?, leading: (@Composable () -> Unit)? = null) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().padding(start = 2.dp, end = 4.dp, bottom = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leading != null) {
            leading()
        } else if (onBack != null) {
            BackChevron(onBack)
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun BackChevron(onBack: () -> Unit) {
    val lines = LocalLines.current
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val latest by rememberUpdatedState(onBack)
    val owner = remember { LineOwner() }
    owner.onActivate = { latest() }
    LaunchedEffect(owner, lines?.scroll) {
        val scroll = lines?.scroll ?: return@LaunchedEffect
        snapshotFlow { owner.focused }.collectLatest { if (it) scroll.animateScrollTo(0) }
    }
    val live = lines?.live ?: true
    val name = stringResource(R.string.panel_hint_back)
    Box(
        Modifier
            .size(32.dp)
            .semantics { contentDescription = name }
            .navTarget(owner = owner, enabled = live, shape = CircleShape, landing = false, name = name,
                focusIndicator = if (lines?.face?.consoleMenu == true) consoleCursor(CircleShape) else null)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
            .tap(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = live, role = Role.Button) { latest() },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(14.dp)) {
            val u = size.width / 24f
            drawLine(secondary, Offset(15f * u, 5f * u), Offset(8f * u, 12f * u), strokeWidth = 2.6f * u, cap = StrokeCap.Round)
            drawLine(secondary, Offset(8f * u, 12f * u), Offset(15f * u, 19f * u), strokeWidth = 2.6f * u, cap = StrokeCap.Round)
        }
    }
}

@Composable
internal fun FaceFooter(vararg hints: Pair<String, String>) = PopupFooter(*hints)

private val EDGE_FADE = 14.dp
private const val FACE_OUT_MS = 125
private const val FACE_IN_DELAY_MS = 24
private const val FACE_IN_MS = 200
private const val FACE_SIZE_MS = 255
private const val FACE_RING_AT = 0.45f
