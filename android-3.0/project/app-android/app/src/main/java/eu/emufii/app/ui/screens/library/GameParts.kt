package eu.emufii.app.ui.screens.library

import eu.emufii.app.ui.theme.themeColor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import eu.emufii.app.R
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import eu.emufii.app.artwork.COVER_REQUEST_PX
import eu.emufii.app.artwork.CoverThumbs
import eu.emufii.app.artwork.CoverTone
import eu.emufii.app.artwork.FACE_FETCH_PX
import eu.emufii.app.artwork.IiDb
import eu.emufii.app.artwork.PhysicalImages
import eu.emufii.app.artwork.rememberTileArt
import eu.emufii.app.compat.CompatEntry
import eu.emufii.app.compat.CompatRating
import eu.emufii.app.compat.LocalCompatDb
import eu.emufii.app.library.Rom
import eu.emufii.app.library.compatKeys
import eu.emufii.app.library.gameScreenshots
import eu.emufii.app.library.shortLabel
import eu.emufii.app.meta.GameMeta
import eu.emufii.app.meta.GameSummary
import eu.emufii.app.meta.LocalGameMetaDb
import eu.emufii.app.ui.components.Avatar
import eu.emufii.app.ui.components.compatLabel
import eu.emufii.app.ui.components.tilePlate
import eu.emufii.app.ui.theme.Coral
import eu.emufii.app.ui.theme.ErrorDark
import eu.emufii.app.ui.theme.ErrorLight
import eu.emufii.app.ui.theme.GoodDark
import eu.emufii.app.ui.theme.GoodLight
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.Night
import eu.emufii.app.ui.theme.PillShape
import eu.emufii.app.ui.theme.WarnDark
import eu.emufii.app.ui.theme.WarnLight
import eu.emufii.app.ui.theme.WarnType
import java.util.Locale

/** What the library knows about one game, read once per composition. */
internal class GameFacts(
    val meta: GameMeta?,
    val compat: CompatEntry?,
    val locale: Locale,
    /** The game's own information, scraped or typed: it wins over the shared catalogue field by field. */
    val info: eu.emufii.app.library.GameInfo? = null,
    /** The console's first year: an older date is another release's, the original a remake or a port comes from. */
    val since: Int = 0,
) {
    val genre: String? get() = (info?.genre ?: meta?.genreFor(locale))?.replaceFirstChar { it.uppercase() }
    val released: String?
        get() {
            // What the player typed stands; a scrape or the catalogue is only believed for a date the console saw.
            val own = info?.released?.takeIf { eu.emufii.app.library.InfoField.RELEASED in info.edited || seen(it) }
            return own ?: meta?.released?.takeIf(::seen)
        }

    private fun seen(date: String): Boolean = date.take(4).toIntOrNull()?.let { it >= since } ?: true
    val year: String? get() = released?.take(4)
    val summary = info?.description?.let { GameSummary(it) } ?: meta?.summaryWithCredit(locale)
    val developer: String? get() = info?.developer
    val publisher: String? get() = info?.publisher
    val screenshots: List<String> get() = gameScreenshots(info, meta?.screenshots.orEmpty())
    val video: String? get() = info?.video
}

@Composable
internal fun rememberGameFacts(rom: Rom): GameFacts {
    val keys = rom.compatKeys()
    val revision by eu.emufii.app.library.GameInfoStore.revision.collectAsStateWithLifecycle()
    return GameFacts(
        meta = LocalGameMetaDb.current.metaFor(keys),
        compat = LocalCompatDb.current.ratingFor(keys),
        locale = LocalConfiguration.current.locales[0],
        info = remember(rom.uri, revision) { eu.emufii.app.library.GameInfoStore.get(rom) },
        since = rom.console.since,
    )
}

@Composable
internal fun rememberScreenshots(rom: Rom, primary: List<String>, limit: Int, edited: Boolean): List<String> {
    if (edited || primary.size >= limit) return primary.take(limit)
    val context = LocalContext.current
    val iiDbRevision by IiDb.keyRevision.collectAsStateWithLifecycle()
    var fallback by remember(rom.libraryKey, iiDbRevision) {
        mutableStateOf(IiDb.known(context, rom, IiDb.Slot.SCREENSHOTS))
    }
    LaunchedEffect(rom.libraryKey, iiDbRevision) {
        fallback = IiDb.media(context, rom, IiDb.Slot.SCREENSHOTS)
    }
    return (primary + fallback).distinct().take(limit)
}

