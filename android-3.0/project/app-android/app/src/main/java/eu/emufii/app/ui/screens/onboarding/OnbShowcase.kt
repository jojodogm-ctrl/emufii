package eu.emufii.app.ui.screens.onboarding

import eu.emufii.app.ui.theme.themeColor

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.artwork.ArtworkStore
import eu.emufii.app.artwork.CoverThumbs
import eu.emufii.app.artwork.artworkResult
import eu.emufii.app.library.Console
import eu.emufii.app.library.Rom
import eu.emufii.app.settings.SettingsStore
import androidx.compose.runtime.collectAsState
import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import eu.emufii.app.ui.components.SkeletonSheen
import eu.emufii.app.ui.components.rememberSkeletonSheen
import eu.emufii.app.ui.components.skeleton
import eu.emufii.app.ui.components.skeletonStage
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.ShadowTone
import kotlinx.coroutines.delay

/** A blank case per family, its cover a skeleton: the shape artwork will take, with no game's art on it. */
private class CaseLook(val width: Dp, val height: Dp, val body: Color, val band: Color?, val spine: Color?)

private val CASES: List<CaseLook> get() = listOf(
    CaseLook(66.dp, 92.dp, themeColor("onboarding.showcase.case-1-body", 0xFF1C1B22), null, themeColor("onboarding.showcase.case-1-band", 0xFF2D63D8)),
    CaseLook(62.dp, 98.dp, themeColor("onboarding.showcase.case-2-body", 0xFFF4F4F6), themeColor("onboarding.showcase.case-2-label", 0xFFE4002B), null),
    CaseLook(70.dp, 62.dp, themeColor("onboarding.showcase.case-3-body", 0xFFF1F1F3), themeColor("onboarding.showcase.case-3-label", 0xFFB9BCC6), null),
    CaseLook(66.dp, 92.dp, themeColor("onboarding.showcase.case-4-body", 0xFF2A2140), null, themeColor("onboarding.showcase.case-4-band", 0xFF6B5BC4)),
)

/**
 * Four boxes from the player's own library, a console each where it can: the front the shelf will print, from the
 * bundled catalogue. A library still empty (the folder skipped) shows the blank cases instead.
 */
/**
 * The boxes the artwork page shows, chosen and fetched as soon as the folder's games are known: picked when the page
 * opened, a catalogue read and four downloads kept the page on skeletons for seconds.
 */
internal object ShowcaseBoxes {
    val chosen = kotlinx.coroutines.flow.MutableStateFlow<List<Pair<Console, String>>?>(null)

    suspend fun prepare(context: Context, roms: List<Rom>) = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val store = ArtworkStore(app)
        val key = SettingsStore.get(app).steamGridDbKey.value
        val picked = mutableListOf<Pair<Console, String>>()
        val used = HashSet<String>()
        // One per console first, then more of the same once every console has given one.
        for (pass in 0..1) for (rom in roms) {
            if (picked.size == SHOWN) break
            if (pass == 0 && picked.any { it.first == rom.console }) continue
            if (!used.add(rom.uri.toString())) continue
            val front = artworkResult {
                store.iconUrl(rom, key)?.takeIf { CoverThumbs.prepare(app, rom, it) }
            }.getOrNull() ?: continue
            if (picked.none { it.second == front }) picked += rom.console to front
        }
        chosen.value = picked
        val loader = coil3.SingletonImageLoader.get(app)
        picked.forEach { (_, url) ->
            runCatching { loader.execute(coil3.request.ImageRequest.Builder(app).data(url).size(CASE_PX).build()) }
        }
    }
}

