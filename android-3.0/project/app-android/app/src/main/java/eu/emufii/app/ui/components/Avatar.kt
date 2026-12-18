package eu.emufii.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.profile.ProfileFrames
import eu.emufii.app.profile.ProfileSync
import eu.emufii.app.profile.ServerProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import eu.emufii.app.profile.avatarPaletteFor
import eu.emufii.app.profile.initialsFor
import eu.emufii.app.ui.theme.Coral
import eu.emufii.app.ui.theme.GlyphInk
import eu.emufii.app.ui.theme.Teal
import eu.emufii.app.ui.theme.Violet
import eu.emufii.app.ui.theme.VioletDark
import java.io.File

@Composable
fun Avatar(
    name: String,
    modifier: Modifier = Modifier,
    imageFile: File? = null,
    size: Dp = 40.dp,
    ring: Color? = null,
    shape: androidx.compose.ui.graphics.Shape = CircleShape,
    animate: Boolean = true
) {
    val context = LocalContext.current
    val (c1, c2) = AVATAR_PALETTE[avatarPaletteFor(name, AVATAR_PALETTE.size)]

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(Brush.linearGradient(listOf(c1, c2)))
            .then(
                if (ring != null) Modifier.border(BorderStroke(2.dp, ring), shape)
                else Modifier
            ),
        contentAlignment = Alignment.Center
    ) {
        if (imageFile != null) {
            AsyncImage(
                // Cache key on path and mtime: the path is reused, and friends fetched in one second share an mtime.
                model = ImageRequest.Builder(context)
                    .data(imageFile)
                    .memoryCacheKey("avatar-${imageFile.path}-${imageFile.lastModified()}" + if (animate) "" else "-still")
                    .diskCacheKey("avatar-${imageFile.path}-${imageFile.lastModified()}")
                    .apply { if (!animate) decoderFactory(coil3.decode.BitmapFactoryDecoder.Factory()) }
                    .build(),
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(shape)
            )
        } else {
            val onFace =
                if (c1 == Coral.bright || c1 == Teal.bright) GlyphInk
                else Color.White
            androidx.compose.material3.Text(
                text = initialsFor(name),
                color = onFace,
                fontWeight = FontWeight.Black,
                fontSize = (size.value * 0.36f).sp
            )
        }
    }
}

/**
 * A player's picture inside their frame, the frame scaled so its circle is the picture and drawn past this node's
 * bounds. Still unless [animate]: a GIF plays only where the face is large.
 */
@Composable
fun FramedAvatar(
    name: String,
    imageFile: File?,
    size: Dp,
    frame: String?,
    modifier: Modifier = Modifier,
    animate: Boolean = false,
    ring: Color? = null
) {
    Box(modifier.size(size).avatarFrame(frame, size)) {
        Avatar(name = name, imageFile = imageFile, size = size, ring = ring, animate = animate)
    }
}

/** [frame] drawn over this node, centred, for a picture [avatar] wide: put it before any clip in the chain. */
@Composable
fun Modifier.avatarFrame(frame: String?, avatar: Dp): Modifier {
    val context = LocalContext.current
    val entry = remember(frame) { ProfileFrames.entry(context, frame) } ?: return this
    val side = avatar / entry.avatarFraction
    val px = with(LocalDensity.current) { side.roundToPx() }
    val ready = ProfileFrames.cached(entry.id, px)
    // produceState keeps its value across new keys: the old frame stays drawn until the new one is decoded, then gives way.
    val loaded by produceState(ready, entry.id, px) {
        value = ready ?: withContext(Dispatchers.IO) { ProfileFrames.load(context, entry.id, px) }
    }
    val bitmap = ready ?: loaded
    val image = remember(bitmap) { bitmap?.asImageBitmap() } ?: return this
    return this.drawWithContent {
        drawContent()
        val s = side.toPx().roundToInt()
        drawImage(
            image,
            dstOffset = IntOffset(((size.width - s) / 2f).roundToInt(), ((size.height - s) / 2f).roundToInt()),
            dstSize = IntSize(s, s),
            filterQuality = FilterQuality.Medium
        )
    }
}

/** The player's own frame, as the coordinator last said. */
@Composable
fun ownFrame(): String? {
    val context = LocalContext.current
    val server by remember { ProfileSync.get(context) }.server.collectAsStateWithLifecycle()
    return (server as? ServerProfile.Known)?.me?.frame
}

/** A friend's frame by friend code; null for anyone else. */
@Composable
fun friendFrame(code: String?): String? {
    if (code == null) return null
    val context = LocalContext.current
    val frames by remember { ProfileSync.get(context) }.friendFrames.collectAsStateWithLifecycle()
    return frames[code]
}

/** The two tones an avatar without a photo is drawn in, for marks that stand for a player at a smaller size. */
fun avatarTones(name: String): Pair<Color, Color> = AVATAR_PALETTE[avatarPaletteFor(name, AVATAR_PALETTE.size)]

private val AVATAR_PALETTE: List<Pair<Color, Color>> get() = listOf(
    Coral.bright to Teal.bright,
    Coral.bright to Violet,
    Teal.bright to Violet,
    Coral.deep to Coral.bright,
    Teal.deep to Teal.bright,
    Violet to Coral.deep,
    VioletDark to Teal.bright,
    Coral.ink to Coral.bright
)