/** Consoles whose launch card offers Wireless and Online: the hero's mode tabs follow it. */
internal fun Rom.hasPlayModes(): Boolean =
    console.backend == eu.emufii.app.library.Backend.PPSSPP ||
        console.backend == eu.emufii.app.library.Backend.MELONDS ||
        console.backend == eu.emufii.app.library.Backend.ARMSX2

/** `--compat-*` from the desktop's theme.css; the night lifts the two darkest so the text stays readable. */
@Composable
internal fun verdictTone(rating: CompatRating): Color {
    val dark = LocalEmufiiDarkTheme.current
    return when (rating) {
        CompatRating.PERFECT -> if (dark) GoodDark else GoodLight
        CompatRating.PARTIAL -> if (dark) WarnDark else WarnLight
        CompatRating.BROKEN -> if (dark) ErrorDark else ErrorLight
        CompatRating.UNTESTED -> if (dark) Night.inkSecondary else themeColor("library.verdict.untested-light", 0xFF6E6475)
    }
}

/**
 * Whether the game plays together through Emufii: a tick when it does, a cross when it does not, a question mark
 * while nobody has tried. Every game launches; this is only about playing it with others.
 */
@Composable
internal fun OnlinePill(
    rating: CompatRating,
    modifier: Modifier = Modifier,
    height: Dp = 26.dp,
    fontSize: TextUnit = 12.5.sp,
    plate: Boolean = true,
    ink: Color? = null,
) {
    val tone = ink ?: verdictTone(rating)
    val description = stringResource(R.string.info_emufii_online, compatLabel(rating))
    Row(
        modifier = modifier
            .clearAndSetSemantics { contentDescription = description }
            .heightIn(min = height)
            .then(
                if (plate) Modifier.clip(PillShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                    .padding(start = 11.dp, end = 5.dp, top = 3.dp, bottom = 3.dp)
                else Modifier
            ),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(R.string.emufii_online),
            fontSize = fontSize,
            fontWeight = FontWeight.ExtraBold,
            color = ink ?: MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
        // On the art the disc takes the verdict's colour and the mark stays white: white on white read as no verdict.
        val onArt = ink != null
        Box(
            Modifier.size(height - 8.dp).clip(CircleShape).background(if (onArt) verdictTone(rating) else tone.copy(alpha = 0.20f)),
            contentAlignment = Alignment.Center
        ) {
            OnlineMark(rating, if (onArt) Color.White else tone, Modifier.size(height - 14.dp))
        }
    }
}

@Composable
private fun OnlineMark(rating: CompatRating, tone: Color, modifier: Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        val u = size.minDimension / 24f
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(3.2f * u, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
        val path = androidx.compose.ui.graphics.Path().apply {
            when (rating) {
                CompatRating.PERFECT, CompatRating.PARTIAL -> {
                    moveTo(5f * u, 12.5f * u); lineTo(10f * u, 17.5f * u); lineTo(19f * u, 7f * u)
                }
                CompatRating.BROKEN -> {
                    moveTo(6.5f * u, 6.5f * u); lineTo(17.5f * u, 17.5f * u)
                    moveTo(17.5f * u, 6.5f * u); lineTo(6.5f * u, 17.5f * u)
                }
                CompatRating.UNTESTED -> {
                    moveTo(8.5f * u, 9f * u); cubicTo(8.5f * u, 4.5f * u, 15.5f * u, 4.5f * u, 15.5f * u, 9f * u)
                    cubicTo(15.5f * u, 12f * u, 12f * u, 12f * u, 12f * u, 15f * u)
                    moveTo(12f * u, 19.5f * u); lineTo(12f * u, 19.6f * u)
                }
            }
        }
        drawPath(path, tone, style = stroke)
    }
}

/** A game found in the folders since the last scan, until it is launched or a fortnight has passed. */
@Composable
internal fun rememberIsNew(rom: Rom): Boolean {
    val revision by eu.emufii.app.library.NewGames.revision.collectAsStateWithLifecycle()
    return remember(rom.uri, revision) { eu.emufii.app.library.NewGames.isNew(rom) }
}

@Composable
internal fun NewPill(modifier: Modifier = Modifier, height: Dp = 22.dp, fontSize: TextUnit = 11.5.sp, solid: Boolean = false) {
    val tone = eu.emufii.app.ui.theme.accentUi()
    Box(
        modifier
            .heightIn(min = height)
            .clip(PillShape)
            .background(if (solid) tone else tone.copy(alpha = 0.16f))
            .padding(horizontal = 9.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            stringResource(R.string.library_new),
            fontSize = fontSize,
            fontWeight = FontWeight.ExtraBold,
            color = if (solid) eu.emufii.app.ui.theme.onAccentUi() else tone,
            maxLines = 1
        )
    }
}

/**
 * The onboarding's stamp, "New" on the accent, tilted on a cover's corner. [leaving] runs from 0 to 1 as it goes:
 * a small pop first, then it lifts off, turning and shrinking as it fades, read in the draw phase only.
 */
@Composable
internal fun NewStamp(modifier: Modifier = Modifier, leaving: () -> Float = { 0f }, alpha: () -> Float = { 1f }) {
    val dark = LocalEmufiiDarkTheme.current
    val shape = RoundedCornerShape(7.dp)
    val lift = with(androidx.compose.ui.platform.LocalDensity.current) { NEW_LIFT.toPx() }
    Text(
        stringResource(R.string.library_new),
        fontSize = 10.5.sp,
        lineHeight = 12.sp,
        fontWeight = FontWeight.Black,
        letterSpacing = 0.3.sp,
        color = eu.emufii.app.ui.theme.onAccentUi(),
        maxLines = 1,
        modifier = modifier
            .graphicsLayer {
                val t = leaving()
                val pop = (t / NEW_POP_SHARE).coerceIn(0f, 1f)
                val fly = ((t - NEW_POP_SHARE) / (1f - NEW_POP_SHARE)).coerceIn(0f, 1f)
                val popEased = androidx.compose.animation.core.FastOutSlowInEasing.transform(pop)
                val flyEased = eu.emufii.app.ui.Ease.Out.transform(fly)
                val scale = 1f + 0.18f * popEased - 0.63f * flyEased
                scaleX = scale
                scaleY = scale
                rotationZ = NEW_TILT - 6f * popEased - 12f * flyEased
                translationY = -lift * flyEased
                this.alpha = alpha() * (1f - flyEased)
            }
            .shadow(if (dark) 0.dp else 3.dp, shape, ambientColor = eu.emufii.app.ui.theme.ShadowTone.ambient, spotColor = eu.emufii.app.ui.theme.ShadowTone.spot)
            .clip(shape)
            .background(eu.emufii.app.ui.theme.accentUi())
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

private const val NEW_TILT = -4f
private const val NEW_POP_SHARE = 0.28f
private val NEW_LIFT = 26.dp

/** A cover filling its box: box art cropped, pixel art and frontend media whole, a generated face while none. */
@Composable
internal fun CoverArt(rom: Rom, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(14.dp), initialsSize: TextUnit = 28.sp, contentScale: ContentScale = ContentScale.Crop) {
    val context = LocalContext.current
    val art by rememberTileArt(rom)
    val thumb = remember(rom.libraryKey, art) {
        (ShelfFaces.sleeveFor(rom.libraryKey)?.front ?: CoverThumbs.of(rom))?.asImageBitmap()
    }
    var remoteFailed by remember(rom.uri, art.remote) { mutableStateOf(false) }
    val remote = remember(context, art.remote) {
        art.remote?.let { PhysicalImages.model(context, it, COVER_REQUEST_PX, FACE_FETCH_PX) }
    }
    val model = if (remoteFailed) art.embedded else remote ?: art.embedded
    val embedded = model == art.embedded
    var loaded by remember(model) { mutableStateOf(false) }
    Box(modifier.clip(shape).background(tilePlate())) {
        if (!loaded) {
            if (thumb != null) Image(thumb, rom.displayName.takeIf { model == null }, Modifier.fillMaxSize(), contentScale = contentScale)
            else GeneratedFace(rom.artworkTitle, initialsSize)
        }
        if (model != null) {
            AsyncImage(
                model = remember(context, model) { ImageRequest.Builder(context).data(model).build() },
                onSuccess = {
                    loaded = true
                    CoverTone.learn(model, it.result.image)
                },
                onError = { if (thumb == null && !embedded) remoteFailed = true },
                contentDescription = rom.displayName,
                contentScale = if (embedded) ContentScale.Fit else contentScale,
                filterQuality = if (embedded) FilterQuality.None else FilterQuality.High,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun GeneratedFace(title: String, size: TextUnit) {
    val (c1, c2) = paletteFor(title)
    Box(
        Modifier
            .fillMaxSize()
            .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(c1, c2))),
        contentAlignment = Alignment.Center
    ) {
        Text(shortLabel(title), color = Color.White, fontSize = size, fontWeight = FontWeight.Black)
    }
}

/** The cover's own colour once Coil has read it, else the rom's accent: what the sky and the halo borrow. */
@Composable
internal fun coverTone(rom: Rom): Color? {
    val art by rememberTileArt(rom)
    return CoverTone.of(art.model) ?: rom.accentArgb?.let(::Color)
}

@Composable
internal fun warnTone(): Color = if (LocalEmufiiDarkTheme.current) themeColor("library.notice.warn-dark", 0xFFF2B84B) else WarnType

@Composable
internal fun errorTone(): Color = if (LocalEmufiiDarkTheme.current) ErrorDark else ErrorLight

/** `.friend-face`: a round avatar; a live friend wears the coral ring. */
@Composable
internal fun FriendFace(friend: LibraryFriend, size: Dp, live: Boolean = false, modifier: Modifier = Modifier) {
    val dark = LocalEmufiiDarkTheme.current
    val floor = if (dark) Night.floorLow else Color.White
    Box(
        modifier
            .size(size + if (live) 6.dp else 3.dp)
            .clip(CircleShape)
            .background(if (live) (if (dark) Coral.bright else Coral.deep) else floor)
            .padding(if (live) 3.dp else 1.5.dp)
            .clip(CircleShape)
            .background(floor)
            .padding(if (live) 1.5.dp else 0.dp),
        contentAlignment = Alignment.Center
    ) {
        Avatar(name = friend.name, imageFile = friend.avatar, size = size)
    }
}

@Composable
internal fun PlayGlyph(color: Color, size: Dp = 18.dp) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension
        val path = Path().apply {
            moveTo(s * 0.30f, s * 0.19f)
            lineTo(s * 0.86f, s * 0.50f)
            lineTo(s * 0.30f, s * 0.81f)
            close()
        }
        drawPath(path, color)
    }
}

/** A scroll moves the items, not the container the navigator measured: tell it, or the ring stays behind. */
@Composable
internal fun RingFollowsScroll(owner: eu.emufii.app.ui.nav.NavOwner, read: () -> Any) {
    androidx.compose.runtime.LaunchedEffect(owner) {
        androidx.compose.runtime.snapshotFlow(read).collect { owner.contentMoved() }
    }
}

/** "2 h 14 de jeu" and "Joué hier", or nulls for a game never timed; follows each return from an emulator. */
@Composable
internal fun rememberPlayLines(rom: Rom): Pair<String?, String?> {
    val revision by eu.emufii.app.library.PlayLog.revision.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    val shown by remember(context) { eu.emufii.app.settings.SettingsStore.get(context).showPlaytime }.collectAsStateWithLifecycle()
    val stats = remember(rom.uri, revision) { eu.emufii.app.library.PlayLog.stats(eu.emufii.app.library.PlayLog.keyOf(rom)) }
        ?.takeIf { shown }
        ?: return null to null
    val minutes = (stats.totalMs / 60_000L).toInt()
    val time = if (minutes < 60) stringResource(R.string.play_minutes, minutes.coerceAtLeast(1))
    else stringResource(R.string.play_hours, minutes / 60, minutes % 60)
    val today = java.time.LocalDate.now()
    val day = java.time.Instant.ofEpochMilli(stats.lastAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
    val days = java.time.temporal.ChronoUnit.DAYS.between(day, today).toInt()
    val last = when {
        days <= 0 -> stringResource(R.string.play_today)
        days == 1 -> stringResource(R.string.play_yesterday)
        days < 7 -> pluralStringResource(R.plurals.play_days_ago, days, days)
        else -> stringResource(
            R.string.play_on,
            day.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(LocalConfiguration.current.locales[0]))
        )
    }
    return time to last
}
