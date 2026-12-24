package eu.emufii.app.ui.screens.music

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.request.crossfade
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import eu.emufii.app.R
import eu.emufii.app.artwork.ArtworkStore
import eu.emufii.app.artwork.CoverThumbs
import eu.emufii.app.artwork.GameArt
import eu.emufii.app.artwork.artworkResult
import eu.emufii.app.artwork.rememberHeroArt
import eu.emufii.app.audio.BedTrack
import eu.emufii.app.audio.JukeboxController.Mode
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.Ease
import eu.emufii.app.ui.GlassPane
import eu.emufii.app.ui.Motion
import eu.emufii.app.ui.Soundtrack
import eu.emufii.app.ui.frost
import eu.emufii.app.ui.frostFace
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.screens.library.CoverArt
import eu.emufii.app.ui.screens.library.shelfFrontThumbnail
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.screens.settings.SettingGlyphIcon
import eu.emufii.app.ui.sky.MenuRoom
import eu.emufii.app.ui.sky.friends.touchOnly
import eu.emufii.app.ui.sky.skyTap
import eu.emufii.app.ui.theme.SurfaceNames
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.onAccentUi
import eu.emufii.app.ui.theme.themeSurface
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun MusicCover(rom: Rom, modifier: Modifier) {
    val context = LocalContext.current
    val revision by ArtworkStore.revision.collectAsStateWithLifecycle()
    key(rom.libraryKey, rom.emufiiEdition, LocalConfiguration.current.locales, revision) {
        val thumbnail = remember { CoverThumbs.of(rom)?.asImageBitmap() }
        val front by produceState<ImageBitmap?>(thumbnail) {
            value = artworkResult { shelfFrontThumbnail(context, rom)?.asImageBitmap() }.getOrNull() ?: thumbnail
        }
        val shape = RoundedCornerShape(3.dp)
        val image = front
        if (image == null) CoverArt(rom, modifier, shape, initialsSize = 12.sp, contentScale = ContentScale.Fit)
        else Image(image, rom.displayName, modifier.clip(shape), contentScale = ContentScale.Fit)
    }
}

/** The foot of the player its caption and keys take: the picture stops above it. */
private val ART_CLEAR = 154.dp
private val ART_LEAST = 96.dp

private data class PlayerCover(val game: Rom, val image: ImageBitmap?)

@Composable
private fun PlaybackCover(game: Rom, active: Boolean) {
    val context = LocalContext.current
    val revision by ArtworkStore.revision.collectAsStateWithLifecycle()
    val fallback = remember(game, revision) { PlayerCover(game, CoverThumbs.of(game)?.asImageBitmap()) }
    val cover by produceState(fallback, game.libraryKey, game.emufiiEdition, LocalConfiguration.current.locales, revision) {
        // A slow remote lookup must not leave the previous game's cover beside the new title.
        val pending = if (value.game.libraryKey != game.libraryKey) launch {
            delay(300)
            value = fallback
        } else null
        val image = artworkResult { shelfFrontThumbnail(context, game)?.asImageBitmap() }.getOrNull()
        pending?.cancel()
        value = if (image != null) PlayerCover(game, image) else fallback
    }
    val moving = active && rememberAnimationsEnabled()
    AnimatedContent(cover, modifier = Modifier.size(40.dp).clip(RoundedCornerShape(3.dp)),
        contentKey = { it.game.libraryKey },
        transitionSpec = {
            if (moving) {
                (fadeIn(tween(145)) + scaleIn(tween(160, easing = Ease.Glide), initialScale = 0.97f)) togetherWith fadeOut(tween(100, 60))
            } else EnterTransition.None togetherWith ExitTransition.None
        }, label = "playback-cover") { frame ->
        if (frame.image != null) Image(frame.image, frame.game.displayName, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        else CoverArt(frame.game, Modifier.fillMaxSize(), RoundedCornerShape(3.dp), initialsSize = 12.sp, contentScale = ContentScale.Fit)
    }
}

@Composable
internal fun CompactMusicPlayer(track: BedTrack?, playback: State<Soundtrack.NowPlaying?>, game: Rom?,
    active: Boolean, canStart: Boolean, toggle: () -> Unit, controls: PlayerControls) {
    val ink = MaterialTheme.colorScheme.onSurface
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.fillMaxWidth().height(1.dp).background(ink.copy(alpha = .16f)))
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (game != null) PlaybackCover(game, active)
            else SettingGlyphIcon(SettingGlyph.Music, accentUi(), size = 30.dp)
            PlayerCaption(track, game, false, ink, Modifier.weight(1f))
            if (controls.state.mode != Mode.Manual) Text(controls.state.mode.label(), color = accentUi(), fontSize = 12.sp)
        }
        PlaybackLine(playback, active, ink, accentUi(), compact = true)
        Transport(playback, track != null, active, canStart, toggle, large = false, ink, controls)
    }
}

