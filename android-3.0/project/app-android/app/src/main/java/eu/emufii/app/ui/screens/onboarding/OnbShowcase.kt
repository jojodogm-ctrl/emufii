package eu.emufii.app.ui.screens.onboarding

import android.content.Context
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.artwork.GameArtEntry
import eu.emufii.app.artwork.PhysicalMediaCatalogue
import eu.emufii.app.artwork.artworkResult
import eu.emufii.app.artwork.forEachArtwork
import eu.emufii.app.artwork.physicalArtworkRegion
import eu.emufii.app.artwork.physicalCountry
import eu.emufii.app.artwork.physicalLanguage
import eu.emufii.app.artwork.physicalReleaseCode
import eu.emufii.app.artwork.rankPhysicalLots
import eu.emufii.app.library.Console
import eu.emufii.app.library.Rom
import eu.emufii.app.library.RomsRepository
import eu.emufii.app.ui.halfRateFrame
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.screens.library.FACE_ASPECT
import eu.emufii.app.ui.screens.library.ShelfInk
import eu.emufii.app.ui.screens.library.ShelfLot
import eu.emufii.app.ui.screens.library.ShelfPrintFace
import eu.emufii.app.ui.screens.library.ShelfPrintMotion
import eu.emufii.app.ui.screens.library.shelfFrontThumbnail
import eu.emufii.app.ui.screens.library.shelfModel
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.ShadowTone
import eu.emufii.app.ui.theme.themeColor
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val SAMPLE_CASES = listOf(
    Console.GAMECUBE to "GBGE5G",
    Console.PS2 to "SCES-51719",
    Console.WII to "SOUE01",
)

internal object ShowcaseBoxes {
    data class Case(val console: Console, val name: String?, val scans: ShelfLot) {
        suspend fun front(context: Context) = artworkResult {
            shelfFrontThumbnail(context, console, listOf(scans))
        }.getOrNull()
    }

    fun select(context: Context, roms: List<Rom>): List<Case> {
        val language = physicalLanguage(context)
        val country = physicalCountry()
        fun indexed(console: Console, code: String?, entry: GameArtEntry?, game: Rom? = null): Case {
            if (entry == null) return Case(console, game?.displayName, emptyMap())
            val lots = rankPhysicalLots(
                entry.candidates, physicalReleaseCode(console, code),
                physicalArtworkRegion(console, code, game?.titleIdHex, game?.filename.orEmpty()),
                language = language, country = country, sharpHeight = if (console == Console.DS || console == Console.THREE_DS) 600 else 900,
            )
            val scans = listOf("front", "full").associateWith { slot ->
                lots.flatMap { it[slot].orEmpty() }.map { it.url }.distinct().take(if (slot == "front") 3 else 1)
            }
            return Case(console, game?.displayName, scans)
        }
        if (roms.isEmpty()) return SAMPLE_CASES.map { (console, code) ->
            indexed(console, code, PhysicalMediaCatalogue.forProduct(context, console, code))
        }
        val candidates = (roms.asSequence().distinctBy { it.console } + roms.asSequence()).distinctBy { it.uri }
        val seen = hashSetOf<String>()
        val cases = mutableListOf<Case>()
        val waiting = mutableListOf<Case>()
        for (rom in candidates) {
            val box = indexed(rom.console, rom.productCode, PhysicalMediaCatalogue.forRom(context, rom), rom)
            val url = box.scans["front"]?.firstOrNull() ?: box.scans["full"]?.firstOrNull()
            if (url == null) {
                if (waiting.size < SAMPLE_CASES.size) waiting += box
            } else if (seen.add(url)) {
                cases += box
                if (cases.size == SAMPLE_CASES.size) break
            }
        }
        return (cases + waiting).take(SAMPLE_CASES.size)
    }

    suspend fun prepare(context: Context, roms: List<Rom>) = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        select(app, roms).forEachArtwork(SAMPLE_CASES.size) { it.front(app) }
    }
}

