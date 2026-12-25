package eu.emufii.app.ui.screens.library

import android.content.Context
import android.util.LruCache

import eu.emufii.app.ui.theme.themeColor

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import eu.emufii.app.R
import eu.emufii.app.artwork.GameJingles
import eu.emufii.app.compat.CompatRating
import eu.emufii.app.compat.LocalCompatDb
import eu.emufii.app.ds.DsCatalog
import eu.emufii.app.ds.DsGameIdentity
import eu.emufii.app.library.Console
import eu.emufii.app.library.GameOverrides
import eu.emufii.app.ui.screens.settings.GameVideoQualityFace
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.screens.settings.drawSettingGlyph
import eu.emufii.app.ui.screens.settings.hasIntegratedVideo
import eu.emufii.app.library.Rom
import eu.emufii.app.library.compatKeys
import eu.emufii.app.ps2.Ps2NetworkProfile
import eu.emufii.app.ps2.Ps2Revival
import eu.emufii.app.psp.PpssppConfigStore
import eu.emufii.app.psp.PpssppIni
import eu.emufii.app.psp.PspServerPick
import eu.emufii.app.psp.PspServers
import eu.emufii.app.settings.Atmosphere
import eu.emufii.app.settings.EmufiiOnline
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.screens.awaitShelfIdle
import eu.emufii.app.ui.components.SummaryCreditLine
import eu.emufii.app.ui.components.compatLabel
import eu.emufii.app.ui.components.drawFolderGlyph
import eu.emufii.app.ui.components.drawJoinGlyph
import eu.emufii.app.ui.components.drawPencilGlyph
import eu.emufii.app.ui.components.drawSortGlyph
import eu.emufii.app.ui.components.drawBoxGlyph
import eu.emufii.app.ui.components.drawCardGlyph
import eu.emufii.app.ui.components.drawDiscGlyph
import eu.emufii.app.ui.components.rememberDsEditionPicked
import eu.emufii.app.ui.nav.LocalNavHold
import eu.emufii.app.ui.nav.LocalNavRingClip
import eu.emufii.app.ui.nav.Nav
import eu.emufii.app.ui.nav.windowRect
import eu.emufii.app.ui.components.scrollFade
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import eu.emufii.app.ui.nav.NavLanding
import eu.emufii.app.ui.nav.NavAxis
import eu.emufii.app.ui.nav.NavGroup
import eu.emufii.app.ui.nav.NavLayer
import eu.emufii.app.ui.nav.NavShortcut
import eu.emufii.app.ui.nav.NavKey
import eu.emufii.app.ui.nav.navTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import eu.emufii.app.ui.sky.friends.Glyphs
import eu.emufii.app.ui.sky.skyTap
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.onAccentUi
import eu.emufii.app.library.LibrarySort
import kotlin.math.roundToInt

/** The two faces of the game card; Edit takes the same plate. */
internal enum class CardPage { Main, Edit, Video, Info, Name, ImageSearch, Achievements }

internal class GameCardActions(
    val play: () -> Unit,
    val host: (private: Boolean) -> Unit,
    val meet: () -> Unit,
    val hostNsmbBeta: () -> Unit,
    val join: () -> Unit,
    val online: () -> Unit,
    val studio: StudioTabs,
    val box: (() -> Unit)?,
    val move: (() -> Unit)?,
    val leave: (() -> Unit)?,
    val reveal: (() -> Unit)?,
    val name: NameEntry,
    val saveName: () -> Unit,
    val hide: () -> Unit,
    val page: (CardPage) -> Unit,
    /** Another of the game's dumps becomes the one Play launches. */
    val version: (Rom) -> Unit = {},
)

/**
 * Everything about one game, as the Y card: play, play together, the game's own settings. A face that changes keeps
 * the plate and resizes it; the ring waits until the new face has settled.
 */
@Composable
internal fun ColumnScope.GameCardFaces(
    rom: Rom,
    page: CardPage,
    enabled: Boolean,
    actions: GameCardActions,
    multiplayer: GameCardMultiplayer?,
) {
    val rating = multiplayer?.let {
        emufiiOnlineRating(rom, LocalCompatDb.current.ratingFor(rom.compatKeys()), it.enabled, it.ds)
    }
    var cameFrom by remember(rom) { mutableStateOf(CardPage.Main) }
    LaunchedEffect(page) { if (page != CardPage.Main) cameFrom = page }
    // On one screen the card is the top layer and takes the keyboard's shortcuts itself; on two, the library does.
    val naming = enabled && (page == CardPage.Name || page == CardPage.ImageSearch)
    val searched = {
        actions.studio.searched(actions.name.text)
        actions.page(CardPage.Edit)
    }
    NavShortcut(NavKey.Y, enabled = naming, priority = 2) { actions.name.shift = !actions.name.shift }
    NavShortcut(NavKey.X, enabled = naming, priority = 2) { actions.page(CardPage.Edit) }
    NavShortcut(NavKey.Start, enabled = naming, priority = 2) { if (page == CardPage.ImageSearch) searched() else actions.saveName() }
    eu.emufii.app.ui.nav.NavBumpers(enabled = enabled && page == CardPage.Edit) { actions.studio.turn(it) }
    LibraryCardFaces(page, enabled) { face, live ->
        when (face) {
            CardPage.Main -> MainFace(rom, live, actions, cameFrom, multiplayer, rating)
            CardPage.Edit -> EditStudio(
                rom, live, actions.studio,
                onSearch = {
                    actions.name.start(actions.studio.term.orEmpty())
                    actions.page(CardPage.ImageSearch)
                },
                game = { EditGame(rom, it, actions) },
            )
            CardPage.Video -> GameVideoQualityFace(rom, live) { actions.page(CardPage.Edit) }
            CardPage.Info -> InfoFace(rom, rating, live, actions.reveal)
            CardPage.Name -> NameFace(actions.name, live, actions.saveName)
            CardPage.ImageSearch -> NameFace(
                actions.name, live, searched,
                title = stringResource(R.string.studio_search_title),
                hint = stringResource(R.string.studio_search_hint),
            )
            CardPage.Achievements -> AchievementsFace(rom, live, dual = eu.emufii.app.ui.nav.LocalNavLayer.current?.panelOf != null)
        }
    }
}

@Composable
internal fun <T> LibraryCardFaces(page: T, enabled: Boolean, content: @Composable ColumnScope.(T, Boolean) -> Unit) {
    val parent = LocalNavHold.current
    if (enabled) NavLanding(page)
    LaunchedEffect(enabled) { if (enabled) Nav.landOnPage() }
    val moving = eu.emufii.app.ui.rememberAnimationsEnabled()
    AnimatedContent(
        targetState = page,
        transitionSpec = {
            if (moving) {
                (fadeIn(tween(FACE_IN_MS, delayMillis = FACE_OVERLAP_MS)) togetherWith fadeOut(tween(FACE_OUT_MS)))
                    .using(SizeTransform(clip = false) { _, _ -> tween(FACE_SIZE_MS, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)) })
            } else {
                (androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None).using(null)
            }
        },
        contentAlignment = Alignment.BottomCenter,
        label = "library-card-face",
    ) { face ->
        val swap = transition
        val leaving = rememberUpdatedState(face != page)
        val hold = remember(parent) { derivedStateOf { parent?.value == true || swap.isRunning || leaving.value } }
        CompositionLocalProvider(LocalNavHold provides hold) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                content(face, enabled && face == page)
            }
        }
    }
}

