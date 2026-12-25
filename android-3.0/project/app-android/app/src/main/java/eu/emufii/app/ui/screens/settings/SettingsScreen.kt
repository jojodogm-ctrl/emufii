package eu.emufii.app.ui.screens.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.azahar.AzaharLauncher
import eu.emufii.app.compat.LocalCompatDb
import eu.emufii.app.crashlogger.CrashLog
import eu.emufii.app.crashlogger.CrashLogger
import eu.emufii.app.handoff.LaunchServiceState
import eu.emufii.app.library.HiddenRoms
import eu.emufii.app.library.Rom
import eu.emufii.app.library.RomsRepository
import eu.emufii.app.profile.DiscordAccount
import eu.emufii.app.profile.FriendStore
import eu.emufii.app.profile.Profile
import eu.emufii.app.profile.ProfileStore
import eu.emufii.app.ps2.Ps2NetworkProfile
import eu.emufii.app.psp.PpssppConfigStore
import eu.emufii.app.secondscreen.PanelMark
import eu.emufii.app.secondscreen.SecondScreen
import eu.emufii.app.secondscreen.SecondScreenModel
import eu.emufii.app.settings.Atmosphere
import eu.emufii.app.settings.SettingsStore
import eu.emufii.app.settings.SoundPack
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import eu.emufii.app.ui.PageArt
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.beat
import eu.emufii.app.ui.components.IconPickerDialog
import eu.emufii.app.ui.components.crashlogs.CrashLogsDetailView
import eu.emufii.app.ui.dual.DualPanel
import eu.emufii.app.ui.dual.dualScreen
import eu.emufii.app.ui.sky.HomePictureFace
import eu.emufii.app.ui.sky.HomePictureVeil
import eu.emufii.app.ui.sky.MenuRoom
import eu.emufii.app.ui.sky.PANEL_STATUS_CLEAR
import eu.emufii.app.ui.sky.PanelStatusBox
import eu.emufii.app.ui.sky.homePicture
import eu.emufii.app.ui.sky.railMargin
import eu.emufii.app.ui.nav.Nav
import eu.emufii.app.ui.nav.NavBack
import eu.emufii.app.ui.nav.NavBumpers
import eu.emufii.app.ui.nav.NavKey
import eu.emufii.app.ui.nav.NavShortcut
import eu.emufii.app.ui.screens.library.GAME_CARD_WIDTH
import eu.emufii.app.ui.screens.library.NameEntry
import eu.emufii.app.ui.screens.library.ShelfRoom
import eu.emufii.app.ui.screens.library.coverTone
import eu.emufii.app.ui.sky.LocalShellPadding
import eu.emufii.app.ui.sky.LocalSkyLayout
import eu.emufii.app.ui.sky.SettingsExitBackdrop
import eu.emufii.app.wg.WgKeys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds

/** A face the settings open on, wherever they were left: Emufii Online from the profile popup, the library from the shelf's add slot. */
object SettingsDeepLink {
    private val _face = kotlinx.coroutines.flow.MutableStateFlow<SettingsFace?>(null)
    internal val face: kotlinx.coroutines.flow.StateFlow<SettingsFace?> = _face

    fun openProfile() {
        _face.value = SettingsFace.Profile
    }

    fun openOnline() {
        _face.value = SettingsFace.Online
    }

    fun openLibrary() {
        _face.value = SettingsFace.Library
    }

    fun openGameArt() {
        _face.value = SettingsFace.AssetGamePicker
    }

    internal fun consume() {
        _face.value = null
    }
}

/** Text typed on the panel's keyboard for one setting: what it is, what is wrong with it, what saving does. */
internal class Typing(
    val title: String,
    val hint: String,
    val paste: Boolean,
    val check: (String) -> String?,
    val masked: Boolean = false,
    val save: (String) -> Unit,
)

/**
 * What every face reads and does, held by the screen: the pickers live here so their result never lands in a face
 * that has left, and in the activity's composition, the panel's window having none of its own.
 */