@Composable
internal fun LibraryCases(modifier: Modifier = Modifier) {
    val app = LocalContext.current.applicationContext
    val ink = remember(app) { ShelfInk(app) }
    val cases by produceState<List<ShowcaseBoxes.Case>>(emptyList(), app) {
        value = withContext(Dispatchers.IO) {
            val roms = artworkResult { RomsRepository.get(app).cachedOrScan() }.getOrDefault(emptyList())
            PhysicalMediaCatalogue.prefetch(app, roms)
            ShowcaseBoxes.select(app, roms)
        }
    }
    val count = if (cases.isEmpty()) SAMPLE_CASES.size else cases.size
    BoxWithConstraints(modifier.fillMaxWidth().fadesWhole(), contentAlignment = Alignment.Center) {
        val slot = minOf(88.dp, maxWidth / count, maxHeight / 1.46f)
        if (slot <= 0.dp) return@BoxWithConstraints
        Row(Modifier.height(slot * 1.46f), verticalAlignment = Alignment.CenterVertically) {
            repeat(count) { index ->
                val box = cases.getOrNull(index)
                val console = box?.console ?: SAMPLE_CASES[index].first
                val side = index - (count - 1) / 2f
                key(box) {
                    val cover by produceState<ImageBitmap?>(null) {
                        if (box != null) value = withContext(Dispatchers.IO) { box.front(app)?.asImageBitmap() }
                    }
                    Box(Modifier.width(slot), contentAlignment = Alignment.Center) {
                        val span = if (side == 0f) slot else slot * 0.91f
                        ShowcaseCase(ink, console, box?.name, span, cover, Modifier.graphicsLayer {
                            rotationY = -side * 18f
                            cameraDistance = 12f * density
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun ShowcaseCase(ink: ShelfInk, console: Console, name: String?, width: Dp, cover: ImageBitmap?, modifier: Modifier) {
    val aspect = FACE_ASPECT.getValue(shelfModel(console))
    val height = minOf(width * 1.35f, width * 0.89f / aspect)
    val face = height * aspect
    val shape = RoundedCornerShape(width * 0.04f)
    val shell = when (console) {
        Console.WII, Console.THREE_DS -> themeColor("onboarding.showcase.case-3-body", 0xFFF1F1F3)
        Console.PS2 -> themeColor("onboarding.showcase.case-1-band", 0xFF2D63D8)
        else -> themeColor("onboarding.showcase.case-1-body", 0xFF1C1B22)
    }
    val insert = remember(ink, console, name) { ink.face(console, aspect, name).asImageBitmap() }
    Box(
        modifier
            .shadow(5.dp, shape, ambientColor = ShadowTone.ambient, spotColor = ShadowTone.spot)
            .clip(shape)
            .background(shell)
            .background(Brush.horizontalGradient(
                0f to Color.Black.copy(alpha = 0.38f), 0.024f to Color.White.copy(alpha = 0.36f),
                0.05f to Color.Black.copy(alpha = 0.36f), 0.08f to Color.Transparent,
                0.97f to Color.Transparent, 1f to Color.White.copy(alpha = 0.45f)
            ))
            .padding(start = width * 0.052f, top = width * 0.025f, end = width * 0.018f, bottom = width * 0.025f)
    ) {
        CasePrint(insert, cover, Modifier.size(face, height).clip(RoundedCornerShape(width * 0.014f)))
    }
}

// ShelfInk encodes the lettering in red, so the green channel alone separates the paper from the ink.
private val INSERT = ColorMatrix(floatArrayOf(
    0f, 153f / 255f, 0f, 0f, 22f,
    0f, 129f / 255f, 0f, 0f, 77f,
    0f, 108f / 255f, 0f, 0f, 67f,
    0f, 0f, 0f, 1f, 0f,
))
private val PAPER = ColorFilter.colorMatrix(INSERT)
private val PROOF = ColorFilter.colorMatrix(ColorMatrix(INSERT.values.copyOf()).apply {
    this *= ColorMatrix().apply { setToSaturation(0f) }
})

@Composable
private fun CasePrint(insert: ImageBitmap, cover: ImageBitmap?, modifier: Modifier) {
    val moving = rememberAnimationsEnabled()
    var sweep by remember { mutableFloatStateOf(0f) }
    var phase by remember(cover) { mutableFloatStateOf(if (cover != null && !moving) 1f else 0f) }
    LaunchedEffect(cover, moving) {
        if (!moving) return@LaunchedEffect
        val print = ShelfPrintFace(ShelfPrintMotion())
        print.bind(cover != null, animated = true, firstPrint = true)
        var frame = 0L
        while (print.moving(visible = true)) {
            frame = halfRateFrame(frame)
            phase = print.frame(frame)
            if (print.missing) sweep = print.motion.sweep
        }
    }
    Box(modifier.drawWithCache {
        val w = size.width
        val h = size.height
        val bounds = IntSize(w.roundToInt(), h.roundToInt())
        val step = h / 62f
        val lines = Path().apply {
            for (row in -9..9) {
                val y = step * row
                moveTo(-step, y + h * 0.03f)
                lineTo(w + step, y - h * 0.03f)
            }
        }
        val dots = Stroke(step * 0.68f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.1f, step)))
        val band = Brush.verticalGradient(
            listOf(Color.Transparent, Color(0xB343806B), Color.Transparent), -0.15f * h, 0.15f * h
        )
        onDrawBehind {
            if (phase < 0.4f) {
                drawImage(insert, dstSize = bounds, colorFilter = PAPER, filterQuality = FilterQuality.High, alpha = 1f - phase / 0.4f)
                translate(top = h * (1.4f * sweep - 0.2f)) { drawPath(lines, band, style = dots) }
            }
            if (cover != null && phase > 0f) {
                val fit = minOf(w / cover.width, h / cover.height)
                val target = IntSize((cover.width * fit).roundToInt(), (cover.height * fit).roundToInt())
                val origin = IntOffset((bounds.width - target.width) / 2, (bounds.height - target.height) / 2)
                if (phase < 1f) drawImage(cover, dstOffset = origin, dstSize = target, colorFilter = PROOF, alpha = minOf(phase / 0.4f, 1f))
                if (phase > 0.53f) drawImage(cover, dstOffset = origin, dstSize = target, alpha = (phase - 0.53f) / 0.47f)
            }
        }
    })
}

/**
 * Drawn as one picture before the page's fade: under the page's per-draw alpha a window with a shadow, bars and a
 * crossfade inside came apart, each part fading through the others. The margin holds the shadow inside the layer.
 */
internal fun Modifier.fadesWhole(): Modifier =
    graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }.padding(SHADOW_ROOM)

private val SHADOW_ROOM = 10.dp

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
