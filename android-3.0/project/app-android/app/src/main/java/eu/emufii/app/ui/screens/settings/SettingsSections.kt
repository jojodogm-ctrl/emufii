package eu.emufii.app.ui.screens.settings

import eu.emufii.app.ui.components.scrollFade
import eu.emufii.app.ui.nav.ringWindow
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import eu.emufii.app.profile.refusesGifs
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.lifecycleScope
import eu.emufii.app.BuildConfig
import eu.emufii.app.R
import eu.emufii.app.artwork.IiDb
import eu.emufii.app.artwork.LaunchBoxDb
import eu.emufii.app.appCatalogue
import eu.emufii.app.artwork.LaunchBoxState
import eu.emufii.app.artwork.SteamGridDb
import eu.emufii.app.artwork.LibraryScrape
import eu.emufii.app.artwork.ScrapeProgress
import eu.emufii.app.artwork.ScrapeTarget
import eu.emufii.app.artwork.jingleRepository
import eu.emufii.app.crashlogger.CrashLog
import eu.emufii.app.crashlogger.CrashLogger
import eu.emufii.app.crashlogger.CrashReporting
import eu.emufii.app.library.Console
import eu.emufii.app.library.ConsoleSetup
import eu.emufii.app.ui.components.ConsoleSetupDialog
import eu.emufii.app.ui.components.Leaving
import eu.emufii.app.library.EmulatorPick
import eu.emufii.app.library.LibrarySort
import eu.emufii.app.library.Rom
import eu.emufii.app.library.allEmulators
import eu.emufii.app.notify.Notifications
import eu.emufii.app.profile.Profile
import eu.emufii.app.profile.playerDisplayName
import eu.emufii.app.secondscreen.rememberPresentationDisplay
import eu.emufii.app.settings.AppLanguage
import eu.emufii.app.settings.AppTheme
import eu.emufii.app.settings.ArtSourceOrder
import eu.emufii.app.settings.Atmosphere
import eu.emufii.app.settings.HeroShade
import eu.emufii.app.settings.HeroVignette
import eu.emufii.app.settings.LogoMotion
import eu.emufii.app.settings.LogoSize
import eu.emufii.app.settings.ScrapeField
import eu.emufii.app.settings.ScrapeMode
import eu.emufii.app.settings.SoundPack
import eu.emufii.app.settings.WallpaperSource
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.components.Avatar
import eu.emufii.app.ui.components.labelRes
import eu.emufii.app.ui.components.physicalMediaWebViewAvailable
import eu.emufii.app.ui.nav.navItem
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.nav.rememberListNavOwner
import eu.emufii.app.ui.screens.library.CardCycle
import eu.emufii.app.ui.screens.library.CoverArt
import eu.emufii.app.ui.screens.library.NameFace
import eu.emufii.app.ui.screens.library.PopupTokens
import eu.emufii.app.ui.screens.library.RingFollowsScroll
import eu.emufii.app.ui.screens.library.wellInk
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.update.PreviewAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** Every face's lines; the plate draws whichever is shown, the footer under it. */
@Composable
internal fun ColumnScope.SettingsFaceContent(face: SettingsFace, host: SettingsHost) {
    val back: () -> Unit = { host.back() }
    when (face) {
        SettingsFace.Home -> HomeFace(host)
        SettingsFace.Profile -> ProfileFace(host, back)
        SettingsFace.Online -> OnlineFace(host, back)
        SettingsFace.Library -> LibraryFace(host, back)
        SettingsFace.Consoles -> ConsolesFace(host, back)
        SettingsFace.Appearance -> AppearanceFace(host, back)
        SettingsFace.Artwork -> ArtworkFace(host, back)
        SettingsFace.System -> SystemFace(host, back)
        SettingsFace.About -> AboutFace(host, back)
        SettingsFace.PreviewAccess -> if (BuildConfig.BUILD_TYPE == "preview") {
            val typing = host.typing
            DisposableEffect(typing) {
                onDispose { if (host.typing === typing) host.entry.clear() }
            }
            TypingFace(host)
        }
        SettingsFace.Credits,
        SettingsFace.CreditsTeam,
        SettingsFace.CreditsEmulators,
        SettingsFace.CreditsNetwork,
        SettingsFace.CreditsData,
        SettingsFace.CreditsCases,
        SettingsFace.CreditsCompanion,
        SettingsFace.CreditsType,
        SettingsFace.CreditsLibraries,
        -> CreditsFace(face, back, host::openUrl)
        SettingsFace.CreditsNotices -> LicenceNoticesFace(back, host::openUrl) { host.noticeShown = it }
        SettingsFace.Name, SettingsFace.ArtKey, SettingsFace.IiDbKey, SettingsFace.JingleRepo -> TypingFace(host)
        SettingsFace.SignOut -> ConfirmFace(
            title = stringResource(R.string.settings_discord),
            body = stringResource(R.string.settings_discord_body),
            confirm = stringResource(R.string.settings_discord_sign_out),
            glyph = SettingGlyph.Discord,
            onBack = back,
        ) {
            host.discordSignOut()
            host.back()
        }
        SettingsFace.OnlineOff -> ConfirmFace(
            title = stringResource(R.string.online_off_title),
            body = stringResource(R.string.online_off_body),
            confirm = stringResource(R.string.online_off_confirm),
            glyph = SettingGlyph.Online,
            onBack = back,
        ) {
            // A session may have started on the panel since the switch was pressed.
            if (eu.emufii.app.settings.EmufiiOnline.busy() == null) eu.emufii.app.settings.EmufiiOnline.set(host.context, false)
            host.back()
        }
        SettingsFace.Language -> LanguageFace(host, back)
        SettingsFace.Reset -> ConfirmFace(
            title = stringResource(R.string.profile_reset),
            body = stringResource(R.string.profile_reset_confirm),
            confirm = stringResource(R.string.profile_reset),
            glyph = SettingGlyph.Trash,
            onBack = back,
        ) {
            host.reset()
            host.back()
        }
        SettingsFace.Logs -> LogsFace(host, back)
        SettingsFace.LogsClear -> LogsClearFace(host, back)
        SettingsFace.Sources -> SourcesFace(host, back)
        SettingsFace.Fields -> FieldsFace(host, back)
        SettingsFace.Picks -> PicksFace(host, back)
        SettingsFace.GameArt -> GameArtFace(host, back)
        SettingsFace.Themes -> ThemesFace(host, back)
        SettingsFace.ThemeDetail -> ThemeDetailFace(host, back)
        SettingsFace.ThemeDelete -> ThemeDeleteFace(host, back)
        SettingsFace.ThemePublish -> ThemePublishFace(host, back)
    }
}

/** The hints under each face, in the family's footer. */
@Composable
internal fun SettingsFaceFooter(face: SettingsFace) {
    val choose = "A" to stringResource(R.string.panel_hint_choose)
    val back = "B" to stringResource(R.string.panel_hint_back)
    when {
        face.typing -> {}
        face == SettingsFace.Home -> FaceFooter("A" to stringResource(R.string.settings_hint_open), back)
        face in TURNING -> FaceFooter(
            choose,
            "◀ ▶" to stringResource(R.string.settings_hint_toggle),
            "LB RB" to stringResource(R.string.settings_hint_section),
            back
        )
        face.section -> FaceFooter(choose, "LB RB" to stringResource(R.string.settings_hint_section), back)
        else -> FaceFooter(choose, back)
    }
}

private val TURNING = setOf(SettingsFace.Online, SettingsFace.Library, SettingsFace.Consoles, SettingsFace.Appearance, SettingsFace.Artwork, SettingsFace.Themes)

@Composable
private fun HomeFace(host: SettingsHost) {
    val display = playerDisplayName(host.name.ifBlank { Profile.DEFAULT_NAME })
    val language by host.settingsStore.language.collectAsStateWithLifecycle()
    val theme by host.settingsStore.theme.collectAsStateWithLifecycle()
    val sources by host.settingsStore.artSources.collectAsStateWithLifecycle()
    val hiddenConsoles by host.settingsStore.hiddenConsoles.collectAsStateWithLifecycle()
    FaceHeader(stringResource(R.string.settings_title), null, host.leave)
    SettingLine(
        id = SettingsFace.Profile.name,
        label = stringResource(R.string.settings_page_profile),
        glyph = SettingGlyph.User,
        opens = SettingsFace.Profile,
        first = true,
        value = display,
        body = stringResource(R.string.settings_sub_profile),
        leading = { Avatar(name = display, imageFile = host.profile.avatarFile, size = 28.dp) },
    )
    val steps = listOfNotNull(host.ppssppReady.takeIf { Console.PSP !in hiddenConsoles }, host.ps2Ready.takeIf { Console.PS2 !in hiddenConsoles })
    val ready = steps.count { it }
    val online by eu.emufii.app.settings.EmufiiOnline.enabled.collectAsStateWithLifecycle()
    SettingLine(
        id = SettingsFace.Online.name,
        label = stringResource(R.string.emufii_online),
        glyph = SettingGlyph.Online,
        opens = SettingsFace.Online,
        value = if (!online) stringResource(R.string.online_value_off) else if (steps.isEmpty()) stringResource(R.string.online_value_on) else stringResource(R.string.settings_pill_ratio, ready, steps.size),
        tone = if (!online || ready == steps.size) RowTone.NORMAL else RowTone.WARN,
        body = stringResource(R.string.settings_sub_online),
    )
    SettingLine(
        id = SettingsFace.Library.name,
        label = stringResource(R.string.settings_page_library),
        glyph = SettingGlyph.Shelf,
        opens = SettingsFace.Library,
        value = when {
            host.scanning -> stringResource(R.string.settings_pill_scanning)
            host.libraryFolder == null -> stringResource(R.string.settings_pill_no_folder)
            else -> host.libraryCount?.let { pluralStringResource(R.plurals.settings_pill_games, it, it) } ?: stringResource(R.string.settings_pill_ready)
        },
        tone = if (host.libraryFolder == null && !host.scanning) RowTone.WARN else RowTone.NORMAL,
        body = stringResource(R.string.settings_sub_library),
    )
    SettingLine(
        id = SettingsFace.Consoles.name,
        label = stringResource(R.string.settings_page_consoles),
        glyph = SettingGlyph.Grid,
        opens = SettingsFace.Consoles,
        value = stringResource(R.string.settings_pill_ratio, Console.entries.count { it !in hiddenConsoles }, Console.entries.size),
        body = stringResource(R.string.settings_sub_consoles),
    )
    SettingLine(
        id = SettingsFace.Appearance.name,
        label = stringResource(R.string.settings_page_appearance),
        glyph = SettingGlyph.Brush,
        opens = SettingsFace.Appearance,
        value = stringResource(theme.labelRes),
        body = stringResource(R.string.settings_sub_appearance),
    )
    SettingLine(
        id = SettingsFace.Artwork.name,
        label = stringResource(R.string.settings_page_artwork),
        glyph = SettingGlyph.Image,
        opens = SettingsFace.Artwork,
        value = stringResource(sources.labelRes),
        body = stringResource(R.string.settings_sub_artwork),
    )
    SettingLine(
        id = SettingsFace.System.name,
        label = stringResource(R.string.settings_page_system),
        glyph = SettingGlyph.Sliders,
        opens = SettingsFace.System,
        value = stringResource(language.labelRes),
        body = stringResource(R.string.settings_sub_system),
    )
    SettingLine(
        id = SettingsFace.About.name,
        label = stringResource(R.string.settings_page_about),
        glyph = SettingGlyph.Info,
        opens = SettingsFace.About,
        value = BuildConfig.VERSION_NAME,
        body = stringResource(R.string.settings_sub_about),
    )
}