/** What playing together needs for this game, and what stops it: one notice for the group, a line for online. */
private class Together(
    val notice: String?,
    val hint: String?,
    val link: String?,
    val usable: Boolean,
    val online: Boolean,
    val onlineUsable: Boolean,
    val onlineWhy: String?,
    val servers: Boolean,
    val builtInDs: Boolean = false,
)

internal class GameCardMultiplayer(
    val enabled: Boolean,
    val ds: DsCards? = null,
    val emulatorReady: Boolean = true,
)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@Composable
internal fun rememberGameCardMultiplayer(rom: Rom?, requested: Boolean): GameCardMultiplayer? {
    val online by EmufiiOnline.enabled.collectAsStateWithLifecycle()
    val standard = remember(online) { GameCardMultiplayer(online) }
    val context = LocalContext.current.applicationContext
    val dsMenus = remember(context) { LruCache<List<Triple<String, Long, Long>>, GameCardMultiplayer>(32) }
    if (!online || rom == null) return standard

    if (rom.console == Console.PSP || rom.console == Console.PS2) {
        val listed = LocalCompatDb.current.ratingFor(rom.compatKeys())
        if (emufiiOnlineRating(rom.console, listed, hasDsProfile = false) == CompatRating.BROKEN) return standard
        val demand = rememberUpdatedState(requested)
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        return key(context, rom.console) {
            produceState<GameCardMultiplayer?>(null, lifecycle) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    try {
                        snapshotFlow { demand.value }.mapLatest { opening ->
                            if (!opening) lifecycle.awaitShelfIdle()
                        }.first()
                        val ready = withContext(Dispatchers.IO) {
                            runCatching {
                                if (rom.console == Console.PSP) PpssppConfigStore(context).isReady()
                                else Ps2NetworkProfile.isReady(context)
                            }.getOrDefault(false)
                        }
                        value = GameCardMultiplayer(online, emulatorReady = ready)
                        awaitCancellation()
                    } finally {
                        value = null
                    }
                }
            }.value
        }
    }
    if (rom.console != Console.DS || !DsCatalog.enabled) return standard
    val dumps = remember(rom) { rom.dumps.map { Triple(it.libraryKey, it.size, it.addedAt) } }
    return key(context, dumps) {
        dsMenus.get(dumps) ?: produceState<GameCardMultiplayer?>(null) {
            val result = withContext(Dispatchers.IO) { GameCardMultiplayer(online, ds = DsCards.read(context, rom)) }
            if (result.ds?.identities?.values?.all { it != null } == true) dsMenus.put(dumps, result)
            value = result
        }.value
    }
}

@Composable
private fun rememberTogether(rom: Rom, ds: DsGameIdentity?, emulatorReady: Boolean): Together? {
    if (rom.console.usesGameLink && !LocalCompatDb.current.isMultiplayerCartridge(rom.console, rom.productCode)) return null
    if (!rom.ownName && eu.emufii.app.ds.DsEdition.playable(rom) != null) return Together(null, null, null, usable = true, online = false,
        onlineUsable = false, onlineWhy = null, servers = false)
    val hleOnly = eu.emufii.app.ds.DsEdition.hleOnly(rom)
    val hleSupported = eu.emufii.dshle.DsHleRuntime.supported
    // GOLD needs its runtime; SILVER (no profile, registry open) needs the N-emulator engine.
    val checkHle = eu.emufii.app.ds.DsCatalog.enabled &&
        (hleSupported || (!hleOnly && eu.emufii.dsnemul.DsNemulRuntime.supported)) &&
        rom.console == Console.DS && !eu.emufii.app.ds.DsEdition.reservesHle(rom)
    val hle = checkHle && ds?.let { identity ->
        if (identity.profile != null) identity.profile.availableForLaunch && hleSupported
        else !hleOnly && identity.allowedPlayers.isNotEmpty() && eu.emufii.dsnemul.DsNemulRuntime.supported
    } == true
    val dsEncrypted = checkHle && ds?.encryptedSecureArea == true && ds.profile == null
    if (hleOnly) {
        val notice = when {
            hle -> null
            !eu.emufii.app.ds.DsCatalog.enabled || !hleSupported -> stringResource(R.string.ds_hle_incompatible)
            else -> stringResource(R.string.ds_hle_stock_cartridge_required)
        }
        return Together(notice, null, null, usable = hle, online = false,
            onlineUsable = false, onlineWhy = null, servers = false, builtInDs = hle)
    }
    val listed = LocalCompatDb.current.ratingFor(rom.compatKeys())
    val wireless = listed?.let { it.wireless ?: it.rating }
    val modes = rom.hasPlayModes()
    val ps2Served = Ps2Revival.picks(listed?.servers.orEmpty()).isNotEmpty()
    val onlineVerdict = when (rom.console) {
        Console.DS -> listed?.let { it.online ?: it.rating }
        Console.PS2 -> if (ps2Served) listed?.online else CompatRating.BROKEN
        else -> wireless
    }
    val wirelessBroken = wireless == CompatRating.BROKEN && !hle
    val onlineBroken = !modes || listed?.rating == CompatRating.BROKEN || onlineVerdict == CompatRating.BROKEN
    if (wirelessBroken && onlineBroken) return null
    val ps2Missing = rom.console == Console.PS2 && !emulatorReady
    val pspMissing = rom.console == Console.PSP && !emulatorReady
    val dsEdition = rom.console == Console.DS && rememberDsEditionPicked()
    val dsMissing = rom.console == Console.DS && !dsEdition && !hle
    val (notice, hint, link) = when {
        rom.console.usesGameLink -> {
            val cart = LocalCompatDb.current.linkGame(rom.console, rom.productCode)
            when {
                cart?.save != null -> Triple(stringResource(R.string.link_trade_info), stringResource(R.string.link_trade_preserve), null)
                cart?.single == true -> Triple(stringResource(R.string.link_single_info), stringResource(R.string.retro_link_saves), null)
                else -> Triple(stringResource(R.string.retro_link_start), stringResource(R.string.retro_link_saves), null)
            }
        }
        ps2Missing -> Triple(stringResource(R.string.launch_ps2_profile_missing), stringResource(R.string.launch_ps2_profile_hint), null)
        pspMissing -> Triple(stringResource(R.string.launch_ppsspp_setup_missing), stringResource(R.string.launch_ppsspp_setup_hint), null)
        wirelessBroken -> Triple(
            stringResource(R.string.launch_incompatible_mode, stringResource(R.string.lib_mode_friends), stringResource(R.string.lib_mode_public)),
            null,
            null
        )
        dsEncrypted && !dsEdition -> Triple(stringResource(R.string.ds_hle_encrypted_dump), stringResource(R.string.ds_hle_encrypted_hint), null)
        dsMissing -> Triple(stringResource(R.string.launch_ds_edition_missing), stringResource(R.string.launch_ds_edition_hint), eu.emufii.app.wfc.MelonDsPackage.EDITION_URL)
        else -> Triple(null, null, null)
    }
    val onlineUsable = modes && !onlineBroken && !ps2Missing && !pspMissing
    return Together(
        notice = notice,
        hint = hint,
        link = link,
        usable = !wirelessBroken && !ps2Missing && !pspMissing && !dsMissing,
        online = modes,
        onlineUsable = onlineUsable,
        onlineWhy = if (modes && onlineBroken && !wirelessBroken) stringResource(R.string.card_online_broken) else null,
        servers = onlineUsable && (rom.console == Console.PSP || rom.console == Console.PS2),
        builtInDs = hle,
    )
}