@Composable
private fun PlayerCaption(track: BedTrack?, game: Rom?, large: Boolean, ink: Color, modifier: Modifier = Modifier) {
    val caption = track to game
    MusicSwap(caption, track?.key ?: game?.libraryKey.orEmpty(), modifier, album = true, stagger = true) { (song, face), _ ->
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Box(Modifier.musicStep()) { SongTitle(song, face, large, ink) }
            Box(Modifier.musicStep(14)) { TrackOrigin(song, face, ink.copy(alpha = .82f)) }
        }
    }
}

@Composable
internal fun BannerPlayer(track: BedTrack?, playback: State<Soundtrack.NowPlaying?>, game: Rom?,
    active: Boolean, canStart: Boolean, toggle: () -> Unit, controls: PlayerControls, alone: Boolean = false, opacity: () -> Float) {
    val state = controls.state
    val ink = MaterialTheme.colorScheme.onSurface
    BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer { alpha = opacity() }.then(touchOnly {})) {
        if (alone) PlayerRoom()
        PlayerArtwork(game, active, Modifier.fillMaxWidth().height((maxHeight - ART_CLEAR).coerceAtLeast(ART_LEAST)))
        val roomy = maxHeight >= 320.dp
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = if (maxWidth < 350.dp) 10.dp else 22.dp, vertical = if (roomy) 20.dp else 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                if (track != null) PlayingMark(accentUi(), playback, active)
                val title = when {
                    state.mode != Mode.Manual -> stringResource(R.string.music_mix_active, state.mode.label())
                    track == null -> stringResource(R.string.music_ready)
                    else -> stringResource(R.string.music_now_playing)
                }
                Text(title, color = accentUi(), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(4.dp))
            PlayerCaption(track, game, roomy, ink)
            Spacer(Modifier.height(6.dp))
            PlaybackLine(playback, active, ink, accentUi())
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Transport(playback, track != null, active, canStart, toggle, large = true, ink, controls)
            }
        }
    }
}

/** The player with the panel to itself: a menu's glass over the home's picture, the page under it not being drawn. */
@Composable
private fun PlayerRoom() {
    val room = rememberLayerBackdrop()
    MenuRoom(SurfaceNames.PANEL, room) {
        Box(it.fillMaxSize().background(MaterialTheme.colorScheme.background).themeSurface(SurfaceNames.PANEL, RectangleShape))
    }
    GlassPane(room) {
        frost(SurfaceNames.PANEL)?.let { Box(Modifier.fillMaxSize().frostFace(it.still(), RectangleShape, rim = false)) }
    }
}

private data class PlayerArt(val painter: Painter?, val tint: Color)

/** The game's picture, gone into the glass before the caption is reached. */
@Composable
private fun PlayerArtwork(game: Rom?, active: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val resolved = remember(game?.libraryKey) { mutableStateOf(false) }
    val model by rememberHeroArt(game, fallbackToCover = false) { resolved.value = true }
    val tint = game?.accentArgb?.let(::Color) ?: Color.Transparent
    val image = model?.let { art -> key(art) {
        val request = remember(context, art) { GameArt.heroRequest(context, art).newBuilder().crossfade(false).build() }
        rememberAsyncImagePainter(request, contentScale = ContentScale.Crop).state.collectAsStateWithLifecycle().value
    } }
    var shown by remember { mutableStateOf(PlayerArt(null, tint)) }
    if (active) {
        val ready = when {
            game == null -> PlayerArt(null, tint)
            image is AsyncImagePainter.State.Success -> PlayerArt(image.painter, tint)
            image is AsyncImagePainter.State.Error || model == null && resolved.value -> PlayerArt(null, tint)
            else -> null
        }
        if (ready != null && ready != shown) SideEffect { shown = ready }
    }
    val moving = rememberAnimationsEnabled()
    AnimatedContent(shown, modifier.melting(), transitionSpec = {
        if (moving) fadeIn(tween(240, easing = Ease.Settle)) togetherWith fadeOut(tween(240, easing = Ease.Settle))
        else EnterTransition.None togetherWith ExitTransition.None
    }, label = "music-banner") { frame ->
        if (frame.painter != null) Image(frame.painter, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Spacer(Modifier.fillMaxSize().background(frame.tint.copy(alpha = frame.tint.alpha * .34f)))
    }
}

private fun Modifier.melting(): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
    val foot = Brush.verticalGradient(.48f to Color.Black, .70f to Color.Black.copy(alpha = .62f), .86f to Color.Black.copy(alpha = .20f), 1f to Color.Transparent)
    onDrawWithContent {
        drawContent()
        drawRect(foot, blendMode = BlendMode.DstIn)
    }
}