@Composable
private fun ProfileFace(host: SettingsHost, back: () -> Unit) {
    val display = playerDisplayName(host.name.ifBlank { Profile.DEFAULT_NAME })
    val photo = host.profile.avatarFile
    val context = LocalContext.current
    val server by androidx.compose.runtime.remember { eu.emufii.app.profile.ProfileSync.get(context) }.server.collectAsStateWithLifecycle()
    val banner = host.profile.bannerFile
    val heavyBanner = androidx.compose.runtime.remember(banner?.path, banner?.lastModified()) { eu.emufii.app.profile.ProfileSync.tooHeavyForOthers(banner) } && !server.refusesGifs
    val seen: @Composable () -> Unit = { SeenByOthers(name = host.name, photo = photo) }
    val tooShort = stringResource(R.string.onb_name_too_short, Profile.MIN_NAME_LENGTH)
    val nameTitle = stringResource(R.string.profile_name_label)
    val nameHint = stringResource(R.string.profile_name_hint)
    FaceHeader(stringResource(R.string.settings_page_profile), stringResource(R.string.settings_sub_profile), back)
    SettingLine(
        id = "photo",
        label = stringResource(R.string.settings_photo),
        glyph = SettingGlyph.Photo,
        onClick = host.pickPhoto,
        first = true,
        chevron = true,
        value = host.photoError ?: stringResource(R.string.settings_photo_change),
        tone = if (host.photoError != null) RowTone.WARN else RowTone.NORMAL,
        body = stringResource(R.string.profile_photo_note),
        preview = seen,
        leading = { Avatar(name = display, imageFile = photo, size = 28.dp) },
    )
    SettingLine(
        id = "photo-remove",
        label = stringResource(R.string.profile_remove_photo),
        glyph = SettingGlyph.Trash,
        onClick = host.clearPhoto,
        tone = RowTone.DANGER,
        blocked = photo == null,
    )
    SettingLine(
        id = "banner",
        label = stringResource(R.string.settings_banner),
        glyph = SettingGlyph.Image,
        onClick = host.pickBanner,
        chevron = true,
        value = host.bannerError ?: if (heavyBanner) stringResource(R.string.banner_gif_heavy) else stringResource(if (host.profile.bannerFile == null) R.string.settings_banner_choose else R.string.settings_photo_change),
        tone = if (host.bannerError != null || heavyBanner) RowTone.WARN else RowTone.NORMAL,
        body = stringResource(R.string.settings_banner_body),
    )
    SettingLine(
        id = "banner-remove",
        label = stringResource(R.string.settings_banner_remove),
        glyph = SettingGlyph.Trash,
        onClick = host.clearBanner,
        tone = RowTone.DANGER,
        blocked = host.profile.bannerFile == null,
    )
    SettingLine(
        id = "name",
        label = nameTitle,
        glyph = SettingGlyph.Pen,
        chevron = true,
        value = display,
        body = stringResource(R.string.set_body_name, Profile.MIN_NAME_LENGTH, Profile.MAX_NAME_LENGTH),
        preview = seen,
        onClick = {
            host.type(
                SettingsFace.Name, "name", host.name, Profile.MAX_NAME_LENGTH,
                Typing(nameTitle, nameHint, paste = false, check = { if (it.trim().length < Profile.MIN_NAME_LENGTH) tooShort else null }) { host.name = it.trim() }
            )
        },
    )
    retroAchievementsRows(host)
}

@Composable
private fun LibraryFace(host: SettingsHost, back: () -> Unit) {
    val store = host.settingsStore
    val none = stringResource(R.string.settings_pill_none)
    val sort by store.librarySort.collectAsStateWithLifecycle()
    val playtime by store.showPlaytime.collectAsStateWithLifecycle()
    FaceHeader(stringResource(R.string.settings_page_library), stringResource(R.string.settings_sub_library), back)
    Caption(stringResource(R.string.settings_row_folder))
    SettingLine(
        id = "folder",
        label = stringResource(R.string.settings_row_folder_main),
        glyph = SettingGlyph.Folder,
        onClick = host.pickFolder,
        first = true,
        chevron = true,
        value = host.libraryFolder ?: stringResource(R.string.settings_pill_no_folder),
        tone = if (host.libraryFolder == null) RowTone.WARN else RowTone.NORMAL,
        body = stringResource(R.string.settings_library_note) + "\n" + stringResource(R.string.settings_library_folders_body),
    )
    SettingLine(
        id = "folder2",
        label = stringResource(R.string.settings_row_folder_second),
        glyph = SettingGlyph.Folder,
        onClick = host.pickSecondFolder,
        chevron = true,
        value = host.secondFolder ?: none,
        body = stringResource(R.string.settings_library_second_note) + "\n" + stringResource(R.string.settings_library_folders_body),
    )
    SettingLine(
        id = "folder2-remove",
        label = stringResource(R.string.settings_library_remove_second),
        glyph = SettingGlyph.Trash,
        onClick = host.removeSecondFolder,
        tone = RowTone.DANGER,
        blocked = host.secondFolder == null,
    )
    SettingLine(
        id = "romm",
        label = stringResource(R.string.romm_title),
        glyph = SettingGlyph.Download,
        onClick = { host.rommOpen = true },
        chevron = true,
        body = stringResource(R.string.romm_hint),
    )
    val scanReady = !host.scanning && !host.libraryScanFailed && host.libraryCount != null
    SettingLine(
        id = "rescan",
        label = stringResource(when {
            host.scanning -> R.string.lib_scanning
            host.libraryScanFailed -> R.string.settings_library_scan_failed
            scanReady -> R.string.settings_library_scanned
            else -> R.string.settings_library_rescan
        }),
        glyph = if (scanReady) SettingGlyph.Check else SettingGlyph.Refresh,
        tone = when {
            !host.scanning && host.libraryScanFailed -> RowTone.WARN
            scanReady -> RowTone.GOOD
            else -> RowTone.NORMAL
        },
        onClick = { if (!host.scanning) host.rescan() },
        value = when {
            host.scanning || host.libraryScanFailed -> null
            host.libraryCount != null -> pluralStringResource(R.plurals.settings_pill_games, host.libraryCount!!, host.libraryCount!!)
            else -> null
        },
        body = stringResource(R.string.set_body_rescan),
    )
    Caption(stringResource(R.string.settings_page_library))
    SettingLine(
        id = "sort",
        label = stringResource(R.string.lib_sort),
        glyph = SettingGlyph.Sort,
        cycle = enumCycle(LibrarySort.entries, sort, { stringResource(it.labelRes) }, store::setLibrarySort),
        options = LibrarySort.entries.map { stringResource(it.labelRes) },
        body = stringResource(R.string.set_body_sort),
    )
    SettingLine(
        id = "playtime",
        label = stringResource(R.string.settings_playtime),
        glyph = SettingGlyph.Clock,
        toggle = playtime,
        onClick = { store.setShowPlaytime(!playtime) },
        body = stringResource(R.string.settings_playtime_body),
    )
    SettingLine(
        id = "hidden",
        label = stringResource(R.string.settings_row_hidden),
        glyph = SettingGlyph.Hide,
        onClick = { if (host.hiddenCount > 0) host.restoreHidden() },
        value = if (host.hiddenCount > 0) pluralStringResource(R.plurals.settings_pill_hidden, host.hiddenCount, host.hiddenCount) else none,
        body = stringResource(if (host.hiddenCount > 0) R.string.settings_hidden_restore else R.string.set_sub_hidden) + "\n" +
            stringResource(R.string.settings_hidden_body),
    )
}

