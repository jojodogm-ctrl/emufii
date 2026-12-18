package eu.emufii.app.ui.screens.onboarding

import android.provider.DocumentsContract
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.artwork.IiDb
import eu.emufii.app.artwork.LaunchBoxDb
import eu.emufii.app.appCatalogue
import eu.emufii.app.artwork.LaunchBoxState
import eu.emufii.app.artwork.LibraryScrape
import eu.emufii.app.artwork.ScrapeTarget
import eu.emufii.app.library.Backend
import eu.emufii.app.library.Console
import eu.emufii.app.library.EmulatorInfo
import eu.emufii.app.library.RomsRepository
import eu.emufii.app.settings.Atmosphere
import eu.emufii.app.library.emulatorInfo
import eu.emufii.app.ps2.Ps2NetworkProfile
import eu.emufii.app.psp.PpssppConfigStore
import eu.emufii.app.ui.Motion
import eu.emufii.app.ui.components.Optional
import eu.emufii.app.ui.components.fadingScroll
import eu.emufii.app.ui.components.rememberSkeletonSheen
import eu.emufii.app.ui.components.skeleton
import eu.emufii.app.ui.components.skeletonStage
import eu.emufii.app.ui.controlRing
import eu.emufii.app.ui.screens.library.wellInk
import eu.emufii.app.ui.screens.settings.jingleSummary
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.sky.LocalSkyLayout
import eu.emufii.app.ui.sky.SkyTone
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme
import eu.emufii.app.ui.theme.PillShape
import eu.emufii.app.ui.theme.plate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun FolderPage(s: OnbState, pages: List<OnbPage>, nav: OnbNav, folderLabel: String?, secondLabel: String?, scanning: Boolean, gameCount: Int?) {
    val picked = s.grants.folder && folderLabel != null
    if (!picked) {
        PickerPage(
            s, OnbPage.FOLDER, pages, nav,
            mark = Mark.of(SettingGlyph.Folder),
            title = stringResource(R.string.onb_folder_title),
            body = stringResource(R.string.onb_folder_body),
            steps = listOf(stringResource(R.string.onb_folder_step1), stringResource(R.string.onb_folder_step2)),
            later = R.string.onb_folder_later,
            done = false,
            place = null,
            detail = stringResource(R.string.onb_folder_android),
            detailLoading = false,
            stateTone = Tone.PLAIN,
            stateLabel = stringResource(R.string.onb_folder_state_none),
            pick = stringResource(R.string.onb_folder_pick),
            change = stringResource(R.string.onb_folder_change),
            onPick = s.pickFolder,
            notes = listOf(stringResource(R.string.onb_folder_refused_roots)),
            refused = if (OnbPage.FOLDER in s.refused) stringResource(R.string.onb_folder_empty) else null,
        )
        return
    }
    SplitPage(
        s, OnbPage.FOLDER, pages, Mark.of(SettingGlyph.Folder), SkyTone.Teal, stringResource(R.string.onb_folder_title),
        later = R.string.onb_folder_later,
        left = {
            BodyText(stringResource(R.string.onb_folder_body))
            AndroidAhead(OnbPage.FOLDER)
        },
    ) {
        val sheen = rememberSkeletonSheen()
        val change = stringResource(R.string.onb_folder_change_short)
        OnbLine(
            label = folderLabel.orEmpty(),
            mark = Mark.of(SettingGlyph.Folder),
            // One line whatever the state, so the row and its ring keep their height when the count arrives.
            sub = when {
                scanning || gameCount == null -> stringResource(R.string.onb_folder_scanning)
                else -> pluralStringResource(R.plurals.onb_folder_found, gameCount, gameCount)
            },
            loading = scanning,
            sheen = sheen,
            value = if (scanning) null else change,
            valueInk = accentInk(),
            preferred = s.prefer("change", false),
            onClick = {
                s.returnTo = "change"
                s.pickFolder()
            },
        )
        OnbLine(
            label = secondLabel ?: stringResource(R.string.onb_folder_second),
            mark = Mark.of(SettingGlyph.Folder),
            sub = stringResource(if (secondLabel == null) R.string.onb_folder_second_sub else R.string.onb_folder_second_set),
            value = if (secondLabel == null) stringResource(R.string.onb_folder_second_add) else change,
            valueInk = accentInk(),
            preferred = s.prefer("second-folder", false),
            onClick = {
                s.returnTo = "second-folder"
                s.pickSecondFolder()
            },
        )
        Optional { SmallNote(stringResource(R.string.onb_folder_after)) }
        PagePrimary(OnbPage.FOLDER, s, stringResource(R.string.onb_next)) { nav.next() }
    }
}