@Stable
internal class SettingsHost(
    val context: Context,
    val settingsStore: SettingsStore,
    val romsRepo: RomsRepository,
    val nav: SettingsNav,
    val entry: NameEntry,
    val discord: DiscordAccount,
    val focus: SettingsFocus,
    initial: Profile,
) {
    val consoles = ConsoleMenu()
    var profile by mutableStateOf(initial)
    var name by mutableStateOf("")
    var photoError by mutableStateOf<String?>(null)
    var bannerError by mutableStateOf<String?>(null)
    var typing by mutableStateOf<Typing?>(null)
    var libraryFolder by mutableStateOf<String?>(null)
    var secondFolder by mutableStateOf<String?>(null)
    var scanning by mutableStateOf(false)
    var libraryScanFailed by mutableStateOf(false)
    var libraryCount by mutableStateOf<Int?>(null)
    var hiddenCount by mutableIntStateOf(0)
    var incompatibleCount by mutableIntStateOf(0)
    var ppssppReady by mutableStateOf(false)
    var ppssppRoot by mutableStateOf<String?>(null)
    var ps2Ready by mutableStateOf(false)
    var launchService by mutableStateOf(LaunchServiceState(enabled = false, connected = false))
    var artFor by mutableStateOf<Rom?>(null)
    var reporting by mutableStateOf(false)
    var crashShown by mutableStateOf<CrashLog?>(null)
    var noticeShown by mutableStateOf<LicenceNotice?>(null)
    var themeShown by mutableStateOf<String?>(null)
    val assets = AssetStudioState()
    var workshopDocument: (WorkshopDocument, String?, suspend (List<Uri>) -> Unit) -> Unit = { _, _, _ -> }
    var samples by mutableStateOf<List<Rom>>(emptyList())
    var sampleAt by mutableIntStateOf(0)

    lateinit var ppsspp: PpssppSetup
    lateinit var ps2: Ps2Setup
    var pickPhoto: () -> Unit = {}
    var clearPhoto: () -> Unit = {}
    var pickBanner: () -> Unit = {}
    var clearBanner: () -> Unit = {}
    var pickFolder: () -> Unit = {}
    var pickSecondFolder: () -> Unit = {}
    var removeSecondFolder: () -> Unit = {}
    var rescan: () -> Unit = {}
    var restoreHidden: () -> Unit = {}
    var pickSoundFolder: () -> Unit = {}
    var pickWiiKeys: () -> Unit = {}
    var wiiKeys by mutableStateOf(false)
    var pickWallpaper: () -> Unit = {}
    var useBuiltInWallpaper: (Boolean) -> Unit = {}
    var importTheme: () -> Unit = {}
    var exportTemplate: () -> Unit = {}
    var addThemeImages: () -> Unit = {}
    var openAutofill: () -> Unit = {}
    var discordSignIn: () -> Unit = {}
    var discordSignOut: () -> Unit = {}
    var reset: () -> Unit = {}
    var leave: () -> Unit = {}

    val sample: Rom? get() = samples.getOrNull(sampleAt.mod(samples.size.coerceAtLeast(1)))

    fun replayLogo() {
        if (samples.size > 1) sampleAt++
    }

    fun back() {
        if (!nav.back()) leave()
    }

    fun type(face: SettingsFace, from: String, initial: String, max: Int, typing: Typing) {
        entry.start(initial, max)
        this.typing = typing
        nav.open(face, from)
    }

    fun saveTyping() {
        val typing = typing ?: return
        if (typing.check(entry.text) != null) {
            Sfx.click()
            return
        }
        typing.save(entry.text)
        nav.back()
    }

    fun openUrl(url: String): Boolean =
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
}