@Composable
private fun ConsolesFace(host: SettingsHost, back: () -> Unit) {
    val context = LocalContext.current
    val hidden by host.settingsStore.hiddenConsoles.collectAsStateWithLifecycle()
    var revision by remember { mutableIntStateOf(0) }
    var setupFor by remember { mutableStateOf<Console?>(null) }
    val emulators = remember(revision) { allEmulators(context, icons = false) }
    val absent = stringResource(R.string.emulators_absent_short)
    FaceHeader(stringResource(R.string.settings_page_consoles), stringResource(R.string.settings_sub_consoles), back)
    Caption(stringResource(R.string.settings_consoles_block))
    val all = hidden.isEmpty()
    SettingLine(
        id = "consoles-all",
        label = stringResource(if (all) R.string.consoles_none else R.string.consoles_all),
        glyph = SettingGlyph.Grid,
        onClick = { host.settingsStore.setAllConsolesVisible(!all) },
        body = stringResource(R.string.consoles_pick_body),
    )
    emulators.forEachIndexed { i, info ->
        val shown = info.console !in hidden
        SettingLine(
            id = "console-${info.console.name}",
            label = info.console.label,
            glyph = SettingGlyph.Console,
            first = i == 0,
            toggle = shown,
            onClick = { host.settingsStore.setConsoleVisible(info.console, !shown) },
            sub = if (info.installed || info.variant != null) listOfNotNull(info.variant?.label ?: info.name, info.variant?.version ?: info.version).joinToString(" · ") else "${info.name} · $absent",
            body = stringResource(R.string.consoles_pick_body),
        )
        if (info.variants.size >= 2) {
            val variants = info.variants
            val at = variants.indexOfFirst { it == info.variant }.coerceAtLeast(0)
            SettingLine(
                id = "emulator-${info.console.name}",
                label = stringResource(R.string.settings_emulator_for, info.console.label),
                glyph = SettingGlyph.Sliders,
                blocked = !shown,
                cycle = CardCycle(variants[at].label, at, variants.size.takeIf { it <= MAX_DOTS } ?: 0) { step ->
                    Sfx.click()
                    EmulatorPick.choose(context, info.console, variants[(at + step).mod(variants.size)].key)
                    revision++
                },
                options = variants.map { listOfNotNull(it.label, it.version, onlineTag(it, variants)).joinToString(" · ") },
                body = stringResource(R.string.settings_emulator_for_body) + onlineNote(variants[at], variants),
            )
        }
        if (info.console in ConsoleSetup.consoles) {
            val set = remember(revision) { ConsoleSetup.done(context, info.console) }
            val values = remember(revision) { ConsoleSetup.load(context, info.console, "") }
            SettingLine(
                id = "setup-${info.console.name}",
                label = stringResource(R.string.console_setup_line),
                glyph = SettingGlyph.Globe,
                blocked = !shown,
                onClick = { setupFor = info.console },
                sub = if (!set) stringResource(R.string.console_setup_not_yet) else listOfNotNull(
                    values.name.takeIf { info.console == Console.DS },
                    ConsoleSetup.languageNames[ConsoleSetup.languages(info.console).getOrNull(values.language)],
                ).joinToString(" · "),
                body = stringResource(R.string.console_setup_line_body),
            )
        }
    }
    LaunchLine(host)
    Leaving(setupFor) { console ->
        ConsoleSetupDialog(console, stringResource(R.string.console_setup_save), onDone = { setupFor = null; revision++ }, onDismiss = { setupFor = null })
    }
}

/** "online" or "solo" after an emulator's name, only where the console has both kinds installed. */
@Composable
internal fun onlineTag(variant: eu.emufii.app.library.EmulatorVariant, all: List<eu.emufii.app.library.EmulatorVariant>): String? {
    if (all.all { it.online } || all.none { it.online }) return null
    return stringResource(if (variant.online) R.string.emulator_online else R.string.emulator_solo)
}

/** What Emufii Online will open when the emulator picked only plays alone. */
@Composable
private fun onlineNote(picked: eu.emufii.app.library.EmulatorVariant, all: List<eu.emufii.app.library.EmulatorVariant>): String {
    if (picked.online) return ""
    val driven = all.firstOrNull { it.online } ?: return ""
    return "\n" + stringResource(R.string.emulator_online_note, picked.label, driven.label)
}

/** The accessibility service, offline too: it holds the launch mask of every external emulator. */
@Composable
private fun LaunchLine(host: SettingsHost) {
    val on = host.autofillOn
    val online by eu.emufii.app.settings.EmufiiOnline.enabled.collectAsStateWithLifecycle()
    Caption(stringResource(R.string.settings_sec_launch))
    SettingLine(
        id = "autofill",
        label = stringResource(R.string.settings_launch_row),
        glyph = SettingGlyph.Magic,
        chevron = true,
        onClick = host.openAutofill,
        value = stringResource(if (on) R.string.settings_value_autofill_on else R.string.settings_value_autofill_off),
        tone = if (on) RowTone.GOOD else RowTone.WARN,
        body = listOfNotNull(
            stringResource(if (on) R.string.settings_launch_body_on else R.string.settings_launch_body_off),
            if (online) stringResource(if (on) R.string.settings_launch_online_on else R.string.settings_launch_online_off) else null,
            stringResource(R.string.settings_launch_embedded),
            stringResource(R.string.settings_autofill_note),
        ).joinToString("\n"),
    )
    if (!on && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
        val context = LocalContext.current
        SettingLine(
            id = "autofill-restricted",
            label = stringResource(R.string.restricted_app_info),
            glyph = SettingGlyph.Shield,
            chevron = true,
            onClick = { eu.emufii.app.azahar.AzaharLauncher(context).openAppInfo() },
            body = stringResource(R.string.settings_restricted_note),
        )
    }
}

@Composable
private fun AppearanceFace(host: SettingsHost, back: () -> Unit) {
    val context = LocalContext.current
    val store = host.settingsStore
    val theme by store.theme.collectAsStateWithLifecycle()
    val atmosphere = remember(context) { Atmosphere.get(context) }
    val shade by atmosphere.shade.collectAsStateWithLifecycle()
    val vignette by atmosphere.vignette.collectAsStateWithLifecycle()
    val logoSize by atmosphere.logoSize.collectAsStateWithLifecycle()
    val logoMotion by atmosphere.logoMotion.collectAsStateWithLifecycle()
    val soundPack by atmosphere.soundPack.collectAsStateWithLifecycle()
    val soundFolder by atmosphere.soundFolder.collectAsStateWithLifecycle()
    val music by atmosphere.music.collectAsStateWithLifecycle()
    val soundtrack by atmosphere.soundtrack.collectAsStateWithLifecycle()
    val trackTitles by atmosphere.trackTitles.collectAsStateWithLifecycle()
    val volume by atmosphere.musicVolume.collectAsStateWithLifecycle()
    val wallpaper by store.libraryWallpaper.collectAsStateWithLifecycle()
    val home = stringResource(R.string.set_body_home)
    FaceHeader(stringResource(R.string.settings_page_appearance), stringResource(R.string.settings_sub_appearance), back)
    SettingLine(
        id = "theme",
        label = stringResource(R.string.settings_theme),
        glyph = SettingGlyph.Theme,
        first = true,
        cycle = enumCycle(AppTheme.entries, theme, { stringResource(it.labelRes) }, store::setTheme),
        options = AppTheme.entries.map { stringResource(it.labelRes) },
        body = stringResource(R.string.set_body_theme),
    )
    SettingLine(
        id = "themes",
        label = stringResource(R.string.themes_title),
        glyph = SettingGlyph.Brush,
        opens = SettingsFace.Themes,
        value = themeMixName(),
        body = stringResource(R.string.themes_line_body),
    )
    Caption(stringResource(R.string.settings_group_home))
    SettingLine(
        id = "wallpaper",
        label = stringResource(R.string.settings_wallpaper),
        glyph = SettingGlyph.Image,
        onClick = host.pickWallpaper,
        value = stringResource(if (wallpaper == null) R.string.settings_wallpaper_choose else R.string.settings_wallpaper_replace),
        body = stringResource(R.string.settings_wallpaper_body),
    )
    if (wallpaper != null) SettingLine(
        id = "remove-wallpaper",
        label = stringResource(R.string.settings_wallpaper_remove),
        glyph = SettingGlyph.Trash,
        onClick = { host.useBuiltInWallpaper(false) },
    )
    if (wallpaper != WallpaperSource.BuiltIn) SettingLine(
        id = "restore-wallpaper",
        label = stringResource(R.string.settings_wallpaper_restore),
        glyph = SettingGlyph.Refresh,
        onClick = { host.useBuiltInWallpaper(true) },
    )
    SettingLine(
        id = "shade",
        label = stringResource(R.string.atmo_shade),
        glyph = SettingGlyph.Shade,
        cycle = enumCycle(HeroShade.entries, shade, { stringResource(it.labelRes) }, atmosphere::setShade),
        options = HeroShade.entries.map { stringResource(it.labelRes) },
        body = stringResource(R.string.set_sub_shade) + "\n" + home,
    )
    SettingLine(
        id = "vignette",
        label = stringResource(R.string.atmo_vignette),
        glyph = SettingGlyph.Vignette,
        cycle = enumCycle(HeroVignette.entries, vignette, { stringResource(it.labelRes) }, atmosphere::setVignette),
        options = HeroVignette.entries.map { stringResource(it.labelRes) },
        body = stringResource(R.string.set_sub_vignette) + "\n" + home,
    )
    SettingLine(
        id = "logo-size",
        label = stringResource(R.string.atmo_logo_size),
        glyph = SettingGlyph.Text,
        cycle = enumCycle(LogoSize.entries, logoSize, { stringResource(it.labelRes) }, atmosphere::setLogoSize),
        options = LogoSize.entries.map { stringResource(it.labelRes) },
        body = stringResource(R.string.set_sub_logo_size) + "\n" + home,
    )
    SettingLine(
        id = "logo-motion",
        label = stringResource(R.string.atmo_logo_motion),
        glyph = SettingGlyph.Motion,
        cycle = enumCycle(LogoMotion.entries, logoMotion, { stringResource(it.labelRes) }) {
            atmosphere.setLogoMotion(it)
            host.replayLogo()
        },
        options = LogoMotion.entries.map { stringResource(it.labelRes) },
        body = stringResource(R.string.set_sub_logo_motion) + "\n" + home,
    )
    if (physicalMediaWebViewAvailable) {
        val boxOpening by store.boxOpening.collectAsStateWithLifecycle()
        SettingLine(
            id = "box-opening",
            label = stringResource(R.string.settings_box_opening),
            glyph = SettingGlyph.Card,
            toggle = boxOpening,
            onClick = { store.setBoxOpening(!boxOpening) },
            body = stringResource(R.string.settings_box_opening_body),
        )
    }
    Caption(stringResource(R.string.settings_group_sound))
    // The player's own sounds are only a step of the cycle once a folder holds them; the folder line below picks one.
    val packs = SoundPack.entries.filter { it != SoundPack.CUSTOM || soundFolder != null }
    SettingLine(
        id = "sounds",
        label = stringResource(R.string.atmo_sounds),
        glyph = SettingGlyph.Sound,
        cycle = run {
            val at = packs.indexOf(soundPack).coerceAtLeast(0)
            // Heard after the switch, in the pack just chosen: clicked before it, the old pack played over the change.
            CardCycle(stringResource(packs[at].labelRes), at, packs.size, packs.map { stringResource(it.labelRes) }) { step ->
                val next = packs[(at + step).mod(packs.size)]
                atmosphere.setSoundPack(next)
                Sfx.usePack(context, next, soundFolder)
                Sfx.preview()
            }
        },
        options = SoundPack.entries.map { stringResource(it.labelRes) },
        body = stringResource(R.string.set_sub_sounds) + "\n" + stringResource(R.string.atmo_sounds_custom_body),
    )
    SettingLine(
        id = "sound-folder",
        label = stringResource(R.string.atmo_sounds_folder),
        glyph = SettingGlyph.Folder,
        chevron = true,
        onClick = host.pickSoundFolder,
        value = soundFolder?.let { runCatching { DocumentsContract.getTreeDocumentId(it).substringAfter(':') }.getOrNull() }
            ?: stringResource(R.string.atmo_sounds_folder_none),
        body = stringResource(R.string.atmo_sounds_custom_body),
    )
    SettingLine(
        id = "music",
        label = stringResource(R.string.atmo_music),
        glyph = SettingGlyph.Music,
        toggle = music,
        onClick = { atmosphere.setMusic(!music) },
        body = stringResource(R.string.atmo_music_body),
    )
    SettingLine(
        id = "track-titles",
        label = stringResource(R.string.music_titles),
        glyph = SettingGlyph.Music,
        toggle = trackTitles,
        onClick = { atmosphere.setTrackTitles(!trackTitles) },
        body = stringResource(R.string.music_titles_body),
    )
    SettingLine(
        id = "wii-keys",
        label = stringResource(R.string.music_wii_keys),
        glyph = SettingGlyph.Music,
        chevron = true,
        onClick = host.pickWiiKeys,
        value = stringResource(if (host.wiiKeys) R.string.music_wii_keys_set else R.string.music_keys_none),
        body = stringResource(R.string.music_wii_keys_body),
    )
    SettingLine(
        id = "soundtrack",
        label = stringResource(R.string.atmo_soundtrack),
        glyph = SettingGlyph.Music,
        toggle = soundtrack,
        onClick = { atmosphere.setSoundtrack(!soundtrack) },
        body = stringResource(R.string.atmo_soundtrack_body),
    )
    SettingLine(
        id = "music-volume",
        label = stringResource(R.string.jingle_volume),
        glyph = SettingGlyph.Sound,
        cycle = CardCycle(stringResource(R.string.jingle_percent, volume), volume / 5, 0) { step ->
            atmosphere.setMusicVolume(volume + step * 5)
        },
        body = stringResource(R.string.jingle_volume_body),
    )
}