@Composable
internal fun LibraryCases(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prepared by ShowcaseBoxes.chosen.collectAsState()
    LaunchedEffect(Unit) {
        if (ShowcaseBoxes.chosen.value == null) {
            val roms = withContext(Dispatchers.IO) {
                runCatching { eu.emufii.app.library.RomsRepository.get(context.applicationContext).cachedOrScan() }.getOrDefault(emptyList())
            }
            ShowcaseBoxes.prepare(context, roms)
        }
    }
    val boxes = prepared
    val sheen = rememberSkeletonSheen()
    Box(modifier.fillMaxWidth().fadesWhole(), contentAlignment = Alignment.Center) {
        Row(
            Modifier.skeletonStage(sheen).padding(top = 4.dp, bottom = 2.dp),
            horizontalArrangement = Arrangement.spacedBy((-12).dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.Bottom
        ) {
            val list = boxes
            val count = if (list.isNullOrEmpty()) CASES.size else list.size
            repeat(count) { i ->
                val tilt = (i - (count - 1) / 2f) * 4f
                val lift = if (count >= 3 && (i == count / 2 || i == (count - 1) / 2)) (-4).dp else 0.dp
                val place = Modifier.rotate(tilt).offset(y = lift)
                when {
                    list == null -> Case(CASES[i], sheen, place)
                    list.isEmpty() -> Case(CASES[i], sheen, place)
                    else -> RealCase(list[i].first, list[i].second, sheen, place)
                }
            }
        }
    }
}

@Composable
private fun RealCase(console: Console, url: String, sheen: SkeletonSheen, modifier: Modifier) {
    val tall = console != Console.DS && console != Console.THREE_DS
    val shape = RoundedCornerShape(6.dp)
    var shown by remember(url) { mutableStateOf(false) }
    val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(260), label = "onb-case")
    Box(
        modifier
            .size(if (tall) 64.dp else 72.dp, if (tall) 92.dp else 64.dp)
            .shadow(6.dp, shape, ambientColor = ShadowTone.ambient, spotColor = ShadowTone.spot)
            .clip(shape)
            .skeleton(sheen, shape)
    ) {
        coil3.compose.AsyncImage(
            model = coil3.request.ImageRequest.Builder(LocalContext.current).data(url).size(CASE_PX).build(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            onSuccess = { shown = true },
            modifier = Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }
        )
    }
}

/**
 * Drawn as one picture before the page's fade: under the page's per-draw alpha a window with a shadow, bars and a
 * crossfade inside came apart, each part fading through the others. The margin holds the shadow inside the layer.
 */
internal fun Modifier.fadesWhole(): Modifier =
    graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }.padding(SHADOW_ROOM)

private val SHADOW_ROOM = 10.dp
private const val SHOWN = 4
private const val CASE_PX = 256

@Composable
private fun Case(look: CaseLook, sheen: SkeletonSheen, modifier: Modifier) {
    val shape = RoundedCornerShape(7.dp)
    Box(
        modifier
            .size(look.width, look.height)
            .shadow(6.dp, shape, ambientColor = ShadowTone.ambient, spotColor = ShadowTone.spot)
            .clip(shape)
            .background(look.body)
    ) {
        Column(Modifier.fillMaxSize()) {
            if (look.band != null) Box(Modifier.fillMaxWidth().height(9.dp).background(look.band))
            Box(Modifier.weight(1f).fillMaxWidth().padding(5.dp)) {
                Box(Modifier.fillMaxSize().skeleton(sheen, RoundedCornerShape(4.dp)))
            }
        }
        if (look.spine != null) Box(Modifier.width(5.dp).fillMaxHeight().background(look.spine))
    }
}

/**
 * Android's accessibility pages walked through in a loop: the list, the downloaded apps, Emufii's switch turning on.
 * Drawn rather than recorded, so it follows the theme and the language and costs no video decoder.
 */