/**
 * A folder Android's picker hands over: the steps, the folder chosen or none, then pick it, or carry on once it is
 * there. The pick button stays the page's first stop; Continue takes its place under the cursor.
 */
@Composable
private fun PickerPage(
    s: OnbState,
    page: OnbPage,
    pages: List<OnbPage>,
    nav: OnbNav,
    mark: Mark,
    title: String,
    body: String,
    steps: List<String>,
    later: Int,
    done: Boolean,
    place: String?,
    detail: String?,
    detailLoading: Boolean,
    stateTone: Tone,
    stateLabel: String,
    pick: String,
    change: String,
    onPick: () -> Unit,
    notes: List<String>,
    refused: String?,
    tone: SkyTone = SkyTone.Teal,
    leftExtra: (@Composable () -> Unit)? = null,
    error: String? = null,
    busy: Boolean = false,
    laterFirst: Boolean = false,
) {
    SplitPage(
        s, page, pages, mark, tone, title, later = later,
        left = {
            BodyText(body)
            leftExtra?.invoke()
            if (!done) AndroidAhead(page)
        },
    ) {
        val sheen = rememberSkeletonSheen()
        if (!done) StepList(*steps.toTypedArray())
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(wellInk()).padding(horizontal = 12.dp, vertical = 10.dp).skeletonStage(sheen),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StepTile(Mark.of(SettingGlyph.Folder), if (done) tone else SkyTone.Teal, 34.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    place?.takeIf { done } ?: stringResource(R.string.onb_folder_none),
                    fontSize = 14.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                if (detailLoading || busy) Box(Modifier.width(120.dp).height(14.dp).skeleton(sheen, PillShape, bar = 10.dp))
                else if (detail != null) Text(detail, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            StatePill(stateTone, stateLabel)
        }
        if (error != null) SmallNote(error, warn = true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            val next = stringResource(R.string.onb_next)
            PagePrimary(page, s, if (done) next else pick, enabled = !busy, preferred = !laterFirst || done, publish = !laterFirst || done, sizedFor = listOf(next, pick)) {
                if (done) nav.next() else {
                    s.returnTo = PRIMARY_ID
                    onPick()
                }
            }
            if (done) OnbButton(change, {
                s.returnTo = "change"
                onPick()
            }, kind = ButtonKind.GHOST, enabled = !busy, preferred = s.prefer("change", false))
            else if (laterFirst) LaterFirst(page, s, nav)
            else if (touchLater(page, done, laterFirst)) OnbButton(stringResource(R.string.onb_later), nav.skip, kind = ButtonKind.GHOST, enabled = !busy)
        }
        notes.forEach { Optional { SmallNote(it) } }
        if (refused != null) SmallNote(refused, warn = true)
    }
}

@Composable
internal fun ConsolesPage(s: OnbState, pages: List<OnbPage>, nav: OnbNav) {
    val hidden by s.settings.hiddenConsoles.collectAsStateWithLifecycle()
    val sheen = rememberSkeletonSheen()
    val upright = LocalSkyLayout.current.isCompact
    val columns = if (upright) 3 else 5
    Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 16.dp)) {
        if (upright) {
            StepHead(s, OnbPage.CONSOLES, pages, Mark.of(SettingGlyph.Grid), SkyTone.Teal, stringResource(R.string.onb_consoles_title), titleSize = 21f)
            Spacer(Modifier.height(8.dp))
            BodyText(stringResource(R.string.onb_consoles_body), size = 13.sp)
        } else Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                StepHead(s, OnbPage.CONSOLES, pages, Mark.of(SettingGlyph.Grid), SkyTone.Teal, stringResource(R.string.onb_consoles_title), titleSize = 21f)
            }
            BodyText(stringResource(R.string.onb_consoles_body), Modifier.weight(1.1f), size = 13.sp)
        }
        Spacer(Modifier.height(12.dp))
        // The grid scrolls in its own window: grown past four rows, it pushed the note and Continue off the Thor's plate.
        Column(Modifier.weight(1f)) {
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).fadingScroll().skeletonStage(sheen), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Console.entries.chunked(columns).forEachIndexed { row, chunk ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        chunk.forEachIndexed { i, console ->
                            ConsoleTile(console, console !in hidden, preferred = s.prefer("console-${console.name}", row == 0 && i == 0), sheen, Modifier.weight(1f)) { on ->
                                s.returnTo = "console-${console.name}"
                                s.settings.setConsoleVisible(console, on)
                            }
                        }
                        repeat(columns - chunk.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            SmallNote(stringResource(R.string.onb_consoles_absent_note))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { StepFoot(OnbPage.CONSOLES, pages, R.string.onb_consoles_later) }
            val all = hidden.isEmpty()
            OnbButton(stringResource(if (all) R.string.consoles_none else R.string.consoles_all), {
                s.returnTo = "consoles-all"
                s.settings.setAllConsolesVisible(!all)
            }, kind = ButtonKind.GHOST, preferred = s.prefer("consoles-all", false), sizedFor = listOf(stringResource(R.string.consoles_all), stringResource(R.string.consoles_none)))
            Spacer(Modifier.width(10.dp))
            PagePrimary(OnbPage.CONSOLES, s, stringResource(R.string.onb_next), preferred = false) { nav.next() }
        }
    }
}

