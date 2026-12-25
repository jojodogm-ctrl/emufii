package eu.emufii.app.ui.screens

import eu.emufii.app.ui.theme.themeColor

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import eu.emufii.app.R
import eu.emufii.app.secondscreen.SecondScreen
import eu.emufii.app.secondscreen.SecondScreenModel
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.theme.Teal
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SplashScreen(ready: Boolean, onDone: () -> Unit, settled: Boolean = false, maxMs: Long? = null, minMs: Long? = null) {
    DisposableEffect(Unit) {
        val token = SecondScreen.putAside(SecondScreenModel.Idle)
        onDispose { SecondScreen.takeBack(token) }
    }

    var floorPassed by remember { mutableStateOf(false) }
    var expired by remember { mutableStateOf(false) }
    // A relaunch never holds the logo longer than RELAUNCH_CAP_MS: a preload pass that keeps reporting progress
    // (89 games on a slow link) kept the stall timer below from ever expiring, and the Thor sat an hour on the logo.
    // The first launch after the onboarding keeps waiting for the library it is filling.
    LaunchedEffect(settled) {
        val cap = splashCapMs(settled) ?: return@LaunchedEffect
        delay(cap)
        expired = true
    }
    LaunchedEffect(Unit) {
        val floor = minMs ?: MIN_MS
        delay(floor)
        floorPassed = true
        eu.emufii.app.artwork.ArtworkPreload.whileMoving(maxMs ?: STALL_MS) { false }
        expired = true
    }
    LaunchedEffect(ready, floorPassed, expired) {
        if ((ready && floorPassed) || expired) onDone()
    }

    val view = LocalView.current
    DisposableEffect(view) {
        val controller = WindowCompat.getInsetsController(
            (view.context as android.app.Activity).window, view
        )
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { controller.show(WindowInsetsCompat.Type.navigationBars()) }
    }

    val motion = rememberAnimationsEnabled()
    val blooms = motion && !settled
    val bloom = remember { Animatable(if (blooms) 0f else 1f) }
    val name = remember { Animatable(if (blooms) 0f else 1f) }
    val line = remember { Animatable(if (blooms) 0f else 1f) }
    LaunchedEffect(blooms) {
        if (!blooms) return@LaunchedEffect
        launch { bloom.animateTo(1f, tween(BLOOM_MS, easing = Settle)) }
        launch { name.animateTo(1f, tween(RISE_MS, delayMillis = NAME_DELAY_MS, easing = Settle)) }
        launch { line.animateTo(1f, tween(RISE_MS, delayMillis = LINE_DELAY_MS, easing = Settle)) }
    }

    // The system splash's own field, in the theme's colour: Android is told it each time the theme changes.
    val dark = eu.emufii.app.ui.theme.LocalEmufiiDarkTheme.current
    val oled = eu.emufii.app.ui.theme.LocalEmufiiOledTheme.current
    val field = when {
        oled -> Color.Black
        dark -> LaunchInk
        else -> LaunchCream
    }
    val ink = if (dark) LaunchText else LaunchInkText
    Column(
        Modifier
            .fillMaxSize()
            .background(field)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { if (ready) onDone() },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(Modifier.weight(1f), Arrangement.Center, Alignment.CenterHorizontally) {
            Image(
                painter = painterResource(R.drawable.emufii_logo_v3),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .size(LOGO_SIZE)
                    .graphicsLayer {
                        alpha = bloom.value
                        val s = 0.9f + 0.1f * bloom.value
                        scaleX = s
                        scaleY = s
                    }
                    .blur(BLOOM_BLUR * (1f - bloom.value))
            )
            Spacer(Modifier.height(22.dp))
            Text(
                stringResource(R.string.app_name),
                style = MaterialTheme.typography.displayMedium,
                fontWeight = FontWeight.Black,
                fontSize = 34.sp,
                color = ink,
                modifier = Modifier.graphicsLayer {
                    alpha = name.value
                    translationY = (1f - name.value) * RISE_DP.toPx()
                }
            )
            Spacer(Modifier.height(30.dp))
            val loading = stringResource(R.string.shell_loading)
            val done by eu.emufii.app.artwork.ArtworkPreload.progress.collectAsState()
            GlintLine(
                moving = motion,
                done = done,
                track = ink.copy(alpha = 0.10f),
                glint = if (dark) Teal.bright else Teal.deep,
                modifier = Modifier
                    .semantics {
                        contentDescription = loading
                        progressBarRangeInfo = done?.let { ProgressBarRangeInfo(it, 0f..1f) } ?: ProgressBarRangeInfo.Indeterminate
                    }
                    .graphicsLayer {
                        alpha = line.value
                        translationY = (1f - line.value) * RISE_DP.toPx()
                    }
            )
        }
        if (settled) FirstLoadNote(ink, if (dark) Teal.bright else Teal.deep, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 44.dp))
    }
}