@Composable
fun SettingsScreen(
    returningToLibrary: Boolean,
    profile: Profile,
    profileStore: ProfileStore,
    friendStore: FriendStore,
    settingsStore: SettingsStore,
    romsRepo: RomsRepository,
    libraryFolder: String?,
    librarySecondFolder: String?,
    libraryScanning: Boolean,
    libraryScanFailed: Boolean,
    libraryCount: Int?,
    onFolderPicked: (Uri) -> Unit,
    onSecondFolderPicked: (Uri) -> Unit,
    onSecondFolderRemoved: () -> Unit,
    onRescan: () -> Unit,
    onHiddenRestored: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    // Back from the store, the settings open where it was asked for: their faces are not kept while another page shows.
    val nav = remember {
        SettingsNav().apply {
            if (ThemeShopNav.fromSettings) {
                open(SettingsFace.Appearance, SettingsFace.Appearance.name)
                open(SettingsFace.Themes, "themes")
            }
            ThemeShopNav.fromSettings = false
        }
    }
    val focus = remember { SettingsFocus() }
    val entry = remember { NameEntry() }
    val discord = remember { DiscordAccount.get(context) }
    val host = remember {
        SettingsHost(context, settingsStore, romsRepo, nav, entry, discord, focus, profile).apply {
            name = profile.name.takeIf { profile.isNamed } ?: ""
            hiddenCount = HiddenRoms(context).count()
        }
    }
    val ppssppConfig = remember(context) { PpssppConfigStore(context) }
    val autofill = remember { AzaharLauncher(context) }
    remember {
        host.ppssppRoot = ppssppConfig.rootLabel()
        host.ps2Ready = Ps2NetworkProfile.isReadyQuick(context)
    }
    host.profile = profile
    host.libraryFolder = libraryFolder
    host.secondFolder = librarySecondFolder
    host.scanning = libraryScanning
    host.libraryScanFailed = libraryScanFailed
    host.libraryCount = libraryCount

    LaunchedEffect(Unit) { host.ps2Ready = Ps2NetworkProfile.verifyReady(context) }
    host.ppsspp = rememberPpssppSetup(ppssppConfig) {
        host.ppssppReady = it
        host.ppssppRoot = ppssppConfig.rootLabel()
    }
    host.ps2 = rememberPs2Setup(host.name.ifBlank { Profile.DEFAULT_NAME }) { host.ps2Ready = it }
    LaunchedEffect(ppssppConfig, host.ppsspp.rootUri) {
        host.ppssppReady = withContext(Dispatchers.IO) { ppssppConfig.isReady() }
    }

    val compatDb = LocalCompatDb.current
    LaunchedEffect(libraryCount, compatDb) {
        val (incompatible, samples) = withContext(Dispatchers.IO) {
            val roms = runCatching { romsRepo.cachedOrScan() }.getOrDefault(emptyList())
            roms.count(compatDb::isBroken) to roms.asSequence().filter { it.iconFile != null }.take(PREVIEW_SAMPLES).toList()
        }
        host.incompatibleCount = incompatible
        host.samples = samples
    }

    LaunchedEffect(Unit) {
        while (true) {
            host.launchService = withContext(Dispatchers.IO) { autofill.launchServiceState() }
            delay(700.milliseconds)
        }
    }

    val pictures = eu.emufii.app.ui.components.rememberPictureFlow(
        profileStore,
        onPhoto = { host.photoError = it },
        onBanner = { host.bannerError = it },
    )
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? -> if (uri != null) onFolderPicked(uri) }
    val secondFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? -> if (uri != null) onSecondFolderPicked(uri) }
    val atmosphere = remember(context) { Atmosphere.get(context) }
    val soundFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            atmosphere.setSoundFolder(uri)
            atmosphere.setSoundPack(SoundPack.CUSTOM)
            Sfx.usePack(context, SoundPack.CUSTOM, uri)
        }
    }
    val themeScope = androidx.compose.runtime.rememberCoroutineScope()
    WorkshopDocuments(host)
    host.wiiKeys = eu.emufii.app.music.WiiKeys.available.collectAsStateWithLifecycle().value
    val wiiFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) themeScope.launch {
            val found = withContext(Dispatchers.IO) {
                val accepted = runCatching {
                    context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    eu.emufii.app.music.WiiKeys.validFolder(context, uri)
                }.getOrDefault(false)
                if (accepted) eu.emufii.app.artwork.GameJingles.wiiKeyImported(context)
                eu.emufii.app.music.GameAlbums.loadKeys(context, force = true)
                accepted
            }
            if (found) eu.emufii.app.ui.notify.Notices.success(context.getString(R.string.music_wii_keys_saved))
            else eu.emufii.app.ui.notify.Notices.error(context.getString(R.string.music_wii_keys_folder_empty))
        }
    }
    val wiiFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) themeScope.launch {
            val kept = withContext(Dispatchers.IO) {
                eu.emufii.app.music.WiiKeys.keep(context, uri).also {
                    if (it) {
                        eu.emufii.app.artwork.GameJingles.wiiKeyImported(context)
                        eu.emufii.app.music.GameAlbums.loadKeys(context, force = true)
                    }
                }
            }
            if (kept) eu.emufii.app.ui.notify.Notices.success(context.getString(R.string.music_wii_keys_saved))
            else eu.emufii.app.ui.notify.Notices.error(context.getString(R.string.music_wii_keys_invalid))
        }
    }
    // Dolphin's folder is proposed once a visit: declined or empty, the next press opens a file.
    var wiiFolderAsked by remember { mutableStateOf(false) }
    val wallpaperPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) themeScope.launch {
            if (!host.settingsStore.importLibraryWallpaper(uri)) {
                eu.emufii.app.ui.notify.Notices.error(context.getString(R.string.settings_wallpaper_import_failed))
            }
        }
    }
    val themeImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) themeScope.launch {
            when (val r = eu.emufii.app.theme.ThemeStore.install(context, uri)) {
                is eu.emufii.app.theme.ThemeStore.InstallResult.Done -> {
                    val res = if (r.replaced) R.string.themes_updated else R.string.themes_installed
                    eu.emufii.app.ui.notify.Notices.success(context.getString(res, r.theme.name))
                    if (r.left.isNotEmpty()) {
                        eu.emufii.app.ui.notify.Notices.info(context.getString(R.string.themes_cocoon_left, r.left.joinToString(", ") { context.getString(it.labelRes) }))
                    }
                    host.themeShown = r.theme.id
                    if (host.nav.face == SettingsFace.Themes) host.nav.open(SettingsFace.ThemeDetail, "import")
                }
                is eu.emufii.app.theme.ThemeStore.InstallResult.Refused ->
                    eu.emufii.app.ui.notify.Notices.error(context.getString(R.string.themes_refused, r.reason))
                eu.emufii.app.theme.ThemeStore.InstallResult.TooNew ->
                    eu.emufii.app.ui.notify.Notices.error(context.getString(R.string.themes_too_new))
            }
        }
    }
    val templateExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) themeScope.launch {
            if (eu.emufii.app.theme.ThemeStore.exportTemplate(context, uri)) eu.emufii.app.ui.notify.Notices.success(context.getString(R.string.themes_exported))
            else eu.emufii.app.ui.notify.Notices.error(context.getString(R.string.themes_export_failed))
        }
    }
    val themeImages = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        val id = host.themeShown
        if (uris.isNotEmpty() && id != null) themeScope.launch {
            val added = eu.emufii.app.theme.ThemeStore.addPreviews(context, id, uris)
            if (added > 0) eu.emufii.app.ui.notify.Notices.success(context.resources.getQuantityString(R.plurals.themes_images_added, added, added))
            else eu.emufii.app.ui.notify.Notices.error(context.getString(R.string.themes_images_failed, eu.emufii.app.theme.ThemeStore.PREVIEWS_MAX))
        }
    }
    val done = stringResource(R.string.profile_reset_done)
    val latestBack by rememberUpdatedState(onBack)
    host.pickPhoto = { pictures.pickPhoto() }
    host.clearPhoto = { profileStore.clearAvatar() }
    host.pickBanner = { pictures.pickBanner() }
    host.clearBanner = {
        host.bannerError = null
        profileStore.clearBanner()
    }
    host.pickFolder = { folderPicker.launch(null) }
    host.pickSecondFolder = { secondFolderPicker.launch(null) }
    host.removeSecondFolder = onSecondFolderRemoved
    host.rescan = onRescan
    host.restoreHidden = {
        HiddenRoms(context).clear()
        host.hiddenCount = 0
        onHiddenRestored()
    }
    host.pickSoundFolder = { soundFolderPicker.launch(null) }
    host.pickWiiKeys = {
        if (!wiiFolderAsked && eu.emufii.app.music.WiiKeys.asksFolder(context)) {
            wiiFolderAsked = true
            wiiFolderPicker.launch(eu.emufii.app.music.WiiKeys.folder(context))
        } else wiiFilePicker.launch(arrayOf("*/*"))
    }
    host.pickWallpaper = { wallpaperPicker.launch(arrayOf("image/gif", "image/webp", "video/mp4")) }
    host.useBuiltInWallpaper = { enabled ->
        themeScope.launch {
            if (!host.settingsStore.useBuiltInLibraryWallpaper(enabled)) {
                eu.emufii.app.ui.notify.Notices.error(context.getString(R.string.settings_wallpaper_update_failed))
            }
        }
    }
    // Any type, and written as octet-stream: as a zip the documents provider adds .zip after .emufiitheme.
    host.importTheme = { themeImporter.launch(arrayOf("*/*")) }
    host.exportTemplate = { templateExporter.launch("emufii-template.emufiitheme") }
    host.addThemeImages = { themeImages.launch("image/*") }
    host.openAutofill = { autofill.openAccessibilitySettings() }
    host.discordSignIn = { discord.start(profileStore, friendStore) }
    host.discordSignOut = { discord.signOut() }
    host.reset = {
        friendStore.clear()
        profileStore.reset()
        eu.emufii.app.profile.ProfileSync.get(context).forgetSent()
        // A new friend code is no longer the account's.
        discord.signOut()
        // The WireGuard key is a stable identifier the coordinator sees; it must not outlive the profile.
        WgKeys.reset(context)
        host.name = ""
        eu.emufii.app.ui.notify.Notices.success(done)
    }
    // The nickname is written on leaving the settings, not on every keystroke.
    host.leave = {
        profileStore.setName(host.name)
        latestBack()
    }
    // Tabs leave without the back button: the nickname is written whichever way the page goes.
    DisposableEffect(profileStore) { onDispose { profileStore.setName(host.name) } }

    val wantFace by SettingsDeepLink.face.collectAsStateWithLifecycle()
    LaunchedEffect(wantFace) {
        val want = wantFace ?: return@LaunchedEffect
        SettingsDeepLink.consume()
        if (nav.face != want) nav.open(want, want.name)
    }

    val face = nav.face
    if (face.consoleMenu) ObserveEmulators(host)
    val back = {
        if (face.typing && host.entry.erase()) Unit else host.back()
    }
    NavBack(enabled = !returningToLibrary, onBack = back)
    BackHandler(enabled = !returningToLibrary, onBack = { host.back() })
    NavBumpers(enabled = !returningToLibrary && face.section) { nav.step(it) }
    NavShortcut(NavKey.Y, enabled = !returningToLibrary && face.typing, priority = 2) { entry.shift = !entry.shift }
    NavShortcut(NavKey.X, enabled = !returningToLibrary && face.typing, priority = 2) { nav.back() }
    NavShortcut(NavKey.Start, enabled = !returningToLibrary && face.typing, priority = 2) { host.saveTyping() }

    // The plate carries its own key hints: a published face would add the shell's legend over it on one screen.
    LaunchedEffect(Unit) { SecondScreen.clear() }

    val dual = dualScreen()
    val tone = if (face == SettingsFace.Appearance) host.sample?.let { coverTone(it) } else null
    val plate = @Composable { width: Dp, maxHeight: Dp, fill: Boolean, plateModifier: Modifier ->
        SettingsPlate(
            nav = nav,
            focus = focus,
            enabled = !returningToLibrary,
            width = width,
            maxHeight = maxHeight,
            modifier = plateModifier,
            fill = fill,
            footer = { SettingsFaceFooter(it) },
        ) { shown -> SettingsFaceContent(shown, host) }
    }
    // Give the cursor a few frames to land before showing a section summary between two row explanations.
    val focusedFace = focus.face
    val waitingForFocus = Nav.keyboard && focusedFace != face
    var explainedFace by remember { mutableStateOf(face) }
    LaunchedEffect(face, waitingForFocus) {
        if (waitingForFocus) delay(EXPLAIN_FOCUS_WAIT_MS.milliseconds)
        explainedFace = face
    }
    val explanation = if (waitingForFocus) explainedFace else face
    val info = focus.info?.takeIf { focusedFace == explanation } ?: workshopInfo(explanation) ?: sectionInfo(explanation)
    val kicker = sectionTitle(explanation)

    if (dual) {
        DualStage(host, face, kicker, info, tone, modifier)
        DualPanel(backdrop = false, active = !returningToLibrary) {
            val density = LocalDensity.current
            var origin by remember { mutableFloatStateOf(0f) }
            BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot().y }) {
                val width = minOf(GAME_CARD_WIDTH, maxWidth - 40.dp)
                val floorY = origin + with(density) { (maxHeight - PANEL_FOOT - 4.dp).toPx() }
                val room = rememberLayerBackdrop()
                PageArt(room)
                MenuRoom(eu.emufii.app.ui.theme.SurfaceNames.PANEL, room) { ShelfRoom(tone, floorY, 0f, caseWidth = width * 0.86f, modifier = it) }
                PanelStatusBox()
                plate(
                    width, maxHeight - PANEL_FOOT - PANEL_TOP, false,
                    Modifier.align(Alignment.BottomCenter).padding(bottom = PANEL_FOOT)
                )
            }
        }
    } else {
        if (returningToLibrary) {
            val leaving = rememberLayerBackdrop()
            PageArt(leaving)
            SettingsExitBackdrop(Modifier.layerBackdrop(leaving))
            if (homePicture(eu.emufii.app.ui.theme.SurfaceNames.PAGE_SETTINGS) != null) HomePictureVeil()
        }
        SingleStage(host, face, kicker, info, modifier) { width, height -> plate(width, height, true, Modifier) }
    }

    val scope = androidx.compose.runtime.rememberCoroutineScope()
    if (host.reporting) ReportIssueDialog { host.reporting = false }
    eu.emufii.app.ui.components.Leaving(host.crashShown) { crash ->
        CrashLogsDetailView(
            crash = crash,
            onDismiss = { host.crashShown = null },
            onDelete = {
                scope.launch {
                    CrashLogger.deleteCrashLog(crash.fileName)
                    host.crashShown = null
                }
            }
        )
    }
    eu.emufii.app.ui.components.Leaving(host.noticeShown) { notice ->
        LicenceNoticeView(notice = notice, onDismiss = { host.noticeShown = null })
    }
    eu.emufii.app.ui.components.Leaving(host.artFor) { rom ->
        val key by settingsStore.steamGridDbKey.collectAsStateWithLifecycle()
        IconPickerDialog(rom = rom, apiKey = key, onDismiss = { host.artFor = null })
    }
}