@Composable
private fun SongTitle(track: BedTrack?, game: Rom?, large: Boolean, ink: Color) {
    val name = track?.title?.takeIf(String::isNotBlank) ?: game?.displayName ?: stringResource(R.string.music_nothing)
    Text(name, color = ink, fontSize = if (large) 26.sp else 15.sp, lineHeight = if (large) 28.sp else 17.sp,
        fontWeight = FontWeight.ExtraBold, maxLines = if (large) 2 else 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun TrackOrigin(track: BedTrack?, game: Rom?, ink: Color) {
    if (track == null) return
    val name = game?.displayName ?: track.gameTitle
    val origin = listOfNotNull(name.takeIf { track.title.isNotBlank() && it.isNotBlank() }, game?.console?.label).joinToString(" · ")
    if (origin.isNotBlank()) Text(origin, color = ink, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun PlaybackLine(now: State<Soundtrack.NowPlaying?>, active: Boolean, ink: Color, accent: Color, compact: Boolean = false) {
    val session = remember(now, active) { derivedStateOf { if (active) now.value?.seekableSession else null } }.value
    val length by remember(now) { derivedStateOf { now.value?.lengthMs ?: 0L } }
    var drag by remember(session) { mutableStateOf<Float?>(null) }
    var request by remember(session) { mutableStateOf<Soundtrack.Seek?>(null) }
    val position = remember(now, session) { derivedStateOf {
        val playback = now.value ?: return@derivedStateOf 0L
        drag?.let { (it * playback.lengthMs.toDouble()).roundToLong() }
            ?: request?.takeIf { it.revision > playback.seekRevision }?.positionMs
            ?: playback.positionMs.coerceIn(0, playback.lengthMs)
    } }
    val elapsed by remember(position) { derivedStateOf { position.value / 1000 } }
    val pressed by remember(session) { derivedStateOf { drag != null } }
    val radius by animateDpAsState(if (pressed) 5.5.dp else 3.5.dp, Motion.tween(125, easing = Ease.Settle), label = "seek-thumb")
    val inset = 6.dp
    fun fraction() = (position.value.toFloat() / length.coerceAtLeast(1)).coerceIn(0f, 1f)
    fun commit(target: Float): Boolean {
        val playback = now.value ?: return false
        if (session == null || playback.seekableSession != session || !target.isFinite()) return false
        request = Soundtrack.seek(session, (playback.lengthMs * target.coerceIn(0f, 1f).toDouble()).roundToLong())
        return true
    }

    val touch = if (session == null) Modifier else Modifier.pointerInput(now, session) {
        val pad = inset.toPx()
        fun at(x: Float) = ((x - pad) / (size.width - 2 * pad).coerceAtLeast(1f)).coerceIn(0f, 1f)
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            drag = at(down.position.x)
            try {
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (change.isConsumed) break
                    val target = at(change.position.x)
                    change.consume()
                    if (!change.pressed) {
                        commit(target)
                        break
                    }
                    drag = target
                }
            } finally {
                drag = null
            }
        }
    }
    Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).then(touch).semantics(mergeDescendants = true) {
        progressBarRangeInfo = ProgressBarRangeInfo(fraction(), 0f..1f)
        if (session != null) setProgress { commit(it) } else disabled()
    }.padding(bottom = if (compact) 8.dp else 0.dp), verticalArrangement = Arrangement.Center) {
        Canvas(Modifier.fillMaxWidth().height(14.dp).padding(horizontal = inset)) {
            val y = size.height / 2
            val end = Offset(size.width * fraction(), y)
            val stroke = 3.dp.toPx()
            drawLine(ink.copy(alpha = 0.25f), Offset(0f, y), Offset(size.width, y), stroke, StrokeCap.Round)
            if (size.width > 0 && end.x > 0) drawLine(accent, Offset(0f, y), end, stroke, StrokeCap.Round)
            if (length > 0) drawCircle(accent, radius.toPx(), end)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(duration(elapsed.toDouble()), color = ink, fontSize = 11.sp, lineHeight = 13.sp)
            Text(duration((length / 1000).toDouble()), color = ink.copy(alpha = 0.74f), fontSize = 11.sp, lineHeight = 13.sp)
        }
    }
}