/**
 * Only on the loading screen that follows the onboarding: every case's faces are fetched that once, which can take a
 * while on a large library, and a screen that only glints for half a minute reads as stuck.
 */
@Composable
private fun FirstLoadNote(ink: Color, accent: Color, modifier: Modifier = Modifier) {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(NOTE_DELAY_MS)
        shown.animateTo(1f, tween(NOTE_IN_MS, easing = Settle))
    }
    val done by eu.emufii.app.artwork.ArtworkPreload.progress.collectAsState()
    Row(
        modifier
            .widthIn(max = 520.dp)
            .graphicsLayer {
                alpha = shown.value
                translationY = (1f - shown.value) * RISE_DP.toPx()
            }
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
            .background(ink.copy(alpha = 0.06f))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(36.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(11.dp)).background(accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.size(18.dp)) {
                val u = size.minDimension / 24f
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(12f * u, 3f * u); lineTo(13.8f * u, 8.2f * u); lineTo(19f * u, 10f * u); lineTo(13.8f * u, 11.8f * u)
                    lineTo(12f * u, 17f * u); lineTo(10.2f * u, 11.8f * u); lineTo(5f * u, 10f * u); lineTo(10.2f * u, 8.2f * u); close()
                }
                drawPath(path, accent, style = androidx.compose.ui.graphics.drawscope.Stroke(2f * u, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            }
        }
        Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.splash_first_title), fontSize = 14.5.sp, fontWeight = FontWeight.Black, color = ink)
            Text(stringResource(R.string.splash_first_body), fontSize = 12.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, color = ink.copy(alpha = 0.66f))
        }
        val percent = done?.let { (it.coerceIn(0f, 1f) * 100).toInt() }
        Text(
            if (percent != null) "$percent %" else "",
            fontSize = 15.sp,
            fontWeight = FontWeight.Black,
            color = accent,
            modifier = Modifier.widthIn(min = 48.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.End
        )
    }
}

private const val NOTE_DELAY_MS = 900L
private const val NOTE_IN_MS = 520

/** The glint runs over the track; once the art pass has started, the part it has covered fills in teal. */
@Composable
internal fun GlintLine(moving: Boolean, done: Float?, track: Color, glint: Color, modifier: Modifier = Modifier) {
    val travel = if (moving) {
        val transition = rememberInfiniteTransition(label = "splash-glint")
        val t by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(GLINT_MS, easing = Glint), RepeatMode.Restart),
            label = "splash-glint-x"
        )
        t
    } else 0.5f
    Canvas(modifier.width(LINE_WIDTH).height(LINE_HEIGHT).clip(androidx.compose.foundation.shape.CircleShape)) {
        val r = CornerRadius(size.height / 2f)
        drawRoundRect(track, cornerRadius = r)
        if (done != null) drawRoundRect(glint.copy(alpha = 0.55f), size = Size(size.width * done.coerceIn(0f, 1f), size.height), cornerRadius = r)
        val w = size.width * 0.4f
        val x = -w + (size.width * 0.4f * 2.5f + w) * travel
        drawRoundRect(
            Brush.horizontalGradient(listOf(Color.Transparent, glint, Color.Transparent), startX = x, endX = x + w),
            topLeft = Offset(x, 0f),
            size = Size(w, size.height),
            cornerRadius = r
        )
    }
}

/** `launch_ink`, `launch_cream`: the same fields as the system splash's, per theme. */
private val LaunchInk: Color get() = themeColor("splash-screen.launch-ink", 0xFF090711)
private val LaunchText: Color get() = themeColor("splash-screen.launch-text", 0xFFF0EAF5)
private val LaunchCream: Color get() = themeColor("splash-screen.launch-cream", 0xFFF1EFEA)
private val LaunchInkText: Color get() = themeColor("splash-screen.launch-ink-text", 0xFF221B26)

private val Settle = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private val Glint = CubicBezierEasing(0.45f, 0f, 0.55f, 1f)

private val LOGO_SIZE = 132.dp
private val BLOOM_BLUR = 14.dp
private val RISE_DP = 10.dp
private val LINE_WIDTH = 120.dp
private val LINE_HEIGHT = 3.dp

private const val BLOOM_MS = 760
private const val RISE_MS = 640
private const val NAME_DELAY_MS = 140
private const val LINE_DELAY_MS = 260
private const val GLINT_MS = 1100

/** The desktop's `setTimeout(advance, 1500)`; the library must also be ready. */
private const val MIN_MS = 1500L

private const val STALL_MS = 50_000L
private const val RELAUNCH_CAP_MS = 20_000L

/** The logo's hard ceiling: none for the first launch after the onboarding, [RELAUNCH_CAP_MS] otherwise. */
internal fun splashCapMs(fromOnboarding: Boolean): Long? = if (fromOnboarding) null else RELAUNCH_CAP_MS