/**
 * Two screens: the panel holds the plate, the top screen explains the line the cursor is on, large. On Appearance the
 * top screen becomes the library's hero, drawn live with the atmosphere being set; typing shows the text being typed.
 */
@Composable
private fun DualStage(host: SettingsHost, face: SettingsFace, kicker: String, info: RowInfo, tone: Color?, modifier: Modifier) {
    val page = LocalShellPadding.current
    val layout = LocalSkyLayout.current
    val direction = LocalLayoutDirection.current
    val density = LocalDensity.current
    var origin by remember { mutableFloatStateOf(0f) }
    BoxWithConstraints(modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot().y }) {
        val hero = face == SettingsFace.Appearance
        val stage = rememberLayerBackdrop()
        PageArt(stage)
        val wide = maxWidth
        val tall = maxHeight
        val picture = homePicture(eu.emufii.app.ui.theme.SurfaceNames.PANEL)
        Box(Modifier.fillMaxSize().layerBackdrop(stage)) {
            // The panel's room carried up: the top screen is the wall the same light falls on, its floor at the foot.
            if (picture == null) ShelfRoom(tone, origin + with(density) { (tall * TOP_FLOOR).toPx() }, 0f, caseWidth = 0.dp)
            else HomePictureFace(picture)
            HeroPreview(
                visible = hero,
                rom = host.sample,
                fullBleed = true,
                logoWidth = wide * 0.46f,
                logoHeight = tall * 0.36f,
                modifier = Modifier.fillMaxSize(),
                logoAlignment = Alignment.TopCenter,
                logoPadding = tall * 0.12f,
                skyCovered = true,
            )
        }
        if (picture != null) {
            val dimmed = animateFloatAsState(if (hero) 0f else 1f, beat(STAGE_MS), label = "settings-stage-veil")
            HomePictureVeil { dimmed.value }
        }
        val inset = Modifier.padding(
            start = page.calculateStartPadding(direction) + layout.gutter,
            top = page.calculateTopPadding() + 18.dp,
            end = page.calculateEndPadding(direction) + layout.gutter,
            bottom = page.calculateBottomPadding() + 18.dp,
        )
        val typing = host.typing
        val top = maxHeight * 0.2f
        when {
            face.hasScenePreview -> WorkshopStage(host, inset.align(Alignment.Center).widthIn(max = 760.dp))
            face.consoleMenu && host.showConsole(face) -> ConsolePreview(host, face, large = true, inset.align(Alignment.Center))
            face.typing && typing != null -> ReadingPlate(inset.align(Alignment.TopStart).padding(top = top).widthIn(max = 760.dp)) {
                TypingStage(
                    typing.title,
                    if (typing.masked) "•".repeat(host.entry.text.length) else host.entry.text,
                    typing.check(host.entry.text) ?: typing.hint,
                )
            }
            hero -> ReadingPlate(inset.align(Alignment.BottomStart).width(STAGE_PLATE).height(maxHeight * 0.5f)) {
                Explain(kicker, info, large = false)
            }
            else -> {
                StageMark(
                    info.glyph,
                    Modifier.align(Alignment.CenterEnd).padding(end = layout.gutter + 24.dp).size(maxHeight * 0.56f)
                )
                ReadingPlate(inset.align(Alignment.CenterStart).width(READING_LARGE)) { Explain(kicker, info, large = true) }
            }
        }
    }
}