@Composable
private fun ArtworkFace(host: SettingsHost, back: () -> Unit) {
    val context = LocalContext.current
    val store = host.settingsStore
    val key by store.steamGridDbKey.collectAsStateWithLifecycle()
    val iiDbRevision by IiDb.keyRevision.collectAsStateWithLifecycle()
    val iiDbEnabled = remember(context, iiDbRevision) { IiDb.enabled(context) }
    val scrape by LibraryScrape.progress.collectAsStateWithLifecycle()
    val results by LibraryScrape.results.collectAsStateWithLifecycle()
    val jingleResult = results[ScrapeTarget.JINGLES]
    val sources by store.artSources.collectAsStateWithLifecycle()
    val mode by store.scrapeMode.collectAsStateWithLifecycle()
    val fields by store.scrapeFields.collectAsStateWithLifecycle()
    val launchBox by LaunchBoxDb.state.collectAsStateWithLifecycle()
    var pending by remember(scrape) { mutableStateOf(LibraryScrape.pending(context).takeIf { !LibraryScrape.running }.orEmpty()) }
    val scope = rememberCoroutineScope()
    val keyTitle = stringResource(R.string.settings_artwork_field)
    val keyWhere = stringResource(R.string.settings_artwork_where)
    val atmosphere = remember(context) { Atmosphere.get(context) }
    val repository by atmosphere.jingleRepo.collectAsStateWithLifecycle()
    val repoTitle = stringResource(R.string.jingle_pack)
    val repoHint = stringResource(R.string.jingle_pack_hint)
    val repoInvalid = stringResource(R.string.jingle_pack_invalid)
    val editRepo = {
        host.type(SettingsFace.JingleRepo, "jingle-repo", repository, 160, Typing(repoTitle, repoHint, paste = true, check = {
            repoInvalid.takeIf { _ -> it.isNotBlank() && jingleRepository(it) == null }
        }) {
            atmosphere.setJingleRepo(jingleRepository(it).orEmpty())
        })
    }
    val editKey = {
        host.type(SettingsFace.ArtKey, "key", key, KEY_MAX, Typing(keyTitle, keyWhere, paste = true, check = { null }) {
            store.setSteamGridDbKey(it)
        })
    }
    val iiDbTitle = stringResource(R.string.settings_iidb_key)
    val iiDbHint = stringResource(R.string.settings_iidb_key_hint)
    val iiDbInvalid = stringResource(R.string.settings_iidb_key_invalid)
    val saveIiDbError = stringResource(R.string.settings_iidb_key_failed)
    val editIiDbKey = {
        host.type(SettingsFace.IiDbKey, "iidb-key", "", 256, Typing(iiDbTitle, iiDbHint, paste = true, check = { value ->
            iiDbInvalid.takeIf { value.trim().any { it !in '!'..'~' } }
        }, masked = true) {
            if (!IiDb.setKey(context, it)) {
                android.widget.Toast.makeText(context, saveIiDbError, android.widget.Toast.LENGTH_SHORT).show()
            }
        })
    }
    val active = scrape?.takeUnless { it.finished }
    val activeJingles = active?.takeIf { it.target == ScrapeTarget.JINGLES }
    var preparingArtwork by remember { mutableStateOf(false) }
    var artworkProblem by remember { mutableStateOf<Int?>(null) }
    var resumeProblem by remember { mutableStateOf<Int?>(null) }
    var startingJingles by remember { mutableStateOf(false) }
    var jingleProblem by remember { mutableStateOf<Int?>(null) }
    val checkingJingles = startingJingles || activeJingles != null
    val jingleFailed = jingleResult?.incomplete == true
    val jingleReady = jingleResult != null && !jingleFailed && !checkingJingles && jingleProblem == null
    val blocked = !LibraryScrape.canRun(context)
    FaceHeader(stringResource(R.string.settings_page_artwork), stringResource(R.string.settings_sub_artwork), back)
    ArtworkRunLine(
        target = ScrapeTarget.LIBRARY,
        active = active,
        result = results[ScrapeTarget.LIBRARY],
        preparing = preparingArtwork,
        problem = if (blocked) R.string.settings_scrape_needs_key else artworkProblem,
        body = stringResource(R.string.set_sub_scrape) + "\n" + stringResource(R.string.settings_scrape_body),
        onClick = {
            if (blocked) editKey()
            else if (!preparingArtwork && !startingJingles && !LibraryScrape.running) {
                preparingArtwork = true
                artworkProblem = null
                scope.launch {
                    try {
                        val roms = withContext(Dispatchers.IO) { host.romsRepo.cachedOrScan() }
                        if (roms.isEmpty()) artworkProblem = R.string.library_empty_title
                        else LibraryScrape.start(context, roms)
                    } catch (cancel: kotlinx.coroutines.CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        artworkProblem = R.string.settings_library_scan_failed
                    } finally {
                        preparingArtwork = false
                    }
                }
            }
        },
    )
    if (pending.isNotEmpty() && active == null) {
        SettingLine(
            id = "resume",
            label = stringResource(R.string.settings_scrape_resume),
            glyph = SettingGlyph.Refresh,
            value = resumeProblem?.let { stringResource(it) }
                ?: pluralStringResource(R.plurals.settings_scrape_left, pending.size, pending.size),
            tone = RowTone.WARN,
            body = stringResource(R.string.settings_scrape_resume_body),
            onClick = {
                scope.launch {
                    try {
                        val roms = withContext(Dispatchers.IO) { host.romsRepo.cachedOrScan() }
                        if (LibraryScrape.resume(context, roms)) pending = emptySet()
                        else if (!LibraryScrape.running) resumeProblem = if (blocked) R.string.settings_scrape_needs_key else R.string.library_empty_title
                    } catch (cancel: kotlinx.coroutines.CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        resumeProblem = R.string.settings_library_scan_failed
                    }
                }
            },
        )
    }
    ArtworkRunLine(
        target = ScrapeTarget.SELECTION,
        active = active,
        result = results[ScrapeTarget.SELECTION],
        body = stringResource(R.string.set_sub_scrape_pick) + "\n" + stringResource(R.string.settings_scrape_pick_body),
        onClick = { if (blocked) editKey() else host.nav.open(SettingsFace.Picks, "picks") },
    )
    SettingLine(
        id = "game-art",
        label = stringResource(R.string.settings_game_art),
        glyph = SettingGlyph.Image,
        opens = SettingsFace.GameArt,
        body = stringResource(R.string.set_sub_game_art) + "\n" + stringResource(R.string.settings_game_art_body),
    )
    Caption(stringResource(R.string.jingle_group))
    SettingLine(
        id = "jingle-scrape",
        label = stringResource(when {
            checkingJingles -> R.string.jingle_checking
            jingleReady -> R.string.jingle_checked
            jingleFailed && jingleProblem == null -> R.string.jingle_retry
            else -> R.string.jingle_scrape_library
        }),
        glyph = if (jingleReady) SettingGlyph.Check else SettingGlyph.Download,
        value = when {
            activeJingles != null && activeJingles.total > 0 -> "${activeJingles.done} / ${activeJingles.total}"
            checkingJingles -> stringResource(R.string.scrape_preparing)
            jingleProblem != null -> jingleProblem?.let { stringResource(it) }
            jingleResult?.interrupted == true -> stringResource(R.string.artwork_interrupted)
            jingleReady && jingleResult.withJingles == 0 -> stringResource(R.string.jingle_none_new)
            else -> jingleResult?.let { jingleSummary(it) }
        },
        tone = when {
            checkingJingles -> RowTone.NORMAL
            jingleProblem != null || jingleFailed -> RowTone.WARN
            jingleReady -> RowTone.GOOD
            else -> RowTone.NORMAL
        },
        progress = activeJingles?.takeIf { it.total > 0 }?.let { it.done.toFloat() / it.total },
        body = stringResource(R.string.jingle_scrape_body),
        onClick = {
            if (!startingJingles && !preparingArtwork && !LibraryScrape.running) {
                startingJingles = true
                jingleProblem = null
                scope.launch {
                    try {
                        val roms = withContext(Dispatchers.IO) { host.romsRepo.cachedOrScan() }
                        if (roms.isEmpty()) jingleProblem = R.string.library_empty_title
                        else LibraryScrape.start(context, roms, ScrapeTarget.JINGLES)
                    } catch (cancel: kotlinx.coroutines.CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        jingleProblem = R.string.settings_library_scan_failed
                    } finally {
                        startingJingles = false
                    }
                }
            }
        },
    )
    SettingLine(
        id = "jingle-repo",
        label = repoTitle,
        glyph = SettingGlyph.Music,
        chevron = true,
        value = repository.ifBlank { stringResource(R.string.jingle_pack_default) },
        body = repoHint,
        onClick = editRepo,
    )
    Caption(stringResource(R.string.settings_group_sources))
    SettingLine(
        id = "sources",
        label = stringResource(R.string.settings_sources),
        glyph = SettingGlyph.List,
        opens = SettingsFace.Sources,
        value = stringResource(sources.labelRes),
        options = ArtSourceOrder.entries.map { stringResource(it.labelRes) },
        body = stringResource(R.string.set_sub_sources) + "\n" + stringResource(R.string.settings_sources_body),
    )
    SettingLine(
        id = "physical-credits",
        label = stringResource(R.string.settings_physical_credits),
        glyph = SettingGlyph.Image,
        chevron = true,
        body = stringResource(R.string.settings_physical_credits_body),
        onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(GAMETDB_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
    )
    if (sources != ArtSourceOrder.SGDB_ONLY) {
        val lb = launchBox
        SettingLine(
            id = "launchbox",
            label = stringResource(R.string.settings_launchbox),
            glyph = SettingGlyph.Database,
            value = when (lb) {
                LaunchBoxState.Missing -> stringResource(R.string.lb_missing)
                is LaunchBoxState.Downloading -> stringResource(R.string.lb_downloading, if (lb.total > 0) (lb.done * 100 / lb.total).toInt() else 0)
                is LaunchBoxState.Indexing -> stringResource(R.string.lb_indexing, lb.games)
                is LaunchBoxState.Ready -> stringResource(R.string.lb_ready, lb.games)
                is LaunchBoxState.Failed -> stringResource(R.string.lb_failed)
            },
            tone = when (lb) {
                is LaunchBoxState.Ready -> RowTone.GOOD
                is LaunchBoxState.Failed, LaunchBoxState.Missing -> RowTone.WARN
                else -> RowTone.NORMAL
            },
            progress = (lb as? LaunchBoxState.Downloading)?.let { if (it.total > 0) it.done.toFloat() / it.total else 0f },
            body = stringResource(R.string.set_sub_launchbox) + "\n" + stringResource(R.string.lb_body) +
                ((lb as? LaunchBoxState.Failed)?.let { "\n" + it.reason } ?: ""),
            onClick = { LaunchBoxDb.update(context) },
        )
    }
    if (sources != ArtSourceOrder.LAUNCHBOX_ONLY) {
        SettingLine(
            id = "sgdb-account",
            label = stringResource(R.string.open_steamgriddb),
            glyph = SettingGlyph.Database,
            chevron = true,
            onClick = {
                if (!host.openUrl(SteamGridDb.API_KEY_URL)) {
                    android.widget.Toast.makeText(context, R.string.open_steamgriddb_failed, android.widget.Toast.LENGTH_SHORT).show()
                }
            },
        )
        SettingLine(
            id = "key",
            label = keyTitle,
            glyph = SettingGlyph.Key,
            chevron = true,
            value = if (key.isBlank()) stringResource(R.string.settings_artwork_fallback_off) else "••••" + key.takeLast(4),
            tone = if (key.isBlank()) RowTone.WARN else RowTone.NORMAL,
            body = stringResource(R.string.settings_artwork_body) + "\n" + keyWhere,
            onClick = editKey,
        )
    }
    SettingLine(
        id = "iidb-key",
        label = iiDbTitle,
        glyph = SettingGlyph.Key,
        chevron = true,
        value = stringResource(if (iiDbEnabled) R.string.settings_iidb_enabled else R.string.settings_artwork_fallback_off),
        body = stringResource(R.string.settings_iidb_body),
        onClick = editIiDbKey,
    )
    SettingLine(
        id = "iidb-source",
        label = stringResource(R.string.settings_iidb_source),
        glyph = SettingGlyph.Database,
        chevron = true,
        onClick = { host.openUrl("https://iidb.iisu.network/") },
    )
    Caption(stringResource(R.string.settings_group_fetch))
    SettingLine(
        id = "fields",
        label = stringResource(R.string.settings_scrape_fields),
        glyph = SettingGlyph.List,
        opens = SettingsFace.Fields,
        value = if (mode == ScrapeMode.ALL) stringResource(R.string.scrape_fields_all) else
            "${appCatalogue.scrapeFields.count { it in fields }} / ${appCatalogue.scrapeFields.size}",
        body = stringResource(R.string.set_sub_fields) + "\n" + stringResource(R.string.settings_scrape_fields_body),
    )
    SettingLine(
        id = "mode",
        label = stringResource(R.string.settings_scrape_mode),
        glyph = SettingGlyph.Mode,
        cycle = enumCycle(ScrapeMode.entries, mode, { stringResource(it.labelRes) }, store::setScrapeMode),
        options = ScrapeMode.entries.map { stringResource(it.labelRes) },
        body = stringResource(R.string.set_sub_mode) + "\n" + stringResource(R.string.settings_scrape_mode_body),
    )
}

@Composable
private fun SourcesFace(host: SettingsHost, back: () -> Unit) {
    val sources by host.settingsStore.artSources.collectAsStateWithLifecycle()
    ChoiceFace(
        title = stringResource(R.string.settings_sources),
        body = stringResource(R.string.settings_sources_body),
        options = ArtSourceOrder.entries,
        selected = sources,
        label = { stringResource(it.labelRes) },
        glyph = SettingGlyph.List,
        onBack = back,
    ) {
        host.settingsStore.setArtSources(it)
        host.back()
    }
}

@Composable
private fun FieldsFace(host: SettingsHost, back: () -> Unit) {
    val fields by host.settingsStore.scrapeFields.collectAsStateWithLifecycle()
    FaceHeader(stringResource(R.string.settings_scrape_fields), stringResource(R.string.set_sub_fields), back)
    appCatalogue.scrapeFields.forEachIndexed { i, f ->
        val on = f in fields
        SettingLine(
            id = "field-${f.name}",
            label = stringResource(f.labelRes),
            glyph = SettingGlyph.Check,
            first = i == 0,
            toggle = on,
            onClick = { host.settingsStore.setScrapeFields(if (on) fields - f else fields + f) },
            body = stringResource(R.string.settings_scrape_fields_body),
        )
    }
}

/** Games to scrape now, ticked with A; the line under the list starts the pass on them. */
@Composable
private fun ColumnScope.PicksFace(host: SettingsHost, back: () -> Unit) {
    val context = LocalContext.current
    val scrape by LibraryScrape.progress.collectAsStateWithLifecycle()
    val games = rememberGames(host)
    var picked by remember { mutableStateOf(setOf<String>()) }
    var selected by remember { mutableIntStateOf(0) }
    val toggle = { i: Int ->
        games.getOrNull(i)?.uri?.toString()?.let { picked = if (it in picked) picked - it else picked + it }
        Unit
    }
    FaceHeader(stringResource(R.string.settings_scrape_pick), stringResource(R.string.settings_scrape_pick_body), back)
    GameList(host, games, selected, { selected = it }, onActivate = { Sfx.toggle(); toggle(selected) }, trailing = { rom ->
        LineToggle(rom.uri.toString() in picked)
    }) { i -> selected = i; toggle(i) }
    SettingLine(
        id = "start",
        label = stringResource(R.string.scrape_pick_start, picked.size),
        glyph = SettingGlyph.Download,
        blocked = picked.isEmpty() || scrape?.finished == false,
        onClick = {
            if (LibraryScrape.start(context, games.filter { it.uri.toString() in picked }, ScrapeTarget.SELECTION)) {
                host.back()
            }
        },
    )
}

/** Every game, cover and name, for picking whose artwork to change; the picker opens over the screen. */
@Composable
private fun ColumnScope.GameArtFace(host: SettingsHost, back: () -> Unit) {
    val games = rememberGames(host)
    var selected by remember { mutableIntStateOf(0) }
    FaceHeader(stringResource(R.string.settings_game_art), stringResource(R.string.settings_game_art_body), back)
    GameList(host, games, selected, { selected = it }, onActivate = { games.getOrNull(selected)?.let { host.artFor = it } }) { i ->
        if (i == selected) games.getOrNull(i)?.let { host.artFor = it } else selected = i
    }
}

@Composable
private fun rememberGames(host: SettingsHost): List<Rom> {
    var games by remember { mutableStateOf<List<Rom>>(emptyList()) }
    LaunchedEffect(Unit) {
        games = withContext(Dispatchers.IO) {
            runCatching { host.romsRepo.cachedOrScan() }.getOrDefault(emptyList()).sortedBy { it.displayName.lowercase() }
        }
    }
    return games
}

/** A lazy list the pad walks by itself, of the plate's height whether loaded or not, so the plate never jumps. */
@Composable
private fun GameList(
    host: SettingsHost,
    games: List<Rom>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onActivate: () -> Unit,
    trailing: (@Composable (Rom) -> Unit)? = null,
    onTap: (Int) -> Unit,
) {
    val lines = LocalLines.current ?: return
    val state = rememberLazyListState()
    val shape = RoundedCornerShape(PopupTokens.itemCorner)
    val owner = rememberListNavOwner(state, games.size, selected, onSelect, onActivate = onActivate, margin = 40.dp)
    RingFollowsScroll(owner) { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
    val body = stringResource(R.string.settings_game_art_body)
    LaunchedEffect(selected, games.size, owner.focused) {
        val rom = games.getOrNull(selected) ?: return@LaunchedEffect
        if (owner.focused) host.focus.show(lines.face, RowInfo(rom.displayName, rom.console.label, body, glyph = SettingGlyph.Image))
    }
    LazyColumn(
        state = state,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = eu.emufii.app.ui.nav.RING_ROOM),
        modifier = Modifier
            .fillMaxWidth()
            .height(LIST_HEIGHT)
            .ringWindow()
            .scrollFade(state)
            .navTarget(owner = owner, preferred = true, enabled = lines.live && games.isNotEmpty(), shape = shape, ringWidth = 3.dp)
    ) {
        items(games.size, key = { games[it].uri.toString() }) { i ->
            val rom = games[i]
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(GAME_ROW)
                    .navItem(owner, i)
                    .focusProperties { canFocus = false }
                    .clip(shape)
                    .background(wellInk())
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CoverArt(rom, Modifier.size(32.dp), shape = RoundedCornerShape(7.dp), initialsSize = 11.sp)
                Column(Modifier.weight(1f).tap { onTap(i) }) {
                    Text(rom.displayName, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(rom.console.label, fontSize = 11.5.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                trailing?.invoke(rom)
            }
        }
    }
}

@Composable
private fun SystemFace(host: SettingsHost, back: () -> Unit) {
    val context = host.context
    val store = host.settingsStore
    val language by store.language.collectAsStateWithLifecycle()
    val secondScreenOn by store.secondScreen.collectAsStateWithLifecycle()
    val nowPlayingOn by store.nowPlaying.collectAsStateWithLifecycle()
    val display by rememberPresentationDisplay()
    var logCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { logCount = CrashLogger.getCrashLogs().size }
    // Asked at composition, not cached: the player may just have granted it in Android settings.
    val allowed = Notifications.allowed(context)
    val lifecycle by androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val home = remember(lifecycle) { eu.emufii.app.settings.HomeRole.held(context) }
    FaceHeader(stringResource(R.string.settings_page_system), stringResource(R.string.settings_sub_system), back)
    SettingLine(
        id = "language",
        label = stringResource(R.string.settings_language),
        glyph = SettingGlyph.Globe,
        opens = SettingsFace.Language,
        first = true,
        value = stringResource(language.labelRes),
        options = AppLanguage.entries.map { stringResource(it.labelRes) },
        body = stringResource(R.string.set_sub_language) + "\n" + stringResource(R.string.set_body_language),
    )
    SettingLine(
        id = "notify-android",
        label = stringResource(R.string.settings_notifications),
        glyph = SettingGlyph.Bell,
        chevron = true,
        value = stringResource(if (allowed) R.string.settings_notify_allowed else R.string.settings_notify_blocked),
        tone = if (allowed) RowTone.GOOD else RowTone.WARN,
        body = stringResource(R.string.set_sub_notify_android) + "\n" + stringResource(R.string.settings_notifications_note),
        onClick = {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                )
            }
        },
    )
    SettingLine(
        id = "home-screen",
        label = stringResource(R.string.settings_home_screen),
        glyph = SettingGlyph.Handheld,
        chevron = true,
        value = stringResource(if (home) R.string.settings_home_screen_on else R.string.settings_home_screen_off),
        tone = if (home) RowTone.GOOD else RowTone.NORMAL,
        body = stringResource(R.string.set_sub_home_screen) + "\n" + stringResource(R.string.settings_home_screen_note),
        onClick = { eu.emufii.app.settings.HomeRole.ask(context) },
    )
    AccessLines(context, lifecycle)
    Caption(stringResource(R.string.settings_second_screen))
    SettingLine(
        id = "second-screen",
        label = stringResource(R.string.settings_second_screen_switch),
        glyph = SettingGlyph.Screen,
        toggle = secondScreenOn,
        onClick = { store.setSecondScreen(!secondScreenOn) },
        sub = display?.name ?: stringResource(R.string.settings_second_screen_absent),
        body = stringResource(R.string.settings_second_screen_note),
    )
    SettingLine(
        id = "now-playing",
        label = stringResource(R.string.settings_now_playing),
        glyph = SettingGlyph.Gamepad,
        toggle = nowPlayingOn,
        blocked = display == null || !secondScreenOn,
        onClick = { store.setNowPlaying(!nowPlayingOn) },
        body = stringResource(R.string.set_sub_now_playing) + "\n" + stringResource(R.string.settings_now_playing_body),
    )
    Caption(stringResource(R.string.settings_group_help))
    SettingLine(
        id = "report",
        label = stringResource(R.string.crash_logs_report_issue),
        glyph = SettingGlyph.Flag,
        chevron = true,
        body = stringResource(if (CrashReporting.available) R.string.report_in_app else R.string.set_sub_report),
        onClick = {
            if (CrashReporting.available) host.reporting = true
            else host.openUrl(context.getString(R.string.crash_logs_report_issue_url))
        },
    )
    SettingLine(
        id = "logs",
        label = stringResource(R.string.settings_page_crash_logs),
        glyph = SettingGlyph.Bug,
        opens = SettingsFace.Logs,
        value = if (logCount > 0) pluralStringResource(R.plurals.set_crash_count, logCount, logCount) else stringResource(R.string.settings_pill_none),
        body = stringResource(R.string.settings_sub_crash_logs) + "\n" + stringResource(R.string.crash_logs_description),
    )
    Caption(stringResource(R.string.settings_group_danger))
    SettingLine(
        id = "reset",
        label = stringResource(R.string.profile_reset),
        glyph = SettingGlyph.Trash,
        opens = SettingsFace.Reset,
        tone = RowTone.DANGER,
        body = stringResource(R.string.set_sub_reset) + "\n" + stringResource(R.string.profile_reset_confirm),
    )
}

/** The special accesses only the notch and the first session used to ask for; read again on every resume. */
@Composable
private fun AccessLines(context: android.content.Context, lifecycle: androidx.lifecycle.Lifecycle.State) {
    val listener = remember(lifecycle) { eu.emufii.app.notify.SystemNotes.allowed(context) }
    val brightness = remember(lifecycle) { Settings.System.canWrite(context) }
    val battery = remember(lifecycle) { eu.emufii.app.settings.BatteryAsk.exempt(context) }
    val allowed = stringResource(R.string.settings_access_allowed)
    val todo = stringResource(R.string.settings_access_todo)
    val open: (Intent) -> Unit = { intent -> runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    Caption(stringResource(R.string.settings_sec_access))
    SettingLine(
        id = "notes-access",
        label = stringResource(R.string.settings_listener_row),
        glyph = SettingGlyph.Bell,
        chevron = true,
        value = if (listener) allowed else todo,
        tone = if (listener) RowTone.GOOD else RowTone.NORMAL,
        body = stringResource(R.string.settings_listener_body) +
            if (!listener && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) "\n" + stringResource(R.string.settings_restricted_note) else "",
        onClick = { open(eu.emufii.app.notify.SystemNotes.allowIntent(context)) },
    )
    SettingLine(
        id = "brightness-access",
        label = stringResource(R.string.settings_brightness_row),
        glyph = SettingGlyph.Sun,
        chevron = true,
        value = if (brightness) allowed else todo,
        tone = if (brightness) RowTone.GOOD else RowTone.NORMAL,
        body = stringResource(R.string.settings_brightness_body),
        onClick = { open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}"))) },
    )
    SettingLine(
        id = "battery",
        label = stringResource(R.string.settings_battery_row),
        glyph = SettingGlyph.Battery,
        chevron = true,
        value = stringResource(if (battery) R.string.settings_battery_exempt else R.string.settings_battery_on),
        tone = if (battery) RowTone.GOOD else RowTone.NORMAL,
        body = stringResource(R.string.settings_battery_body),
        onClick = {
            // Android only offers the request while optimised; once excluded, giving it back is in its own list.
            if (battery) open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            else {
                eu.emufii.app.settings.BatteryAsk.markAsked(context)
                open(eu.emufii.app.settings.BatteryAsk.intent(context))
            }
        },
    )
}

@Composable
private fun LanguageFace(host: SettingsHost, back: () -> Unit) {
    val language by host.settingsStore.language.collectAsStateWithLifecycle()
    val moving = eu.emufii.app.ui.rememberAnimationsEnabled()
    ChoiceFace(
        title = stringResource(R.string.settings_language),
        body = stringResource(R.string.set_body_language),
        options = AppLanguage.entries,
        selected = language,
        label = { stringResource(it.labelRes) },
        glyph = SettingGlyph.Globe,
        onBack = back,
    ) {
        host.back()
        if (it != language) {
            val activity = host.context as? android.app.Activity
            if (activity != null) eu.emufii.app.ui.ScreenFade.language(activity, moving, host.settingsStore, it)
            else host.settingsStore.setLanguage(it)
        }
    }
}

@Composable
private fun LogsFace(host: SettingsHost, back: () -> Unit) {
    var logs by remember { mutableStateOf<List<CrashLog>?>(null) }
    LaunchedEffect(host.crashShown) { if (host.crashShown == null) logs = CrashLogger.getCrashLogs() }
    val format = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    val list = logs.orEmpty()
    FaceHeader(stringResource(R.string.settings_page_crash_logs), stringResource(R.string.crash_logs_description), back)
    if (CrashReporting.available) {
        var enabled by remember { mutableStateOf(CrashReporting.enabled) }
        SettingLine(
            id = "auto-reports",
            label = stringResource(R.string.crash_logs_send),
            glyph = SettingGlyph.Flag,
            first = true,
            toggle = enabled,
            body = stringResource(R.string.crash_logs_send_note),
            onClick = {
                CrashReporting.setEnabled(host.context, !enabled)
                enabled = CrashReporting.enabled
            },
        )
    }
    if (logs != null && list.isEmpty()) {
        PlateNote(stringResource(R.string.crash_logs_empty_title) + ". " + stringResource(R.string.crash_logs_empty_description))
    }
    list.forEachIndexed { i, log ->
        SettingLine(
            id = "log-${log.fileName}",
            label = format.format(Date(log.timestamp)),
            glyph = SettingGlyph.Bug,
            first = i == 0 && !CrashReporting.available,
            chevron = true,
            sub = log.preview,
            body = log.preview,
            onClick = { host.crashShown = log },
        )
    }
    SettingLine(
        id = "clear",
        label = stringResource(R.string.crash_logs_clear_all),
        glyph = SettingGlyph.Trash,
        tone = RowTone.DANGER,
        first = !CrashReporting.available && list.isEmpty() && logs != null && !BuildConfig.DEBUG,
        blocked = list.isEmpty(),
        opens = SettingsFace.LogsClear,
        chevron = false,
    )
    if (BuildConfig.DEBUG) {
        SettingLine(
            id = "test-crash",
            label = stringResource(R.string.crash_logs_test_crash),
            glyph = SettingGlyph.Flag,
            tone = RowTone.DANGER,
            first = !CrashReporting.available && list.isEmpty() && logs != null,
            onClick = { throw RuntimeException("Test crash from the settings") },
        )
    }
}

@Composable
private fun LogsClearFace(host: SettingsHost, back: () -> Unit) {
    val scope = rememberCoroutineScope()
    var count by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { count = CrashLogger.getCrashLogs().size }
    ConfirmFace(
        title = stringResource(R.string.crash_logs_clear_all_dialog_title),
        body = stringResource(R.string.crash_logs_clear_all_dialog_message, count),
        confirm = stringResource(R.string.crash_logs_clear_all),
        glyph = SettingGlyph.Trash,
        onBack = back,
    ) {
        scope.launch {
            CrashLogger.clearAllCrashLogs()
            host.back()
        }
    }
}

@Composable
private fun AboutFace(host: SettingsHost, back: () -> Unit) {
    val context = LocalContext.current
    val updates = remember(context) { eu.emufii.app.update.AppUpdates.get(context) }
    FaceHeader(stringResource(R.string.settings_page_about), stringResource(R.string.settings_sub_about), back)
    PlateNote(stringResource(R.string.settings_about_body))
    FactLine(stringResource(R.string.settings_about_version), BuildConfig.VERSION_NAME, SettingGlyph.Tag)
    FactLine(stringResource(R.string.settings_about_fact_build), BuildConfig.VERSION_CODE.toString(), SettingGlyph.Tag)
    SettingLine(
        id = "emufii-licence",
        label = stringResource(R.string.settings_about_fact_licence),
        value = stringResource(R.string.settings_about_licence_value),
        glyph = SettingGlyph.Scale,
        body = stringResource(R.string.about_redistribution),
        showBody = true,
        chevron = true,
        onClick = { host.noticeShown = emufiiLicence },
    )
    FactLine(stringResource(R.string.source_offer_fact), SOURCE_OFFER_CONTACT, SettingGlyph.Scale, sub = stringResource(R.string.source_offer_fact_sub))
    SourceDownloadLines(host::openUrl)
    Rule()
    if (updates != null) {
        SettingLine(
            id = "app-update",
            label = stringResource(R.string.self_update_check),
            glyph = SettingGlyph.Refresh,
            first = true,
            onClick = { updates.check() },
        )
        updates.access?.let { access -> PreviewAccessLine(host, access, updates::previewAccessChanged) }
    }
    SettingLine(
        id = "discord",
        label = stringResource(R.string.settings_about_discord),
        glyph = SettingGlyph.Chat,
        first = updates == null,
        chevron = true,
        sub = stringResource(R.string.set_sub_discord),
        onClick = { host.openUrl(DISCORD_URL) },
    )
    SettingLine(
        id = "kofi",
        label = stringResource(R.string.settings_about_kofi),
        glyph = SettingGlyph.Heart,
        chevron = true,
        sub = stringResource(R.string.set_sub_kofi),
        onClick = { host.openUrl(KOFI_URL) },
    )
    SettingLine(
        id = "credits",
        label = stringResource(R.string.settings_credits),
        glyph = SettingGlyph.List,
        opens = SettingsFace.Credits,
        sub = stringResource(R.string.set_sub_credits),
    )
}

@Composable
private fun PreviewAccessLine(host: SettingsHost, access: PreviewAccess, onSaved: () -> Unit) {
    val scope = LocalLifecycleOwner.current.lifecycleScope
    val saved by access.saved.collectAsStateWithLifecycle()
    val title = stringResource(R.string.preview_access_title)
    val hint = stringResource(R.string.preview_access_hint)
    val invalid = stringResource(R.string.settings_iidb_key_invalid)
    val failed = stringResource(R.string.preview_access_failed)
    SettingLine(
        id = "preview-access",
        label = title,
        glyph = SettingGlyph.Key,
        value = stringResource(if (saved) R.string.jingle_saved else R.string.ra_set_not_set),
        chevron = true,
        body = hint,
        onClick = {
            val editor = Typing(title, hint, paste = true, check = { value ->
                invalid.takeIf { value.length > PREVIEW_TOKEN_MAX || value.any { it !in '!'..'~' } }
            }, masked = true) { value ->
                scope.launch {
                    if (!withContext(Dispatchers.IO) { access.write(value) }) {
                        eu.emufii.app.ui.notify.Notices.error(failed)
                    } else {
                        onSaved()
                    }
                }
            }
            host.type(SettingsFace.PreviewAccess, "preview-access", "", PREVIEW_TOKEN_MAX + 1, editor)
        },
    )
}

/** Text typed on the panel's keyboard; Paste first for what is better copied than typed (a key, an address). */
@Composable
private fun TypingFace(host: SettingsHost) {
    val lines = LocalLines.current ?: return
    val typing = host.typing ?: return
    val entry = host.entry
    val clipboard = LocalClipboardManager.current
    val problem = typing.check(entry.text)
    NameFace(
        entry = entry,
        enabled = lines.live,
        onDone = { host.saveTyping() },
        title = typing.title,
        hint = problem ?: typing.hint,
        masked = typing.masked,
        hintInk = if (problem != null) WARN_INK else MaterialTheme.colorScheme.onSurfaceVariant,
        beforeKeys = {
            if (typing.paste) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.weight(1f)) {
                    SettingLine(
                        id = "paste",
                        label = stringResource(R.string.settings_entry_paste),
                        glyph = SettingGlyph.List,
                        onClick = { clipboard.getText()?.text?.let { entry.paste(it) } },
                    )
                }
                Box(Modifier.weight(1f)) {
                    SettingLine(
                        id = "clear",
                        label = stringResource(R.string.settings_entry_clear),
                        glyph = SettingGlyph.Trash,
                        onClick = { entry.clear() },
                    )
                }
            }
        },
    )
}