@Composable
private fun ColumnScope.MainFace(
    rom: Rom,
    enabled: Boolean,
    actions: GameCardActions,
    cameFrom: CardPage,
    multiplayer: GameCardMultiplayer?,
    rating: CompatRating?,
) {
    val dsCards = multiplayer?.ds
    // The edition's lobby lives in the game: nothing to open or close, no code to type. Any version may be its cartridge.
    val editionRom = rom.dumps.firstOrNull { !it.ownName && eu.emufii.app.ds.DsEdition.playable(it) != null }
    val editionGame = editionRom?.let { eu.emufii.app.ds.DsEdition.playable(it) }
    val edition = editionGame != null
    val hleFits = { dump: Rom -> dsCards?.identities?.get(dump.libraryKey)?.profile?.availableForLaunch == true }
    // Hosting runs the chosen version when it has an HLE profile, else the version that has one.
    val hostRom = editionRom ?: eu.emufii.app.library.DumpGroups.pick(rom, hleFits)
    val identity = dsCards?.identities?.get(hostRom.libraryKey)
    val together = if (multiplayer?.enabled == true && rating != CompatRating.BROKEN) {
        rememberTogether(hostRom, identity, multiplayer.emulatorReady)
    } else null
    val nsmbBeta = editionRom != null && editionGame == eu.emufii.app.ds.DsEdition.MARIO_BROS &&
        dsCards?.identities?.get(editionRom.libraryKey)?.let { eu.emufii.app.ds.DsCatalog.offersNsmbBeta(it) } == true
    // A game whose only way online is its native build's own lobby gets one Host line.
    val nativeLobby = edition && !nsmbBeta
    val hle = !edition && together?.builtInDs == true && identity?.profile != null
    val builtIn = if (nsmbBeta || together?.builtInDs == true) stringResource(R.string.card_ds_builtin) else null
    val hostNote = when {
        !nsmbBeta && !hle -> builtIn
        hostRom.uri == rom.uri -> stringResource(R.string.card_hle_this_copy)
        else -> stringResource(R.string.card_hle_your_copy, versionLabel(hostRom, false).takeIf { label ->
            rom.versions.count { versionLabel(it, false) == label } == 1
        } ?: hostRom.filename.substringBeforeLast('.'))
    }
    CardBody(enabled) {
    CardHeader(rom, rom.displayName, trailing = { FavoriteButton(rom, enabled) }) {
        Text(rom.console.label, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        if (rating != null) {
            Dot()
            Box(Modifier.size(7.dp).clip(CircleShape).background(verdictTone(rating)))
            Text(
                stringResource(R.string.info_emufii_online, compatLabel(rating)),
                modifier = Modifier.weight(1f, fill = false),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (rom.dsGoldMedal) LeapPill()
    }
    val ds = rom.console == Console.DS
    CardLine(
        stringResource(if (ds) R.string.card_ds_solo else R.string.library_play),
        { drawPlayGlyph(it) }, actions.play, enabled, preferred = cameFrom == CardPage.Main,
        sub = if (ds) stringResource(R.string.card_ds_solo_hint) else null,
        maxLabelLines = if (ds) 2 else 1,
        maxSubLines = 2,
    )
    if (rom.versions.size > 1) VersionLine(rom, enabled, hleFits, actions.version)

    if (together != null) {
    GroupCaption(stringResource(R.string.card_together))
    together.notice?.let { notice ->
        val context = LocalContext.current
        Notice(notice, together.hint, enabled, together.link?.let { url ->
            {
                runCatching {
                    context.startActivity(
                        android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
        })
    }
    var private by remember(rom.preferenceKey) { mutableStateOf(false) }
    val open = stringResource(R.string.card_open)
    val closed = stringResource(R.string.card_private)
    // One order for every game: host, join with a code, then playing online; only the lines the game can use.
    // What cannot be used is not listed under the notice that says why: greyed lines pushed the card off the panel.
    if (nsmbBeta) CardLine(
        stringResource(R.string.card_nsmb_hle_beta), { drawHostGlyph(it) }, actions.hostNsmbBeta, enabled,
        sub = hostNote, maxSubLines = 2, labelBadge = { LeapPill() }
    )
    // No code to share: the game's own lobby picks the room and the players.
    if (nativeLobby) CardLine(stringResource(R.string.card_host), { drawHostGlyph(it) }, { actions.host(false) }, enabled, sub = stringResource(R.string.card_host_native))
    if (together.usable && !edition) CardLine(
        stringResource(R.string.card_host),
        { drawHostGlyph(it) },
        { actions.host(private) },
        enabled,
        sub = hostNote,
        maxSubLines = 2,
        labelBadge = { if (hle) LeapPill() },
        cycle = CardCycle(if (private) closed else open, if (private) 1 else 0, 2) {
            Sfx.toggle()
            private = !private
        },
    )
    if (nsmbBeta || (together.usable && !edition)) {
        val meets by eu.emufii.app.meet.Meet.offered.collectAsStateWithLifecycle()
        if (meets) CardLine(stringResource(R.string.meet_find_players), Glyphs.people, actions.meet, enabled, sub = stringResource(R.string.meet_game_actions))
        CardLine(stringResource(R.string.lib_join_by_code), { drawJoinGlyph(it) }, actions.join, enabled,
            sub = builtIn, maxSubLines = 2)
    }
    if (together.online && (together.onlineUsable || together.onlineWhy != null)) OnlineLine(rom, together, enabled, actions.online)
    }

    Rule()
    Tiles(rom, enabled, actions, cameFrom)
    actions.leave?.let { CardLine(stringResource(R.string.row_leave), { drawBinGlyph(it) }, it, enabled, plain = true) }
    }
    Spacer(Modifier.height(2.dp))
    if (together?.usable == true && !edition) {
        PopupFooter(
            "A" to stringResource(R.string.panel_hint_choose),
            "◀ ▶" to stringResource(R.string.card_visibility),
            "B" to stringResource(R.string.panel_hint_close),
        )
    } else {
        PopupFooter("A" to stringResource(R.string.panel_hint_choose), "B" to stringResource(R.string.panel_hint_close))
    }
}

internal class DsCards(val identities: Map<String, DsGameIdentity?>) {
    companion object {
        suspend fun read(context: Context, rom: Rom): DsCards = DsCards(
            rom.dumps.associate { dump ->
                dump.libraryKey to try {
                    DsCatalog.hinted(context, dump) ?: DsCatalog.assess(context, dump.uri)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            },
        )
    }
}

/** A version as the card names it: region, revision, and whether it plays in the HLE room. */
private fun versionLabel(dump: Rom, hle: Boolean): String =
    listOfNotNull(eu.emufii.app.library.RomTagReader.read(dump).region, eu.emufii.app.library.DumpGroups.revision(dump), "HLE".takeIf { hle })
        .joinToString(" · ").ifEmpty { eu.emufii.app.library.ownTitleFromFilename(dump.filename) }

/** Which of the game's dumps Play launches: Left and Right turn it, the file below says which one it is. */
@Composable
private fun VersionLine(rom: Rom, enabled: Boolean, hle: (Rom) -> Boolean, onPick: (Rom) -> Unit) {
    val dumps = rom.versions
    val at = dumps.indexOfFirst { it.uri == rom.uri }.coerceAtLeast(0)
    val labels = dumps.map { versionLabel(it, hle(it)) }
    val turn: (Int) -> Unit = { step -> onPick(dumps[(at + step + dumps.size) % dumps.size]) }
    val disc = rom.console in setOf(Console.GAMECUBE, Console.WII, Console.PS2, Console.PSP)
    CardLine(
        stringResource(R.string.card_version),
        { if (disc) drawDiscGlyph(it) else drawCardGlyph(it) },
        { Sfx.click(); turn(1) },
        enabled,
        plain = true,
        sub = rom.filename,
        cycle = CardCycle(labels[at], at, dumps.size.takeIf { it <= MAX_DOTS } ?: 0, labels) { step ->
            Sfx.click()
            turn(step)
        },
    )
}

@Composable
private fun OnlineLine(rom: Rom, together: Together, enabled: Boolean, onPlay: () -> Unit) {
    val listed = LocalCompatDb.current.ratingFor(rom.compatKeys())
    var servers by remember(rom) { mutableStateOf<List<PspServerPick>?>(null) }
    var chosen by remember(rom) { mutableStateOf<String?>(null) }
    LaunchedEffect(rom, together.servers, enabled) {
        if (!enabled || !together.servers || servers != null) return@LaunchedEffect
        servers = if (rom.console == Console.PS2) {
            eu.emufii.app.ps2.Ps2LiveCount.rank(listed)
        } else {
            PspServers.rank(PpssppIni.resolveDiscId(rom.productCode, rom.filename, rom.displayName), rom.displayName)
        }
    }
    val list = servers.orEmpty()
    val shown = list.firstOrNull { it.server.host == chosen } ?: list.firstOrNull()
    SideEffect {
        if (!enabled || !together.servers) return@SideEffect
        if (rom.console == Console.PS2) Ps2Revival.chosenDns = shown?.server?.host
        else PspServers.chosenHost = shown?.server?.host
    }
    val sub = when {
        !together.onlineUsable -> together.onlineWhy
        !together.servers -> null
        servers == null -> stringResource(R.string.psp_server_finding)
        shown == null -> null
        else -> when (val n = shown.players) {
            null -> stringResource(R.string.psp_server_unknown)
            0 -> stringResource(R.string.psp_server_nobody)
            else -> stringResource(R.string.psp_server_players, n)
        }
    }
    val at = list.indexOf(shown).coerceAtLeast(0)
    CardLine(
        stringResource(R.string.lib_play_online),
        { drawGlobeGlyph(it) },
        onPlay,
        enabled && together.onlineUsable,
        blocked = !together.onlineUsable,
        sub = sub,
        cycle = if (list.size > 1 && shown != null) CardCycle("${shown.server.flag} ${shown.server.name}".trim(), at, list.size.takeIf { it <= MAX_DOTS } ?: 0) { step ->
            Sfx.click()
            chosen = list[(at + step + list.size) % list.size].server.host
        } else null,
    )
}

@Composable
private fun FavoriteButton(rom: Rom, enabled: Boolean) {
    val revision by GameOverrides.revision.collectAsStateWithLifecycle()
    val favorite = remember(revision, rom) { GameOverrides.isFavorite(rom) }
    val pop = remember { Animatable(1f) }
    var seen by remember(rom) { mutableStateOf(favorite) }
    LaunchedEffect(favorite) {
        if (favorite == seen) return@LaunchedEffect
        seen = favorite
        if (favorite) {
            pop.snapTo(1.35f)
            pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 500f))
        }
    }
    val label = stringResource(if (favorite) R.string.menu_favorite_remove else R.string.menu_favorite_add)
    val ink = if (favorite) accentUi() else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        Modifier
            .size(44.dp)
            .skyTap(CircleShape, enabled = enabled, role = Role.Checkbox, name = label) {
                Sfx.toggle()
                GameOverrides.setFavorite(rom, !favorite)
            }
            .semantics {
                contentDescription = label
                toggleableState = if (favorite) ToggleableState.On else ToggleableState.Off
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(24.dp).graphicsLayer {
            scaleX = pop.value
            scaleY = pop.value
        }) {
            drawStarGlyph(ink, favorite)
        }
    }
}

@Composable
private fun Tiles(rom: Rom, enabled: Boolean, actions: GameCardActions, cameFrom: CardPage) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val slot = Modifier.weight(1f)
        CardTile(stringResource(R.string.card_tile_info), { drawInfoGlyph(it) }, slot, enabled, preferred = cameFrom == CardPage.Info) { actions.page(CardPage.Info) }
        achievementsTile(rom)?.let { lit -> CardTile(stringResource(R.string.ra_title), { drawTrophyGlyph(it) }, slot, enabled, preferred = cameFrom == CardPage.Achievements, lit = lit) { actions.page(CardPage.Achievements) } }
        CardTile(stringResource(R.string.card_tile_edit), { drawPencilGlyph(it) }, slot, enabled, preferred = cameFrom == CardPage.Edit) {
            actions.studio.open(rom)
            actions.page(CardPage.Edit)
        }
        actions.box?.let { CardTile(stringResource(R.string.card_tile_box), { drawBoxGlyph(it) }, slot, enabled, onClick = it) }
        actions.move?.let { CardTile(stringResource(R.string.tile_menu_move), { drawSortGlyph(LibrarySort.MANUAL, it) }, slot, enabled, onClick = it) }
    }
}

@Composable
private fun EditGame(rom: Rom, enabled: Boolean, actions: GameCardActions) {
    val context = LocalContext.current
    val revision by GameOverrides.revision.collectAsStateWithLifecycle()
    // This console's emulators only: every console's, icons drawn included, held the face's first frame.
    val variants = remember(rom.console, rom.filename) {
        eu.emufii.app.library.EmulatorPick.choices(context, rom.console, rom.filename).soloVariants
    }
    val tracked = remember(revision, rom) { GameOverrides.tracksPlaytime(rom) }
    val emulator = remember(revision, rom) { GameOverrides.emulator(rom) }
    val music = remember(revision, rom) { GameOverrides.music(rom) }
    val musicPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            GameOverrides.setMusic(rom, uri)
        }
    }
    CardLine(stringResource(R.string.edit_name), { drawPencilGlyph(it) }, {
        actions.name.start(rom.displayName)
        actions.page(CardPage.Name)
    }, enabled, preferred = true, value = rom.displayName, plain = true)
    CardLine(
        stringResource(R.string.edit_track),
        { drawClockGlyph(it) },
        { Sfx.toggle(); GameOverrides.setTracksPlaytime(rom, !tracked) },
        enabled,
        plain = true,
        trailing = { MiniToggle(tracked) },
    )
    if (variants.size >= 2) {
        val options = listOf<eu.emufii.app.library.EmulatorVariant?>(null) + variants
        val at = options.indexOfFirst { it?.key == emulator }.coerceAtLeast(0)
        val picked = options[at]
        val label = picked?.label ?: stringResource(R.string.edit_emulator_default)
        val turn: (Int) -> Unit = { step ->
            GameOverrides.setEmulator(rom, options[(at + step + options.size) % options.size]?.key)
        }
        CardLine(
            stringResource(R.string.edit_emulator),
            { drawSlidersGlyph(it) },
            { turn(1) },
            enabled,
            plain = true,
            cycle = CardCycle(label, at, options.size.takeIf { it <= MAX_DOTS } ?: 0) { step ->
                Sfx.click()
                turn(step)
            },
        )
    }
    if (remember(context, rom.console) { hasIntegratedVideo(context, rom.console) }) {
        CardLine(
            stringResource(R.string.game_video_title),
            { drawSettingGlyph(SettingGlyph.Screen, it) },
            { actions.page(CardPage.Video) },
            enabled,
            value = "",
        )
    }
    GameJingleRows(rom, enabled, music) { musicPicker.launch(arrayOf("audio/*")) }
    Rule()
    var armed by remember(rom) { mutableStateOf(false) }
    CardLine(
        if (armed) stringResource(R.string.card_hide_confirm) else stringResource(R.string.tile_menu_hide),
        { drawBinGlyph(it) },
        { if (armed) actions.hide() else armed = true },
        enabled,
        danger = true,
    )
}