@Composable
private fun Transport(playback: State<Soundtrack.NowPlaying?>, playing: Boolean, active: Boolean, canStart: Boolean, toggle: () -> Unit, large: Boolean, ink: Color, controls: PlayerControls) {
    val paused by remember(playback) { derivedStateOf { playback.value?.paused ?: true } }
    val shuffle = controls.state.mode != Mode.Manual
    val label = stringResource(if (shuffle) R.string.music_shuffle_off else R.string.music_shuffle)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (large) 4.dp else 2.dp)) {
        MusicButton(MusicGlyph.Shuffle, label, controls.canShuffle, controls.mix, ink, active, shuffle)
        MusicButton(MusicGlyph.Previous, stringResource(R.string.music_previous), playing, { Soundtrack.skip(-1) }, ink, active = active)
        PlaybackButton(paused, playing || canStart, active, large, toggle)
        MusicButton(MusicGlyph.Next, stringResource(R.string.music_next), playing, { Soundtrack.skip(1) }, ink, active = active)
        MusicButton(MusicGlyph.Queue, stringResource(R.string.music_up_next), true, controls.openQueue, ink, active,
            controls.queueOpen, controls.state.manual.size)
    }
}

@Composable
private fun PlaybackButton(paused: Boolean, enabled: Boolean, active: Boolean, large: Boolean, toggle: () -> Unit) {
    val label = stringResource(if (paused) R.string.music_play else R.string.music_pause)
    val fill = accentUi()
    val ink = onAccentUi()
    val pause by animateFloatAsState(if (paused) 0f else 1f, Motion.tween(165, easing = Ease.Settle), label = "play-pause")
    val glyph = remember { Path() }
    Box(Modifier.size(if (large) 58.dp else 48.dp)
        .semantics { contentDescription = label }
        .skyTap(CircleShape, enabled && active, ringWidth = 3.dp, ringMax = 4.dp, name = label, onClick = toggle),
        contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(if (large) 54.dp else 42.dp).graphicsLayer { alpha = if (enabled) 1f else 0.5f }) {
            val r = size.minDimension / 2f
            drawCircle(fill)
            drawCircle(Color.Black.copy(alpha = 0.15f))
            drawCircle(fill, r * 0.965f, center.copy(y = r * 0.965f))
            drawCircle(Color.White.copy(alpha = 0.22f), r * 0.92f, center.copy(y = r * 0.965f), style = Stroke(1.dp.toPx()))
            val t = pause
            val y = r * 0.965f
            fun half(left: Float, right: Float, start: Float, end: Float) {
                glyph.moveTo(r * left, y - r * start)
                glyph.lineTo(r * right, y - r * end)
                glyph.lineTo(r * right, y + r * end)
                glyph.lineTo(r * left, y + r * start)
                glyph.close()
            }
            glyph.rewind()
            half(0.78f - 0.04f * t, 1.04f - 0.17f * t, 0.34f, 0.18f + 0.16f * t)
            half(1.04f + 0.09f * t, 1.34f - 0.08f * t, 0.18f + 0.16f * t, 0.34f * t)
            drawPath(glyph, ink)
            drawPath(glyph, ink, style = Stroke(r * 0.105f, join = StrokeJoin.Round))
        }
    }
}

internal enum class MusicGlyph { Previous, Next, Back, Shuffle, Queue }