/** A choice between a few values that each cost something to apply: listed, the current one ticked, A picks it. */
@Composable
private fun <T> ChoiceFace(
    title: String,
    body: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    glyph: SettingGlyph,
    onBack: () -> Unit,
    onPick: (T) -> Unit,
) {
    val tick = accentUi()
    FaceHeader(title, null, onBack)
    PlateNote(body)
    options.forEachIndexed { i, option ->
        val current = option == selected
        SettingLine(
            id = "choice-$i",
            label = label(option),
            glyph = glyph,
            first = current,
            body = body,
            leading = { Canvas(Modifier.size(16.dp)) { if (current) drawTick(tick) } },
            onClick = { onPick(option) },
        )
    }
}

/** What cannot be undone, or should not be done lightly: what happens, Cancel first, then the act itself. */
@Composable
internal fun ConfirmFace(
    title: String,
    body: String,
    confirm: String,
    glyph: SettingGlyph,
    onBack: () -> Unit,
    danger: Boolean = true,
    onConfirm: () -> Unit,
) {
    FaceHeader(title, null, onBack)
    PlateNote(body)
    SettingLine(
        id = "cancel",
        label = stringResource(R.string.friends_cancel),
        glyph = glyph,
        first = true,
        body = body,
        leading = {
            val ink = MaterialTheme.colorScheme.onSurfaceVariant
            Canvas(Modifier.size(14.dp)) {
                val u = size.width / 24f
                drawLine(ink, Offset(15f * u, 5f * u), Offset(8f * u, 12f * u), strokeWidth = 2.6f * u, cap = StrokeCap.Round)
                drawLine(ink, Offset(8f * u, 12f * u), Offset(15f * u, 19f * u), strokeWidth = 2.6f * u, cap = StrokeCap.Round)
            }
        },
        onClick = onBack,
    )
    SettingLine(
        id = "confirm",
        label = confirm,
        glyph = glyph,
        tone = if (danger) RowTone.DANGER else RowTone.NORMAL,
        body = body,
        onClick = onConfirm,
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawTick(color: androidx.compose.ui.graphics.Color) {
    val u = size.width / 24f
    val path = androidx.compose.ui.graphics.Path().apply {
        moveTo(5f * u, 12.5f * u)
        lineTo(10f * u, 17.5f * u)
        lineTo(19f * u, 7f * u)
    }
    drawPath(path, color, style = androidx.compose.ui.graphics.drawscope.Stroke(3f * u, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
}

@Composable
private fun <T> enumCycle(entries: List<T>, current: T, label: @Composable (T) -> String, set: (T) -> Unit): CardCycle {
    val at = entries.indexOf(current).coerceAtLeast(0)
    return CardCycle(label(current), at, entries.size.takeIf { it <= MAX_DOTS } ?: 0, entries.map { label(it) }) { step ->
        Sfx.click()
        set(entries[(at + step).mod(entries.size)])
    }
}

@Composable
internal fun Fact(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 4.dp))
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ArtworkRunLine(
    target: ScrapeTarget,
    active: ScrapeProgress?,
    result: ScrapeProgress?,
    body: String,
    preparing: Boolean = false,
    problem: Int? = null,
    onClick: () -> Unit,
) {
    val selection = target == ScrapeTarget.SELECTION
    val current = active?.takeIf { it.target == target }
    val busy = preparing || current != null
    val failed = problem != null || result?.incomplete == true
    val complete = !busy && result != null
    SettingLine(
        id = if (selection) "picks" else "scrape",
        label = stringResource(when {
            busy -> if (selection) R.string.artwork_selection_running else R.string.artwork_running
            complete && failed -> R.string.artwork_incomplete
            complete -> if (selection) R.string.artwork_selection_done else R.string.artwork_done
            selection -> R.string.settings_scrape_pick
            else -> R.string.library_scrape
        }),
        glyph = if (complete && !failed) SettingGlyph.Check else SettingGlyph.Download,
        first = !selection,
        chevron = selection && !busy,
        value = when {
            current?.waitingForLaunchBox == true -> stringResource(R.string.settings_launchbox)
            current != null && current.total > 0 -> "${current.done} / ${current.total}"
            busy -> stringResource(R.string.scrape_preparing)
            problem != null -> stringResource(problem)
            result?.interrupted == true -> stringResource(R.string.artwork_interrupted)
            result != null && result.artworkErrors > 0 -> stringResource(R.string.artwork_failed_games, result.artworkErrors)
            result != null && (result.jingleErrors > 0 || result.jinglePackFailed) -> jingleSummary(result)
            result != null && result.withImages > 0 -> pluralStringResource(R.plurals.artwork_games_with_images, result.withImages, result.withImages)
            result != null && result.total == 0 -> stringResource(R.string.scrape_nothing_missing)
            result != null -> pluralStringResource(R.plurals.artwork_games_checked, result.total, result.total)
            else -> null
        },
        tone = when {
            busy -> RowTone.NORMAL
            failed -> RowTone.WARN
            complete -> RowTone.GOOD
            else -> RowTone.NORMAL
        },
        progress = current?.takeIf { it.total > 0 }?.let { it.done.toFloat() / it.total },
        body = body,
        onClick = onClick,
    )
}

@Composable
internal fun jingleSummary(progress: ScrapeProgress): String? {
    val count = progress.withJingles
    val summary = when {
        count == null -> null
        progress.jingleErrors > 0 -> stringResource(R.string.jingle_summary_errors, count, progress.jingleErrors)
        else -> stringResource(R.string.jingle_summary, count)
    }
    val packError = if (progress.jinglePackFailed) stringResource(R.string.jingle_pack_failed) else null
    val interrupted = if (progress.interrupted) stringResource(R.string.artwork_interrupted) else null
    return listOfNotNull(summary, packError, interrupted).joinToString(" · ").ifEmpty { null }
}

@Composable
internal fun scrapeSummary(progress: ScrapeProgress): String {
    if (progress.artworkErrors > 0) return stringResource(R.string.artwork_failed_games, progress.artworkErrors)
    val jingles = jingleSummary(progress)
    val banners = pluralStringResource(R.plurals.scrape_banners, progress.withHero, progress.withHero)
    return when {
        jingles == null -> banners
        progress.withHero == 0 -> jingles
        else -> "$banners · $jingles"
    }
}

private const val DISCORD_URL = "https://discord.gg/emufii"

private const val KOFI_URL = "https://ko-fi.com/emufii"

private const val GAMETDB_URL = "https://www.gametdb.com"

private const val MAX_DOTS = 6
private const val KEY_MAX = 64
private const val PREVIEW_TOKEN_MAX = 256
private val LIST_HEIGHT = 250.dp
private val GAME_ROW = 46.dp

internal val AppLanguage.labelRes: Int
    get() = when (this) {
        AppLanguage.SYSTEM -> R.string.settings_language_system
        AppLanguage.FRENCH -> R.string.settings_language_fr
        AppLanguage.ENGLISH -> R.string.settings_language_en
    }

internal val HeroShade.labelRes: Int
    get() = when (this) {
        HeroShade.NONE -> R.string.atmo_shade_none
        HeroShade.SOFT -> R.string.atmo_shade_soft
        HeroShade.NORMAL -> R.string.atmo_normal
        HeroShade.DEEP -> R.string.atmo_shade_deep
    }

internal val HeroVignette.labelRes: Int
    get() = when (this) {
        HeroVignette.OFF -> R.string.atmo_off
        HeroVignette.LIGHT -> R.string.atmo_vignette_light
        HeroVignette.STRONG -> R.string.atmo_vignette_strong
    }

internal val LogoSize.labelRes: Int
    get() = when (this) {
        LogoSize.SMALL -> R.string.atmo_size_small
        LogoSize.NORMAL -> R.string.atmo_normal
        LogoSize.LARGE -> R.string.atmo_size_large
    }

internal val LogoMotion.labelRes: Int
    get() = when (this) {
        LogoMotion.FADE -> R.string.atmo_motion_fade
        LogoMotion.RISE -> R.string.atmo_motion_rise
        LogoMotion.ZOOM -> R.string.atmo_motion_zoom
        LogoMotion.NONE -> R.string.atmo_motion_none
    }

internal val SoundPack.labelRes: Int
    get() = when (this) {
        SoundPack.CLASSIC -> R.string.atmo_sounds_classic
        SoundPack.SOFT -> R.string.atmo_sounds_soft
        SoundPack.BRIGHT -> R.string.atmo_sounds_bright
        SoundPack.CUSTOM -> R.string.atmo_sounds_custom
        SoundPack.OFF -> R.string.atmo_off
    }

internal val ArtSourceOrder.labelRes: Int
    get() = when (this) {
        ArtSourceOrder.SGDB_THEN_LAUNCHBOX -> R.string.src_sgdb_then_lb
        ArtSourceOrder.LAUNCHBOX_THEN_SGDB -> R.string.src_lb_then_sgdb
        ArtSourceOrder.SGDB_ONLY -> R.string.src_sgdb_only
        ArtSourceOrder.LAUNCHBOX_ONLY -> R.string.src_lb_only
    }

internal val ScrapeMode.labelRes: Int
    get() = when (this) {
        ScrapeMode.MISSING -> R.string.mode_missing
        ScrapeMode.SELECTED -> R.string.mode_selected
        ScrapeMode.ALL -> R.string.mode_all
    }

internal val ScrapeField.labelRes: Int
    get() = when (this) {
        ScrapeField.ICON -> R.string.media_tab_icon
        ScrapeField.HERO -> R.string.media_tab_hero
        ScrapeField.LOGO -> R.string.media_tab_logo
        ScrapeField.DESCRIPTION -> R.string.info_description
        ScrapeField.GENRE -> R.string.info_genre
        ScrapeField.RELEASED -> R.string.info_released
        ScrapeField.DEVELOPER -> R.string.info_developer
        ScrapeField.PUBLISHER -> R.string.info_publisher
        ScrapeField.SCREENSHOTS -> R.string.info_screenshots
        ScrapeField.VIDEO -> R.string.info_video
        ScrapeField.JINGLE -> R.string.jingle_group
    }