/**
 * One screen: the plate and the explanation side by side, one size, centred, the hero framed in the explanation on
 * Appearance. The notch gives up its corner here.
 */
@Composable
private fun SingleStage(host: SettingsHost, face: SettingsFace, kicker: String, info: RowInfo, modifier: Modifier, plate: @Composable (Dp, Dp) -> Unit) {
    val page = LocalShellPadding.current
    val layout = LocalSkyLayout.current
    val direction = LocalLayoutDirection.current
    // Held off the screen's ends by the rail's margin: 12 dp under the top edge, the plate's shadow had no room to
    // fade and the edge cut it off in a dark band.
    val ends = railMargin()
    // Upright, the plate keeps the Thor's width with a narrower gutter: at 379 dp the keyboard's hints ran off it.
    val gutter = if (layout.isCompact) UPRIGHT_GUTTER else layout.gutter
    val frame = PaddingValues(
        start = page.calculateStartPadding(direction) + gutter,
        top = ends,
        end = page.calculateEndPadding(direction) + gutter,
        bottom = ends,
    )
    val reading = @Composable {
        val typing = host.typing
        if (face.consoleMenu && host.showConsole(face)) {
            ConsolePreview(host, face, large = false)
        } else if (face.typing && typing != null) {
            TypingStage(
                typing.title,
                if (typing.masked) "•".repeat(host.entry.text.length) else host.entry.text,
                typing.check(host.entry.text) ?: typing.hint,
            )
        } else {
            Explain(
                kicker,
                info,
                large = false,
                top = when {
                    face.hasScenePreview -> ({ WorkshopStage(host) })
                    face == SettingsFace.Appearance -> ({ MiniStage(host.sample); Spacer(Modifier.padding(top = 4.dp)) })
                    else -> null
                },
            )
        }
    }
    BoxWithConstraints(modifier.fillMaxSize().padding(frame), contentAlignment = Alignment.Center) {
        if (layout.isCompact) {
            // Upright, the explanation goes under the plate: side by side, each had 180 dp.
            val width = maxWidth
            // The explanation is fitted, never scrolled: a short phone gives it the room its longest face needs.
            val height = maxHeight - STAGE_GAP - maxOf((maxHeight - STAGE_GAP) * (1f - UPRIGHT_PLATE), UPRIGHT_READING)
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(STAGE_GAP)) {
                Box(Modifier.fillMaxWidth().height(height)) { plate(width, height) }
                ReadingPlate(Modifier.fillMaxWidth().weight(1f)) { reading() }
            }
            return@BoxWithConstraints
        }
        val width = minOf(GAME_CARD_WIDTH, (maxWidth - STAGE_GAP) / 2)
        val height = maxHeight
        Row(Modifier.fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(STAGE_GAP)) {
            Box(Modifier.width(width).fillMaxHeight()) { plate(width, height) }
            ReadingPlate(Modifier.width(width).fillMaxHeight()) { reading() }
        }
    }
}