@Composable
private fun GameJingleRows(rom: Rom, enabled: Boolean, manual: android.net.Uri?, pickFile: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val atmosphere = remember(context) { Atmosphere.get(context) }
    val foreground by eu.emufii.app.notify.AppForeground.launcherVisible.collectAsStateWithLifecycle()
    val jingleRevision by GameJingles.revision.collectAsStateWithLifecycle()
    val cachedJingles by produceState<Pair<String, GameJingles.Tracks?>?>(null, rom.libraryKey, jingleRevision) {
        value = rom.libraryKey to withContext(Dispatchers.IO) { GameJingles.local(context, rom) }
    }
    val manualName by produceState<String?>(null, manual) {
        value = manual?.let { withContext(Dispatchers.IO) { musicName(context, it) } }
    }
    val jingles = cachedJingles?.takeIf { manual == null && it.first == rom.libraryKey }?.second
    var loading by remember(rom.libraryKey) { mutableStateOf(false) }
    var result by remember(rom.libraryKey) { mutableStateOf<GameJingles.Result?>(null) }
    var previewing by remember(rom.libraryKey) { mutableStateOf(false) }
    LaunchedEffect(rom.libraryKey, enabled, foreground, previewing, manual, jingles) {
        if (enabled && foreground && previewing) {
            when {
                manual != null -> eu.emufii.app.ui.GameMusic.play(context, manual)
                jingles != null -> eu.emufii.app.ui.GameMusic.play(context, jingles)
            }
        }
        previewing = false
    }
    CardLine(
        stringResource(R.string.edit_music),
        { drawNoteGlyph(it) },
        pickFile,
        enabled,
        plain = true,
        value = manualName ?: stringResource(R.string.edit_music_none),
    )
    CardLine(
        stringResource(R.string.jingle_download),
        { drawNoteGlyph(it) },
        {
            loading = true
            previewing = false
            scope.launch {
                try {
                    val repo = atmosphere.jingleSource
                    val pack = GameJingles.load(context, repo)
                    result = GameJingles.scrape(context, rom, repo, pack).let {
                        if (repo.isNotBlank() && pack == null && it == GameJingles.Result.Missing) GameJingles.Result.Failed else it
                    }
                } finally {
                    loading = false
                }
            }
        },
        enabled,
        blocked = loading || manual != null,
        plain = true,
        value = when {
            loading -> stringResource(R.string.jingle_downloading)
            manual != null -> null
            result == GameJingles.Result.Partial -> stringResource(R.string.jingle_partial_saved)
            result == GameJingles.Result.Failed -> stringResource(R.string.jingle_download_failed)
            jingles != null -> stringResource(R.string.jingle_saved)
            result == GameJingles.Result.Missing -> stringResource(R.string.jingle_no_match)
            else -> null
        },
    )
    if (manual != null || jingles != null) {
        CardLine(
            stringResource(if (previewing) R.string.jingle_stop_preview else R.string.jingle_preview),
            { drawPlayGlyph(it) },
            { previewing = !previewing },
            enabled,
            plain = true,
        )
        CardLine(stringResource(if (manual == null) R.string.jingle_remove else R.string.edit_music_remove), { drawBinGlyph(it) }, {
            previewing = false
            if (manual != null) {
                GameOverrides.setMusic(rom, null)
            } else {
                scope.launch {
                    if (GameJingles.remove(context, rom)) result = null
                    else result = GameJingles.Result.Failed
                }
            }
        }, enabled, blocked = loading, danger = true)
    }
}