@Composable
internal fun MusicButton(glyph: MusicGlyph, label: String, enabled: Boolean, onClick: () -> Unit,
    ink: Color = MaterialTheme.colorScheme.onSurface, active: Boolean = true, selected: Boolean = false, count: Int = 0) {
    val accent = accentUi()
    val color by animateColorAsState(if (selected) accent else ink.copy(alpha = if (enabled) 1f else .44f),
        Motion.tween(160, easing = Ease.Settle), label = "music-button")
    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize()
            .background(if (selected) accent.copy(alpha = .17f) else Color.Transparent, CircleShape)
            .semantics {
                contentDescription = if (count > 0) "$label · $count" else label
                if (glyph == MusicGlyph.Shuffle || glyph == MusicGlyph.Queue) toggleableState = ToggleableState(selected)
            }
            .skyTap(CircleShape, enabled && active, ringWidth = 3.dp, ringMax = 4.dp, name = label, onClick = onClick))
        Canvas(Modifier.size(19.dp)) {
            val s = size.minDimension
            fun bar(x: Float) = drawLine(color, Offset(s*x, s*.20f), Offset(s*x, s*.80f), s*.14f, StrokeCap.Round)
            when (glyph) {
                MusicGlyph.Next, MusicGlyph.Previous -> scale(if (glyph == MusicGlyph.Previous) -1f else 1f, 1f) {
                    bar(.84f)
                    drawPath(Path().apply { moveTo(s*.16f, s*.18f); lineTo(s*.66f, s*.50f); lineTo(s*.16f, s*.82f); close() }, color)
                }
                MusicGlyph.Back -> drawPath(Path().apply { moveTo(s*.65f, s*.18f); lineTo(s*.32f, s*.5f); lineTo(s*.65f, s*.82f) },
                    color, style = Stroke(s*.11f, cap = StrokeCap.Round))
                MusicGlyph.Shuffle -> drawShuffle(color)
                MusicGlyph.Queue -> for (i in 0..2) {
                    val y = s * (.22f + i * .28f)
                    drawCircle(color, s * .065f, Offset(.10f * s, y))
                    drawLine(color, Offset(.32f * s, y), Offset(.93f * s, y), s * .1f, StrokeCap.Round)
                }
            }
        }
        if (count > 0) Text(if (count > 99) "99+" else count.toString(),
            Modifier.align(Alignment.TopEnd).padding(end = 1.dp).background(accent, CircleShape)
            .padding(horizontal = 4.dp), color = onAccentUi(), fontSize = 10.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold)
    }
}

internal fun DrawScope.drawShuffle(ink: Color) {
    val s = size.minDimension
    fun line(x: Float, y: Float, toX: Float, toY: Float) =
        drawLine(ink, Offset(s*x, s*y), Offset(s*toX, s*toY), s*.095f, StrokeCap.Round)
    for (y in listOf(.25f, .75f)) {
        val other = 1f - y
        line(.08f, y, .29f, y)
        line(.29f, y, .65f, other)
        line(.65f, other, .9f, other)
        line(.79f, other - .11f, .9f, other)
        line(.79f, other + .11f, .9f, other)
    }
}

@Composable
internal fun PlayingMark(ink: Color, playback: State<Soundtrack.NowPlaying?>, active: Boolean) {
    val motion = if (active && rememberAnimationsEnabled()) {
        val playing by remember(playback) { derivedStateOf { playback.value?.isPlaying == true } }
        animateFloatAsState(if (playing) 1f else 0f, tween(140, easing = Ease.Settle), label = "playing-bars")
    } else null
    Canvas(Modifier.size(16.dp)) {
        val s = size.minDimension
        fun bar(x: Float, h: Float) = drawLine(ink, Offset(x*s, (.5f-h)*s), Offset(x*s, (.5f+h)*s), s*.14f, StrokeCap.Round)
        val amount = motion?.value ?: 0f
        val phase = if (amount > 0f) (playback.value?.positionMs ?: 0L) * (2 * PI / 1000) else 0.0
        bar(.23f, .14f + amount * .095f * (1f - cos(phase * 1.15).toFloat()))
        bar(.50f, .36f - amount * .105f * (1f - cos(phase * 0.86).toFloat()))
        bar(.77f, .22f + amount * .095f * sin(phase * 1.32).toFloat())
    }
}