/** With no line under the cursor yet, the face's own section explains itself. */
@Composable
private fun sectionInfo(face: SettingsFace): RowInfo {
    val f = settingsFace(face)
    return RowInfo(f.title, null, f.summary, glyph = sectionGlyph(face))
}

private fun sectionGlyph(face: SettingsFace): SettingGlyph {
    var at = face
    while (at.parent != null && at.parent != SettingsFace.Home) at = at.parent
    return when (at) {
        SettingsFace.Profile -> SettingGlyph.User
        SettingsFace.Online -> SettingGlyph.Online
        SettingsFace.Library -> SettingGlyph.Shelf
        SettingsFace.Consoles -> SettingGlyph.Grid
        SettingsFace.Appearance -> SettingGlyph.Brush
        SettingsFace.Artwork -> SettingGlyph.Image
        SettingsFace.System -> SettingGlyph.Sliders
        SettingsFace.About -> SettingGlyph.Info
        else -> SettingGlyph.Sliders
    }
}

@Composable
private fun settingsFace(face: SettingsFace): SecondScreenModel.SettingsEntry {
    var at = face
    while (at.parent != null && at.parent != SettingsFace.Home) at = at.parent
    val (title, summary, mark) = when (at) {
        SettingsFace.Profile -> Triple(R.string.settings_page_profile, R.string.settings_sub_profile, PanelMark.PROFILE)
        SettingsFace.Online -> Triple(R.string.emufii_online, R.string.settings_sub_online, PanelMark.FRIENDS)
        SettingsFace.Library -> Triple(R.string.settings_page_library, R.string.settings_sub_library, PanelMark.LIBRARY)
        SettingsFace.Consoles -> Triple(R.string.settings_page_consoles, R.string.settings_sub_consoles, PanelMark.CONSOLES)
        SettingsFace.Appearance -> Triple(R.string.settings_page_appearance, R.string.settings_sub_appearance, PanelMark.APPEARANCE)
        SettingsFace.Artwork -> Triple(R.string.settings_page_artwork, R.string.settings_sub_artwork, PanelMark.SEARCH)
        SettingsFace.System -> Triple(R.string.settings_page_system, R.string.settings_sub_system, PanelMark.GENERAL)
        SettingsFace.About -> Triple(R.string.settings_page_about, R.string.settings_sub_about, PanelMark.ABOUT)
        else -> Triple(R.string.settings_title, R.string.settings_sub_system, PanelMark.GENERAL)
    }
    return SecondScreenModel.SettingsEntry(
        title = stringResource(title),
        summary = stringResource(summary),
        root = stringResource(R.string.settings_title),
        mark = mark,
        social = at == SettingsFace.Profile || at == SettingsFace.Online
    )
}

private const val PREVIEW_SAMPLES = 6
private const val EXPLAIN_FOCUS_WAIT_MS = 60
private val PANEL_FOOT = 16.dp
private val PANEL_TOP = PANEL_STATUS_CLEAR
private val STAGE_PLATE = 440.dp
private val READING_LARGE = 520.dp
private const val STAGE_MS = 300
private val STAGE_GAP = 16.dp
private const val UPRIGHT_PLATE = 0.58f
private val UPRIGHT_READING = 320.dp
private val UPRIGHT_GUTTER = 12.dp
private const val TOP_FLOOR = 0.84f