@Composable
private fun ColumnScope.InfoFace(rom: Rom, rating: CompatRating?, enabled: Boolean, reveal: (() -> Unit)?) {
    val facts = rememberGameFacts(rom)
    val (time, last) = rememberPlayLines(rom)
    CardBody(enabled) {
    CardHeader(rom, rom.displayName) {
        Text(listOfNotNull(rom.console.label, facts.year).joinToString(" · "), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
    reveal?.let { CardLine(stringResource(R.string.card_reveal_file), { drawFolderGlyph(it) }, it, enabled, preferred = true) }
    if (rating != null) {
        val tone = verdictTone(rating)
        Row(
            Modifier.padding(start = 4.dp).clip(RoundedCornerShape(12.dp)).background(tone.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(tone))
            Text(stringResource(R.string.info_emufii_online, compatLabel(rating)), fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, color = tone, maxLines = 1)
        }
    }
    listOfNotNull(facts.genre, facts.released, facts.developer, facts.publisher).distinct().joinToString(" · ").takeIf { it.isNotEmpty() }?.let {
        Text(it, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp))
    }
    Text(
        facts.summary?.text?.replace('\n', ' ') ?: stringResource(R.string.info_empty),
        fontSize = 13.sp,
        lineHeight = 18.sp,
        color = if (facts.summary == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
        maxLines = 4,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
    facts.summary?.credit?.let { SummaryCreditLine(it, Modifier.padding(horizontal = 4.dp)) }
    val shots = rememberScreenshots(rom, facts.screenshots, 3, eu.emufii.app.library.InfoField.SCREENSHOTS in facts.info?.edited.orEmpty())
    if (shots.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            shots.forEach { url ->
                coil3.compose.AsyncImage(
                    model = url,
                    contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.weight(1f).aspectRatio(16f / 9f).clip(RoundedCornerShape(PopupTokens.itemCorner)).background(wellInk())
                )
            }
            repeat(3 - shots.size) { Box(Modifier.weight(1f)) }
        }
    }
    listOfNotNull(time?.let { stringResource(R.string.info_played, it) }, last).joinToString(" · ").takeIf { it.isNotEmpty() }?.let {
        Text(it, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
    }
    // The file Play launches: the chosen one when the game has several.
    Text(stringResource(R.string.info_file, rom.filename), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp))
    }
    Spacer(Modifier.height(2.dp))
    PopupFooter("B" to stringResource(R.string.panel_hint_back))
}

/**
 * A face's lines above its footer. On a panel too short for them they scroll under the cursor, and the footer and its
 * keys stay whole below: laid out in one column, the last lines and the keys went past the panel's foot.
 */
@Composable
internal fun ColumnScope.CardBody(
    enabled: Boolean, contain: NavAxis? = NavAxis.Both, spacing: Dp = 5.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    val window = remember { arrayOfNulls<Rect>(1) }
    val density = LocalDensity.current
    val follow by rememberUpdatedState(enabled)
    LaunchedEffect(scroll) {
        snapshotFlow {
            if (!follow || scroll.maxValue <= 0) return@snapshotFlow null
            Nav.moved.intValue
            Nav.current?.ringRect()
        }.collect { at ->
            val view = window[0] ?: return@collect
            if (at == null || at.center.x !in view.left..view.right) return@collect
            // Room for the ring above and below: a line reached at the window's edge comes in whole with it.
            val room = with(density) { BODY_RING_ROOM.toPx() }
            val least = at.bottom + room - view.bottom + scroll.value
            val most = at.top - room - view.top + scroll.value
            val end = scroll.maxValue.toFloat()
            // A line that fits at an end takes the body all the way there: the header above the first line is never left cut.
            val upper = at.center.y - view.top + scroll.value < (view.height + end) / 2f
            val to = when {
                least <= 0f && (most < end || upper) -> 0f
                most >= end -> end
                least > most -> most
                else -> scroll.value.toFloat().coerceIn(least, most)
            }.roundToInt().coerceIn(0, scroll.maxValue)
            if (to != scroll.value) scroll.animateScrollTo(to)
        }
    }
    // The window reaches into the gaps around it, so a line at its edge has its ring's room without the card growing.
    val clip: () -> Rect? = { window[0]?.takeIf { scroll.maxValue > 0 } }
    // Held both ways: on the rear panel the card keeps the cursor, Up from its first line included.
    CompositionLocalProvider(LocalNavRingClip provides clip) { NavGroup(contain = contain) {
        Column(
            Modifier
                .weight(1f, fill = false)
                .layout { measurable, constraints ->
                    val pad = BODY_OVERLAP.roundToPx()
                    val max = if (constraints.hasBoundedHeight) constraints.maxHeight + 2 * pad else constraints.maxHeight
                    val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = max))
                    layout(placeable.width, (placeable.height - 2 * pad).coerceAtLeast(0)) { placeable.place(0, -pad) }
                }
                .onGloballyPositioned { window[0] = it.windowRect() }
                .scrollFade(scroll)
                .verticalScroll(scroll)
                .padding(vertical = BODY_OVERLAP),
            verticalArrangement = Arrangement.spacedBy(spacing),
            content = content
        )
    } }
}