@Composable
private fun ConsoleTile(console: Console, on: Boolean, preferred: Boolean, sheen: eu.emufii.app.ui.components.SkeletonSheen, modifier: Modifier, onToggle: (Boolean) -> Unit) {
    val context = LocalContext.current
    val live = LocalOnbLive.current
    val dark = LocalEmufiiDarkTheme.current
    val oled = LocalEmufiiOledTheme.current
    val info by produceState<EmulatorInfo?>(null, console) {
        value = withContext(Dispatchers.IO) { runCatching { emulatorInfo(context, console) }.getOrNull() }
    }
    val shape = RoundedCornerShape(14.dp)
    val shown by animateFloatAsState(if (on) 1f else 0f, Motion.tween(165, easing = eu.emufii.app.ui.Ease.Glide), label = "onb-console")
    Box(
        modifier
            .height(56.dp)
            .controlRing(shape, width = ONB_RING, ringMax = ONB_RING, enabled = live, preferred = preferred)
            .then(if (on) Modifier.plate(shape, dark, oled, lift = 2.dp) else Modifier.clip(shape).background(wellInk()))
            .tap(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = live, role = Role.Checkbox) { onToggle(!on) }
            .graphicsLayer { alpha = 0.55f + 0.45f * shown }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Column(Modifier.padding(end = 20.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(console.label, fontSize = if (console.label.length > 9) 12.sp else 13.5.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val i = info
            when {
                console.backend == Backend.EMUFII -> Text(stringResource(R.string.onb_consoles_inside), fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = accentInk(), maxLines = 1)
                i == null -> Box(Modifier.width(64.dp).height(12.dp).skeleton(sheen, PillShape, bar = 8.dp))
                !i.installed -> Text(stringResource(R.string.onb_consoles_missing, i.name), fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = warnInk(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                else -> Text(listOfNotNull(i.name, i.version).joinToString(" "), fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val unchecked = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
        val checked = accentInk()
        Box(
            Modifier.align(Alignment.TopEnd).padding(top = 8.dp).size(16.dp).clip(RoundedCornerShape(5.dp))
                .drawBehind { drawRect(androidx.compose.ui.graphics.lerp(unchecked, checked, shown)) },
            contentAlignment = Alignment.Center
        ) {
            MarkIcon(OnbGlyph.Tick.mark, eu.emufii.app.ui.theme.onAccentUi(), 11.dp,
                Modifier.drawWithContent { clipRect(right = size.width * shown) { this@drawWithContent.drawContent() } }, stroke = 3.4f)
        }
    }
}

@Composable
internal fun ArtworkPage(s: OnbState, pages: List<OnbPage>, nav: OnbNav) {
    val context = LocalContext.current
    val key by s.settings.steamGridDbKey.collectAsStateWithLifecycle()
    val lb by LaunchBoxDb.state.collectAsStateWithLifecycle()
    val keyTitle = stringResource(R.string.onb_artwork_key)
    val keyHint = stringResource(R.string.onb_artwork_key_hint)
    SplitPage(
        s, OnbPage.ARTWORK, pages, Mark.of(SettingGlyph.Image), SkyTone.Teal, stringResource(R.string.onb_artwork_title),
        later = R.string.onb_artwork_later,
        left = {
            BodyText(stringResource(R.string.onb_artwork_body))
            LibraryCases()
        },
    ) {
        val sheen = rememberSkeletonSheen()
        if (!appCatalogue.release) OnbLine(
            label = stringResource(R.string.onb_artwork_lb),
            mark = Mark.of(SettingGlyph.Database),
            sub = stringResource(R.string.onb_artwork_lb_sub),
            preferred = s.prefer("lb", true),
            value = when (val state = lb) {
                LaunchBoxState.Missing -> stringResource(R.string.onb_artwork_lb_get)
                is LaunchBoxState.Downloading -> stringResource(R.string.lb_downloading, if (state.total > 0) (state.done * 100 / state.total).toInt() else 0)
                is LaunchBoxState.Indexing -> stringResource(R.string.lb_indexing, state.games)
                is LaunchBoxState.Ready -> stringResource(R.string.lb_ready, state.games)
                is LaunchBoxState.Failed -> stringResource(R.string.lb_failed)
            },
            valueInk = when (lb) {
                is LaunchBoxState.Ready -> goodInk()
                is LaunchBoxState.Failed -> warnInk()
                LaunchBoxState.Missing -> accentInk()
                else -> null
            },
            progress = (lb as? LaunchBoxState.Downloading)?.let { if (it.total > 0) it.done.toFloat() / it.total else 0f },
            onClick = {
                s.returnTo = "lb"
                if (lb is LaunchBoxState.Missing || lb is LaunchBoxState.Failed) LaunchBoxDb.update(context)
            },
        )
        // The stamp sits half out of the line's top corner, in the gap above it: never over the label or the value.
        Box(Modifier.fillMaxWidth()) {
        OnbLine(
            label = keyTitle,
            mark = Mark.of(SettingGlyph.Key),
            sub = stringResource(R.string.onb_artwork_key_sub),
            value = if (key.isBlank()) stringResource(R.string.onb_artwork_key_enter) else "••••" + key.takeLast(4),
            valueInk = if (key.isBlank()) accentInk() else goodInk(),
            preferred = s.prefer("key", appCatalogue.release),
            loading = false,
            sheen = sheen,
            onClick = {
                s.type(OnbTyping("key", keyTitle, keyHint, paste = true, check = { null }) {
                    s.settings.setSteamGridDbKey(it)
                    true
                }, key, KEY_MAX)
            },
        )
        RecommendedStamp(Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-9).dp))
        }
        OnboardingIiDb(s)
        OnboardingJingles(s)
        PagePrimary(OnbPage.ARTWORK, s, stringResource(R.string.onb_next), preferred = false) { nav.next() }
    }
}

@Composable
private fun OnboardingIiDb(s: OnbState) {
    val context = LocalContext.current
    val browser = LocalUriHandler.current
    val revision by IiDb.keyRevision.collectAsStateWithLifecycle()
    val enabled = remember(context, revision) { IiDb.enabled(context) }
    val title = stringResource(R.string.settings_iidb_key)
    val hint = stringResource(R.string.settings_iidb_key_hint)
    val invalid = stringResource(R.string.settings_iidb_key_invalid)
    val saveFailed = stringResource(R.string.settings_iidb_key_failed)
    val openFailed = stringResource(R.string.onb_iidb_account_failed)
    OnbLine(
        label = stringResource(R.string.onb_iidb_account),
        mark = Mark.of(SettingGlyph.Database),
        sub = stringResource(R.string.settings_iidb_body),
        onClick = {
            s.returnTo = "iidb-key"
            runCatching { browser.openUri("https://accounts.iisu.network/account") }.onFailure {
                Toast.makeText(context, openFailed, Toast.LENGTH_SHORT).show()
            }
        },
    )
    OnbLine(
        label = title,
        mark = Mark.of(SettingGlyph.Key),
        value = stringResource(if (enabled) R.string.settings_iidb_enabled else R.string.onb_artwork_key_enter),
        valueInk = if (enabled) goodInk() else accentInk(),
        preferred = s.prefer("iidb-key", false),
        onClick = {
            s.type(OnbTyping("iidb-key", title, hint, paste = true, check = { value ->
                invalid.takeIf { value.trim().any { it !in '!'..'~' } }
            }, masked = true) {
                val saved = IiDb.setKey(context, it)
                if (!saved) {
                    Toast.makeText(context, saveFailed, Toast.LENGTH_SHORT).show()
                }
                saved
            }, "", 256)
        },
    )
}

@Composable
private fun OnboardingJingles(s: OnbState) {
    val context = LocalContext.current
    val atmosphere = Atmosphere.get(context)
    val enabled by atmosphere.music.collectAsStateWithLifecycle()
    val progress by LibraryScrape.progress.collectAsStateWithLifecycle()
    val results by LibraryScrape.results.collectAsStateWithLifecycle()
    val active = progress?.takeIf { !it.finished }
    val result = results[ScrapeTarget.JINGLES]
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    OnbLine(
        label = stringResource(R.string.jingle_group),
        mark = Mark.of(SettingGlyph.Music),
        toggle = enabled,
        preferred = s.prefer("jingles", false),
        onClick = {
            s.returnTo = "jingles"
            atmosphere.setMusic(!enabled)
        },
    )
    if (enabled && s.grants.folder) {
        OnbLine(
            label = stringResource(R.string.jingle_scrape_library),
            mark = Mark.of(SettingGlyph.Database),
            preferred = s.prefer("jingle-download", false),
            sub = when {
                checking || active?.target == ScrapeTarget.JINGLES -> stringResource(R.string.jingle_checking)
                error != null -> stringResource(requireNotNull(error))
                active != null -> null
                result != null -> jingleSummary(result)
                else -> stringResource(R.string.jingle_pack_default)
            },
            progress = active?.takeIf { it.target == ScrapeTarget.JINGLES && it.total > 0 }
                ?.let { it.done.toFloat() / it.total },
            onClick = if (checking || active != null) null else {
                {
                    s.returnTo = "jingle-download"
                    s.scope?.launch {
                        checking = true
                        error = null
                        try {
                            val roms = withContext(Dispatchers.IO) { RomsRepository.get(context).cachedOrScan() }
                            if (roms.isEmpty()) error = R.string.library_empty_title
                            else if (atmosphere.music.value && !LibraryScrape.start(context, roms, ScrapeTarget.JINGLES)) {
                                error = R.string.onb_jingle_busy
                            }
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (_: Exception) {
                            error = R.string.settings_library_scan_failed
                        } finally {
                            checking = false
                        }
                    }
                }
            },
        )
    }
}

@Composable
internal fun LaunchPage(s: OnbState, pages: List<OnbPage>, nav: OnbNav) {
    val context = LocalContext.current
    val hidden by s.settings.hiddenConsoles.collectAsStateWithLifecycle()
    val online = s.online == true
    val g = s.grants
    val names = OnboardingFlow.driven(OnbInputs(s.online, hidden, false, false)).map { it.emulatorName }
    val and = stringResource(R.string.onb_and)
    val list = when (names.size) {
        0 -> null
        1 -> names[0]
        else -> names.dropLast(1).joinToString(", ") + " $and " + names.last()
    }
    val why = stringResource(R.string.onb_launch_why) + if (online && list != null) " " + stringResource(R.string.onb_launch_why_online, list) else ""
    val without = stringResource(R.string.onb_launch_without) + if (online && list != null) " " + stringResource(R.string.onb_launch_without_online) else ""
    val mute = g.launchService && !g.launchBound
    SplitPage(
        s, OnbPage.LAUNCH, pages, OnbGlyph.Wand.mark, SkyTone.Teal, stringResource(R.string.onb_launch_title),
        later = R.string.onb_launch_later,
        left = {
            AccessibilityDemo()
            if (!g.launchService) RestrictedNote()
        },
    ) {
        PermRight(
            s, OnbPage.LAUNCH, why, without,
            stateTone = when {
                mute -> Tone.WARN
                g.launchService -> Tone.GOOD
                else -> Tone.PLAIN
            },
            stateLabel = stringResource(
                when {
                    mute -> R.string.onb_launch_mute
                    g.launchService -> R.string.onb_launch_on
                    else -> R.string.onb_launch_off
                }
            ),
            actionLabel = stringResource(R.string.onb_open_android),
            granted = g.launchService && !mute,
            onAsk = { eu.emufii.app.azahar.AzaharLauncher(context).openAccessibilitySettings() },
            nav = nav,
            later = R.string.onb_launch_later,
            extra = if (g.launchService || android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) null else {
                { OnbLine(stringResource(R.string.restricted_app_info), Mark.of(SettingGlyph.Shield), onClick = { eu.emufii.app.azahar.AzaharLauncher(context).openAppInfo() }) }
            },
            notes = listOfNotNull(
                if (mute) stringResource(R.string.onb_launch_mute_note) else null,
                stringResource(R.string.onb_launch_scope),
            ),
        )
    }
}

@Composable
internal fun PspPage(s: OnbState, pages: List<OnbPage>, nav: OnbNav) {
    val context = LocalContext.current
    val setup = s.ppsspp
    val store = remember { PpssppConfigStore(context) }
    val ready = s.grants.ppsspp
    val installed = rememberInstalled(Console.PSP)
    PickerPage(
        s, OnbPage.PSP, pages, nav,
        mark = Mark.of(SettingGlyph.Handheld),
        title = stringResource(R.string.onb_psp_title),
        body = stringResource(R.string.onb_psp_body),
        steps = listOf(stringResource(R.string.onb_psp_step1), stringResource(R.string.onb_psp_step2)),
        later = R.string.onb_psp_later,
        done = ready,
        place = store.rootLabel(),
        detail = if (ready) stringResource(R.string.onb_psp_found) else stringResource(R.string.onb_folder_android),
        detailLoading = false,
        stateTone = if (ready) Tone.GOOD else Tone.PLAIN,
        stateLabel = stringResource(if (ready) R.string.onb_psp_state_ready else R.string.onb_psp_state_todo),
        pick = stringResource(R.string.onb_folder_pick),
        change = stringResource(R.string.onb_folder_change),
        onPick = { setup?.pick() },
        notes = listOfNotNull(if (installed == false) stringResource(R.string.onb_psp_absent) else null),
        refused = null,
        tone = SkyTone.Coral,
        leftExtra = { if (!ready) SmallNote(stringResource(R.string.onb_psp_without)) },
        error = setup?.error?.let { stringResource(it) },
        laterFirst = installed == false,
    )
}

@Composable
internal fun Ps2Page(s: OnbState, pages: List<OnbPage>, nav: OnbNav) {
    val context = LocalContext.current
    val setup = s.ps2
    val ready = s.grants.ps2 && setup?.busy != true
    val installed = rememberInstalled(Console.PS2)
    val receipt = setup?.receipt ?: Ps2NetworkProfile.receipt(context)
    val folder = (setup?.rootUri ?: Ps2NetworkProfile.rootUri(context))?.let { uri ->
        runCatching { DocumentsContract.getTreeDocumentId(uri).substringAfter(':') }.getOrNull()
    }
    PickerPage(
        s, OnbPage.PS2, pages, nav,
        mark = Mark.of(SettingGlyph.Card),
        title = stringResource(R.string.onb_ps2_title),
        body = stringResource(R.string.onb_ps2_body),
        steps = listOf(stringResource(R.string.onb_ps2_step1), stringResource(R.string.onb_ps2_step2)),
        later = R.string.onb_ps2_later,
        done = ready,
        place = folder ?: receipt?.cardName,
        detail = receipt?.cardName?.takeIf { ready } ?: stringResource(R.string.onb_folder_android),
        detailLoading = false,
        stateTone = when {
            setup?.busy == true -> Tone.BUSY
            setup?.error != null -> Tone.BAD
            ready -> Tone.GOOD
            else -> Tone.PLAIN
        },
        stateLabel = stringResource(
            when {
                setup?.busy == true -> R.string.onb_ps2_working
                setup?.error != null -> R.string.onb_ps2_state_failed
                ready -> R.string.onb_ps2_state_ready
                else -> R.string.onb_ps2_state_todo
            }
        ),
        pick = stringResource(if (setup?.rootUri == null) R.string.onb_folder_pick else R.string.onb_ps2_install),
        change = stringResource(R.string.onb_folder_change),
        onPick = { if (ready) setup?.changeFolder() else setup?.prepare() },
        notes = listOfNotNull(stringResource(R.string.onb_ps2_safe), if (installed == false) stringResource(R.string.onb_ps2_absent) else null),
        refused = null,
        tone = SkyTone.Coral,
        leftExtra = { if (!ready) SmallNote(stringResource(R.string.onb_ps2_without)) },
        error = setup?.error,
        busy = setup?.busy == true,
        laterFirst = installed == false,
    )
}

/** Null while the package manager is read, off the main thread. */
@Composable
private fun rememberInstalled(console: Console): Boolean? {
    val context = LocalContext.current
    val info by produceState<Boolean?>(null, console) {
        value = withContext(Dispatchers.IO) { runCatching { emulatorInfo(context, console).installed }.getOrNull() }
    }
    return info
}

private const val KEY_MAX = 64