@Composable
internal fun AccessibilityDemo(modifier: Modifier = Modifier) {
    val moving = rememberAnimationsEnabled()
    var phase by remember { mutableIntStateOf(if (moving) 0 else 2) }
    val tap = remember { Animatable(0f) }
    val toggle = remember { Animatable(if (moving) 0f else 1f) }
    LaunchedEffect(moving) {
        if (!moving) return@LaunchedEffect
        while (true) {
            for (p in 0..2) {
                phase = p
                tap.snapTo(0f)
                toggle.snapTo(0f)
                delay(PHASE_LEAD_MS)
                tap.animateTo(1f, tween(TAP_MS, easing = FastOutSlowInEasing))
                if (p == 2) toggle.animateTo(1f, tween(TOGGLE_MS, easing = FastOutSlowInEasing))
                delay(if (p == 2) END_HOLD_MS else PHASE_HOLD_MS)
            }
        }
    }
    val dark = LocalEmufiiDarkTheme.current
    val surface = if (dark) themeColor("onboarding.showcase.surface-dark", 0xFF2B2930) else themeColor("onboarding.showcase.surface-light", 0xFFF7F2FA)
    val ink = if (dark) themeColor("onboarding.showcase.ink-dark", 0xFFE6E0E9) else themeColor("onboarding.showcase.ink-light", 0xFF1D1B20)
    val action = if (dark) themeColor("onboarding.showcase.action-dark", 0xFFD0BCFF) else themeColor("onboarding.showcase.action-light", 0xFF6750A4)
    val shape = RoundedCornerShape(16.dp)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier
                .fadesWhole()
                .fillMaxWidth()
                .height(DEMO_HEIGHT)
                .shadow(8.dp, shape, ambientColor = ShadowTone.ambient, spotColor = ShadowTone.spot)
                .clip(shape)
                .background(surface)
        ) {
            AnimatedContent(
                targetState = phase,
                transitionSpec = { fadeIn(tween(220, 60)) togetherWith fadeOut(tween(160)) },
                label = "a11y-demo",
                modifier = Modifier.fillMaxSize()
            ) { p ->
                val title = when (p) {
                    0 -> stringResource(R.string.onb_sys_accessibility)
                    1 -> stringResource(R.string.onb_sys_downloaded)
                    else -> "Emufii"
                }
                Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(title, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val label = when (p) {
                        0 -> stringResource(R.string.onb_sys_downloaded)
                        1 -> "Emufii"
                        else -> stringResource(R.string.onb_sys_use_emufii)
                    }
                    DemoRow(label, ink, action, lit = true, tap = if (p == phase) tap.value else 1f, toggle = if (p == 2) (if (p == phase) toggle.value else 1f) else null)
                    DemoBar(ink, 0.72f)
                    DemoBar(ink, 0.54f)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(R.string.onb_launch_demo1, R.string.onb_launch_demo2, R.string.onb_launch_demo3).forEachIndexed { i, label ->
                val on by animateFloatAsState(if (i == phase) 1f else 0.45f, tween(200), label = "a11y-step")
                Row(Modifier.graphicsLayer { alpha = on }, horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(16.dp).clip(CircleShape).background(accentInk().copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                        DiscDigit(i + 1, 9.5.sp, accentInk())
                    }
                    Text(stringResource(label), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun DemoRow(label: String, ink: Color, action: Color, lit: Boolean, tap: Float, toggle: Float?) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (lit) action.copy(alpha = 0.06f + 0.08f * tap) else Color.Transparent)
            .padding(horizontal = 8.dp, vertical = 7.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (toggle != null) {
                val track = androidx.compose.ui.graphics.lerp(ink.copy(alpha = 0.25f), action, toggle)
                Box(Modifier.size(width = 28.dp, height = 16.dp).clip(CircleShape).background(track)) {
                    Box(Modifier.padding(2.dp).offset(x = 12.dp * toggle).size(12.dp).clip(CircleShape).background(Color.White))
                }
            }
        }
        // The finger's press: a ring that opens and fades where the row is touched.
        if (tap in 0.01f..0.99f) Canvas(Modifier.align(Alignment.CenterEnd).padding(end = if (toggle != null) 6.dp else 26.dp).size(22.dp)) {
            val r = size.minDimension / 2f * (0.4f + 0.6f * tap)
            drawCircle(action.copy(alpha = 0.35f * (1f - tap)), r)
            drawCircle(action.copy(alpha = 0.8f * (1f - tap)), r, style = Stroke(1.6.dp.toPx()))
        }
    }
}

@Composable
private fun DemoBar(ink: Color, fraction: Float) {
    Box(Modifier.fillMaxWidth(fraction).padding(start = 8.dp).height(6.dp).clip(CircleShape).background(ink.copy(alpha = 0.14f)))
}

private val DEMO_HEIGHT = 104.dp
private const val PHASE_LEAD_MS = 650L
private const val TAP_MS = 520
private const val TOGGLE_MS = 380
private const val PHASE_HOLD_MS = 450L
private const val END_HOLD_MS = 1400L