@Composable
internal fun CardHeader(rom: Rom, title: String, trailing: (@Composable () -> Unit)? = null, sub: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverArt(rom, Modifier.size(46.dp), shape = RoundedCornerShape(9.dp), initialsSize = 15.sp)
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { sub() }
        }
        trailing?.invoke()
    }
}

@Composable
private fun Dot() {
    Box(Modifier.size(3.dp).clip(CircleShape).background(themeColor("library.game-card.background", 0xFF6F6884)))
}

@Composable
private fun GroupCaption(label: String) {
    Text(
        label.uppercase(),
        fontSize = 11.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = 0.9.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        modifier = Modifier.padding(start = 6.dp, top = 3.dp)
    )
}

@Composable
private fun Rule() {
    Box(Modifier.padding(horizontal = 6.dp, vertical = 3.dp).fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)))
}

/** Why the group below cannot be used, in the card's own words; a stop only when it leads somewhere. */
@Composable
private fun Notice(title: String, hint: String?, enabled: Boolean, onClick: (() -> Unit)?) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val shape = RoundedCornerShape(PopupTokens.itemCorner)
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.skyTap(shape, enabled = enabled, onClick = onClick) else Modifier)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(16.dp)) { drawWarnGlyph(secondary) }
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f))
            if (hint != null) Text(hint, fontSize = 12.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, color = secondary)
        }
        if (onClick != null) Text("›", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = secondary)
    }
}

/** A value Left and Right turn on a line whose A does something else (host, play online). */
internal class CardCycle(val value: String, val step: Int, val steps: Int, val values: List<String> = emptyList(), val turn: (Int) -> Unit)

/**
 * One line of the card, on the well of the family: [blocked] dims it without changing its height, [plain] keeps the
 * glyph in ink (settings rather than actions), [danger] is the only red.
 */
@Composable
internal fun CardLine(
    label: String,
    glyph: DrawScope.(Color) -> Unit,
    onClick: () -> Unit,
    enabled: Boolean,
    preferred: Boolean = false,
    blocked: Boolean = false,
    plain: Boolean = false,
    danger: Boolean = false,
    sub: String? = null,
    value: String? = null,
    cycle: CardCycle? = null,
    modifier: Modifier = Modifier,
    role: Role = Role.Button,
    maxLabelLines: Int = 1,
    cycleOwner: CycleOwner? = null,
    maxSubLines: Int = 1,
    labelBadge: @Composable () -> Unit = {},
    trailing: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(PopupTokens.itemCorner)
    val ink = MaterialTheme.colorScheme.onSurface
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val red = errorTone()
    val glyphInk = when {
        danger -> red
        blocked -> secondary.copy(alpha = 0.55f)
        plain -> ink.copy(alpha = 0.8f)
        else -> accentUi()
    }
    val labelInk = when {
        danger -> red
        blocked -> ink.copy(alpha = BLOCKED_ALPHA)
        else -> ink
    }
    val base = modifier.fillMaxWidth().heightIn(min = ROW_HEIGHT)
    val row = when {
        blocked -> base
        cycle != null -> {
            val owner = cycleOwner ?: remember { CycleOwner() }
            owner.turn = cycle.turn
            owner.onActivate = onClick
            base
                .navTarget(owner = owner, preferred = preferred, enabled = enabled, shape = shape, ringMax = 4.dp)
                .clip(shape)
                .tap(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = enabled, onClick = onClick)
        }
        else -> base.skyTap(shape, enabled = enabled, preferred = preferred, role = role, onClick = onClick)
    }
    CardRow(label, row, sub, labelInk, danger, maxLabelLines, maxSubLines, labelBadge, leading = {
        CardMark(glyph, glyphInk)
    }) {
        if (value != null) {
            Text(
                if (value.isEmpty()) "›" else "$value  ›",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 200.dp)
            )
        }
        trailing?.invoke()
        if (cycle != null) {
            CycleValue(
                MenuEntry(label = label, glyph = glyph, onClick = onClick, value = cycle.value, step = cycle.step, steps = cycle.steps, values = cycle.values),
                cycle.turn,
                enabled = !blocked
            )
        }
    }
}

