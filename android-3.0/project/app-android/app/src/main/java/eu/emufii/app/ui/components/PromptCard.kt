package eu.emufii.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import eu.emufii.app.library.Rom
import eu.emufii.app.secondscreen.SecondScreen
import eu.emufii.app.secondscreen.SecondScreenModel
import eu.emufii.app.ui.screens.library.CardCycle
import eu.emufii.app.ui.screens.library.CardLine
import eu.emufii.app.ui.screens.library.CoverArt
import eu.emufii.app.ui.screens.library.GAME_CARD_WIDTH
import eu.emufii.app.ui.screens.library.PopupFooter
import eu.emufii.app.ui.screens.library.errorTone
import eu.emufii.app.ui.screens.library.wellInk
import eu.emufii.app.ui.sky.skyTap
import eu.emufii.app.ui.theme.CardCorner
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme
import eu.emufii.app.ui.theme.PlateOled
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.onAccentUi

/** One way out of a prompt; the primary one wears the accent and takes the cursor first. */
internal class PromptChoice(
    val label: String,
    val glyph: DrawScope.(Color) -> Unit,
    val onClick: () -> Unit,
    val primary: Boolean = false,
    val enabled: Boolean = true,
    /** A value Left and Right turn, on a line of its own named [cycleLabel] above the buttons. */
    val cycle: CardCycle? = null,
    val cycleLabel: String? = null,
    /** False for a choice that is only its cycle line, with no button of its own. */
    val pill: Boolean = true,
)

/**
 * A question asked over a game: its art across the top with its cover, the title and [sub] under it, [body] when it
 * needs words, then the ways out side by side as pills.
 */
@Composable
internal fun PromptCard(
    rom: Rom,
    title: String,
    sub: String?,
    body: String?,
    choices: List<PromptChoice>,
    hints: List<Pair<String, String>>,
    onDismiss: () -> Unit,
    error: String? = null,
) {
    DisposableEffect(title, body) {
        val token = SecondScreen.putAside(SecondScreenModel.Asking(title = title, detail = body.orEmpty(), social = false))
        onDispose { SecondScreen.takeBack(token) }
    }
    SkyDialogFrame(onDismiss = onDismiss, maxWidth = GAME_CARD_WIDTH, contentPadding = PaddingValues(0.dp), spacing = 0.dp) {
        GamePoster(rom)
        Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontSize = 19.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (sub != null) Text(sub, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (body != null) Text(body, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
            choices.forEach { c ->
                val cycle = c.cycle ?: return@forEach
                CardLine(c.cycleLabel ?: c.label, c.glyph, { cycle.turn(1) }, c.enabled, plain = true, cycle = cycle)
            }
            // Side by side the labels had no room on an upright phone: there they stand one above the other.
            BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 2.dp)) {
                if (maxWidth < SIDE_BY_SIDE) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    choices.filter { it.pill }.forEach { c -> Pill(c, Modifier.fillMaxWidth()) }
                } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    choices.filter { it.pill }.forEach { c -> Pill(c, Modifier.weight(1f)) }
                }
            }
            if (error != null) Text(error, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, color = errorTone(), modifier = Modifier.padding(horizontal = 6.dp))
            PopupFooter(*hints.toTypedArray())
        }
    }
}

/** The game's wide art melting into the plate, its cover standing on the seam. */
@Composable
internal fun GamePoster(rom: Rom) {
    val plate = when {
        !LocalEmufiiDarkTheme.current -> Color.White
        LocalEmufiiOledTheme.current -> PlateOled
        else -> eu.emufii.app.ui.theme.Night.panel
    }
    val hero by eu.emufii.app.artwork.rememberHeroArt(rom)
    // On a frosted plate the art itself fades out: melted into the plate's ink, it ended on an opaque band.
    val fades = eu.emufii.app.ui.frost() != null
    val art = if (fades) Modifier.fillMaxSize()
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            drawRect(Brush.verticalGradient(0.35f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
        }
    else Modifier.fillMaxSize()
    Box(Modifier.fillMaxWidth().height(POSTER_HEIGHT).clip(RoundedCornerShape(topStart = CardCorner, topEnd = CardCorner))) {
        val model = hero
        if (model != null) AsyncImage(
            model = ImageRequest.Builder(LocalContext.current).data(model).build(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = art
        ) else CoverArt(rom, art, shape = RoundedCornerShape(0.dp))
        if (!fades) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to plate)))
        CoverArt(rom, Modifier.align(Alignment.BottomStart).padding(start = 18.dp, bottom = 4.dp).size(56.dp), shape = RoundedCornerShape(10.dp), initialsSize = 16.sp)
    }
}

@Composable
private fun Pill(c: PromptChoice, modifier: Modifier) {
    val ink = if (c.primary) onAccentUi() else MaterialTheme.colorScheme.onSurface
    Row(
        modifier
            .heightIn(min = 46.dp)
            .skyTap(CircleShape, enabled = c.enabled, preferred = c.primary, onClick = c.onClick)
            .background(if (c.primary) accentUi() else wellInk(), CircleShape)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Canvas(Modifier.size(16.dp)) { c.glyph(this, ink) }
        Text(c.label, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private val POSTER_HEIGHT = 112.dp
private val SIDE_BY_SIDE = 380.dp