@Composable
internal fun CardMark(glyph: DrawScope.(Color) -> Unit, ink: Color = accentUi()) {
    Box(Modifier.size(28.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)),
        contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(16.dp)) { glyph(ink) }
    }
}

@Composable
internal fun CardRow(
    label: String, modifier: Modifier, sub: String? = null, ink: Color = MaterialTheme.colorScheme.onSurface,
    danger: Boolean = false, maxLabelLines: Int = 2, maxSubLines: Int = 1,
    labelBadge: @Composable () -> Unit = {},
    leading: @Composable () -> Unit, trailing: @Composable () -> Unit = {},
) {
    Row(modifier.fillMaxWidth().heightIn(min = ROW_HEIGHT)
        .then(if (danger) Modifier else Modifier.background(wellInk(), RoundedCornerShape(PopupTokens.itemCorner)))
        .padding(horizontal = 8.dp, vertical = if (sub != null) 5.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        leading()
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(label, Modifier.weight(1f, fill = false), fontSize = 14.5.sp, fontWeight = FontWeight.Bold,
                    color = ink, maxLines = maxLabelLines, overflow = TextOverflow.Ellipsis)
                labelBadge()
            }
            if (sub != null) Text(sub, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = maxSubLines, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

/** A square tile for the game's housekeeping: glyph over one word, [lit] when the setting is on. */
@Composable
internal fun CardTile(
    label: String,
    glyph: DrawScope.(Color) -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    preferred: Boolean = false,
    lit: Boolean = false,
    scale: () -> Float = { 1f },
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(PopupTokens.itemCorner)
    val ink = if (lit) accentUi() else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier
            .height(TILE_HEIGHT)
            .skyTap(shape, enabled = enabled, preferred = preferred, onClick = onClick)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
    ) {
        Canvas(
            Modifier.size(19.dp).graphicsLayer {
                val s = scale()
                scaleX = s
                scaleY = s
            }
        ) { glyph(ink) }
        // "Achievements" is wider than a tile at 12 sp once the row holds five or six: the word steps down until it fits.
        var size by remember(label) { mutableStateOf(12f) }
        Text(
            label,
            modifier = Modifier.padding(horizontal = 2.dp),
            fontSize = size.sp,
            fontWeight = FontWeight.Bold,
            color = if (lit) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            onTextLayout = { if (it.hasVisualOverflow && size > 9f) size -= 0.5f }
        )
    }
}

@Composable
internal fun MiniToggle(on: Boolean) {
    val track by animateColorAsState(if (on) accentUi() else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f), tween(160), label = "card-toggle")
    val knob by animateDpAsState(if (on) 16.dp else 2.dp, tween(160), label = "card-knob")
    Box(Modifier.size(width = 34.dp, height = 20.dp).clip(CircleShape).background(track), contentAlignment = Alignment.CenterStart) {
        Box(Modifier.offset(x = knob).size(16.dp).clip(CircleShape).background(if (on) onAccentUi() else Color.White))
    }
}

@Composable
internal fun GameCardSheet(
    open: Boolean,
    anchor: (() -> Rect?)? = null,
    onBack: () -> Unit,
    onClose: () -> Unit,
    onOutside: () -> Unit = onClose,
    width: androidx.compose.ui.unit.Dp = GAME_CARD_WIDTH,
    carousel: Boolean = false,
    clock: eu.emufii.app.ui.PopupClock = eu.emufii.app.ui.rememberPopupClock(open),
    content: @Composable ColumnScope.() -> Unit,
) {
    val gone by remember(clock) { derivedStateOf { clock.gone } }
    if (!open && gone) return
    // Over the whole app, rail included: laid out in the page, the shade stopped short of the rail and the card sat
    // over whichever case was selected. The page's locals travel with it; the cover flights stay on the page.
    val locals = currentCompositionLocalContext
    eu.emufii.app.ui.OverAll {
        CompositionLocalProvider(locals) {
            CompositionLocalProvider(eu.emufii.app.ui.LocalSharedMotion provides null) {
                NavLayer(onBack = { if (open) onBack() }) {
                    NavShortcut(NavKey.Y, enabled = open) { onClose() }
                    eu.emufii.app.ui.GlassPane { LibraryCardPlate(open, anchor, onOutside, clock, width, carousel = carousel, content = content) }
                }
            }
        }
    }
}

@Composable
internal fun BoxScope.CarouselOptionsCard(
    open: Boolean,
    anchor: Rect?,
    width: Dp,
    modifier: Modifier = Modifier,
    edge: Color = Color.Transparent,
    prepared: Boolean = false,
    clock: eu.emufii.app.ui.PopupClock,
    content: @Composable ColumnScope.() -> Unit,
) {
    val safe = eu.emufii.app.ui.sky.safePadding()
    GrowCard(open, anchor, edge, prepared = prepared, clock = clock,
        modifier = Modifier.align(Alignment.BottomCenter).then(modifier)
            .padding(start = 12.dp, end = 12.dp, top = maxOf(eu.emufii.app.ui.sky.PANEL_STATUS_CLEAR, safe.calculateTopPadding()),
                bottom = maxOf(36.dp, safe.calculateBottomPadding()))
            .width(width)
            .tap(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = open, onClick = {}),
        content = content)
}

@Composable
internal fun LibraryCardPlate(
    open: Boolean,
    anchor: (() -> Rect?)?,
    onOutside: () -> Unit,
    clock: eu.emufii.app.ui.PopupClock,
    width: Dp,
    modifier: Modifier = Modifier,
    scrimStrength: Float = 1f,
    carousel: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val safe = eu.emufii.app.ui.sky.safePadding()
    var window by remember { mutableStateOf<Rect?>(null) }
    Box(Modifier.fillMaxSize().then(if (carousel)
        Modifier.onGloballyPositioned { window = it.boundsInRoot() } else Modifier)) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = (clock.value * 1.2f).coerceIn(0f, 1f) * scrimStrength
                    compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                }
                .background(SHEET_SCRIM)
                .tap(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = open, onClick = onOutside)
        )
        if (carousel) {
            val source = anchor?.invoke() ?: window?.let {
                val foot = Offset(it.center.x, it.bottom)
                Rect(foot, foot)
            }
            CarouselOptionsCard(open, source, width, clock = clock, content = content)
            return@Box
        }
        GrowCard(
            open = open,
            anchor = anchor?.invoke(),
            entrance = if (anchor == null) CardEntrance.Fade else CardEntrance.Grow,
            edge = Color.Transparent,
            clock = clock,
            modifier = modifier
                .layout { measurable, constraints ->
                    val margin = 12.dp.roundToPx()
                    // A taskbar or a cutout is kept clear with the height the window has beyond the Thor's.
                    val spare = (constraints.maxHeight - THOR_HEIGHT.toPx()).toInt().coerceAtLeast(0)
                    val top = margin + safe.calculateTopPadding().roundToPx().coerceAtMost(spare)
                    val bottom = margin + safe.calculateBottomPadding().roundToPx().coerceAtMost(spare - (top - margin))
                    // Never larger than the screen less its margins: a face that wants more scrolls inside.
                    val placeable = measurable.measure(
                        constraints.copy(
                            minWidth = 0,
                            minHeight = 0,
                            maxWidth = (constraints.maxWidth - 2 * margin).coerceAtLeast(0),
                            maxHeight = (constraints.maxHeight - top - bottom).coerceAtLeast(0)
                        )
                    )
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        val w = placeable.width
                        val h = placeable.height
                        val x = (constraints.maxWidth - w) / 2
                        val y = (constraints.maxHeight - h) / 2
                        placeable.place(
                            x.coerceIn(margin, (constraints.maxWidth - w - margin).coerceAtLeast(margin)),
                            y.coerceIn(top, (constraints.maxHeight - h - bottom).coerceAtLeast(top))
                        )
                    }
                }
                .width(width)
                .tap(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {}),
            content = content
        )
    }
}

internal fun musicName(context: android.content.Context, uri: android.net.Uri): String =
    runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty()

/** A five-point star, filled when [on]. */
internal fun DrawScope.drawStarGlyph(color: Color, on: Boolean) {
    val s = size.minDimension
    val c = Offset(size.width / 2f, size.height / 2f + s * 0.04f)
    val outer = s * 0.46f
    val inner = outer * 0.45f
    val star = androidx.compose.ui.graphics.Path().apply {
        for (i in 0 until 10) {
            val r = if (i % 2 == 0) outer else inner
            val a = -Math.PI / 2 + i * Math.PI / 5
            val x = c.x + (r * kotlin.math.cos(a)).toFloat()
            val y = c.y + (r * kotlin.math.sin(a)).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
    if (on) drawPath(star, color)
    else drawPath(star, color, style = Stroke(width = s * 0.09f, join = androidx.compose.ui.graphics.StrokeJoin.Round))
}

private fun DrawScope.drawClockGlyph(color: Color) {
    val s = size.minDimension
    val w = s * 0.1f
    drawCircle(color, radius = s * 0.4f, center = Offset(s / 2, s / 2), style = Stroke(width = w))
    drawLine(color, Offset(s / 2, s / 2), Offset(s / 2, s * 0.26f), strokeWidth = w, cap = StrokeCap.Round)
    drawLine(color, Offset(s / 2, s / 2), Offset(s * 0.66f, s * 0.6f), strokeWidth = w, cap = StrokeCap.Round)
}

internal fun DrawScope.drawNoteGlyph(color: Color) {
    val s = size.minDimension
    val w = s * 0.1f
    drawLine(color, Offset(s * 0.36f, s * 0.78f), Offset(s * 0.36f, s * 0.2f), strokeWidth = w)
    drawLine(color, Offset(s * 0.36f, s * 0.2f), Offset(s * 0.82f, s * 0.1f), strokeWidth = w, cap = StrokeCap.Round)
    drawLine(color, Offset(s * 0.82f, s * 0.1f), Offset(s * 0.82f, s * 0.66f), strokeWidth = w)
    drawCircle(color, radius = s * 0.13f, center = Offset(s * 0.24f, s * 0.78f))
    drawCircle(color, radius = s * 0.13f, center = Offset(s * 0.7f, s * 0.68f))
}

private fun DrawScope.drawInfoGlyph(color: Color) {
    val s = size.minDimension
    val w = s * 0.1f
    drawCircle(color, radius = s * 0.4f, center = Offset(s / 2, s / 2), style = Stroke(width = w))
    drawLine(color, Offset(s / 2, s * 0.46f), Offset(s / 2, s * 0.72f), strokeWidth = w * 1.1f, cap = StrokeCap.Round)
    drawCircle(color, radius = s * 0.06f, center = Offset(s / 2, s * 0.31f))
}

internal fun DrawScope.drawBinGlyph(color: Color) {
    val s = size.minDimension
    val w = s * 0.09f
    drawLine(color, Offset(s * 0.16f, s * 0.26f), Offset(s * 0.84f, s * 0.26f), strokeWidth = w, cap = StrokeCap.Round)
    drawLine(color, Offset(s * 0.4f, s * 0.26f), Offset(s * 0.4f, s * 0.14f), strokeWidth = w)
    drawLine(color, Offset(s * 0.4f, s * 0.14f), Offset(s * 0.6f, s * 0.14f), strokeWidth = w)
    drawLine(color, Offset(s * 0.6f, s * 0.14f), Offset(s * 0.6f, s * 0.26f), strokeWidth = w)
    drawRoundRect(
        color,
        topLeft = Offset(s * 0.26f, s * 0.3f),
        size = Size(s * 0.48f, s * 0.58f),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(s * 0.08f),
        style = Stroke(width = w)
    )
}

private fun DrawScope.drawWarnGlyph(color: Color) {
    val s = size.minDimension
    val w = s * 0.1f
    val tri = androidx.compose.ui.graphics.Path().apply {
        moveTo(s / 2, s * 0.1f)
        lineTo(s * 0.92f, s * 0.86f)
        lineTo(s * 0.08f, s * 0.86f)
        close()
    }
    drawPath(tri, color, style = Stroke(width = w, join = androidx.compose.ui.graphics.StrokeJoin.Round))
    drawLine(color, Offset(s / 2, s * 0.4f), Offset(s / 2, s * 0.6f), strokeWidth = w, cap = StrokeCap.Round)
    drawCircle(color, radius = s * 0.055f, center = Offset(s / 2, s * 0.73f))
}

internal val GAME_CARD_WIDTH = 440.dp
private val THOR_HEIGHT = 468.dp
private val BODY_OVERLAP = 6.dp
private val BODY_RING_ROOM = 9.dp
private val ROW_HEIGHT = 38.dp
private val TILE_HEIGHT = 58.dp
private const val MAX_DOTS = 6
private const val FACE_OUT_MS = 90
// The new face starts before the old one is gone: waiting for it left the plate empty for three or four frames.
private const val FACE_OVERLAP_MS = 45
private const val FACE_IN_MS = 160
private const val FACE_SIZE_MS = 220
private val SHEET_SCRIM: Color get() = themeColor("library.game-card.sheet-scrim", 0x8C08060E)
