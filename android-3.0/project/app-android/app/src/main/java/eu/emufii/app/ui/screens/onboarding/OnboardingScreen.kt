package eu.emufii.app.ui.screens.onboarding

import android.Manifest
import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.artwork.LaunchBoxDb
import eu.emufii.app.artwork.IiDb
import eu.emufii.app.artwork.LaunchBoxState
import eu.emufii.app.party.PartyVoice
import eu.emufii.app.profile.DiscordAccount
import eu.emufii.app.profile.FriendStore
import eu.emufii.app.profile.ProfileStore
import eu.emufii.app.psp.PpssppConfigStore
import eu.emufii.app.retroachievements.RetroAchievements
import eu.emufii.app.secondscreen.rememberPresentationDisplay
import eu.emufii.app.settings.BatteryAsk
import eu.emufii.app.settings.EmufiiOnline
import eu.emufii.app.settings.SettingsStore
import eu.emufii.app.ui.components.PictureFlow
import eu.emufii.app.ui.components.rememberPictureFlow
import eu.emufii.app.ui.dual.dualScreen
import eu.emufii.app.ui.nav.Nav
import eu.emufii.app.ui.nav.NavBack
import eu.emufii.app.ui.nav.NavKey
import eu.emufii.app.ui.nav.NavLanding
import eu.emufii.app.ui.nav.NavShortcut
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.screens.library.NameEntry
import eu.emufii.app.ui.screens.settings.PpssppSetup
import eu.emufii.app.ui.screens.settings.Ps2Setup
import eu.emufii.app.ui.screens.settings.rememberPpssppSetup
import eu.emufii.app.ui.screens.settings.rememberPs2Setup
import eu.emufii.app.ui.ShadowsFollow
import eu.emufii.app.ui.sky.LocalShellPadding
import eu.emufii.app.ui.sky.LocalSkyLayout
import eu.emufii.app.ui.sky.StatusBox
import eu.emufii.app.ui.sky.StatusSpot
import eu.emufii.app.ui.theme.CardShape
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme
import eu.emufii.app.ui.theme.plate
import eu.emufii.app.ui.wallpaper.LibraryWallpaper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.rememberCoroutineScope

/** Text typed on the pad's keyboard in place of the step's right half; [id] is the line the cursor goes back to. */
internal class OnbTyping(
    val id: String,
    val title: String,
    val hint: String,
    val paste: Boolean,
    val check: (String) -> String?,
    val masked: Boolean = false,
    val save: (String) -> Boolean,
)

internal class OnbAction(val label: String, val enabled: Boolean, val owner: Any? = null, val run: () -> Unit)

/** "Later" as the page's main action, where the cursor lands on it: A's hint and Start then name what A does. */
@Composable
internal fun LaterFirst(page: OnbPage, s: OnbState, nav: OnbNav) {
    val label = stringResource(R.string.onb_later)
    val latest = androidx.compose.runtime.rememberUpdatedState(nav.skip)
    if (LocalOnbLive.current) SideEffect { s.publish(page, label, true, latest) { latest.value() } }
    OnbButton(label, nav.skip, kind = ButtonKind.GHOST, preferred = s.prefer(LATER_ID, true))
}

/** Written once per change: a write on every composition would recompose the root, and the root the page, for ever. */
internal fun OnbState.publish(page: OnbPage, label: String, enabled: Boolean, owner: Any, run: () -> Unit) {
    val now = primaries[page]
    if (now == null || now.label != label || now.enabled != enabled || now.owner !== owner) primaries[page] = OnbAction(label, enabled, owner, run)
}

@Stable
internal class OnbState(
    val context: Context,
    val settings: SettingsStore,
    val profileStore: ProfileStore,
    val friendStore: FriendStore,
    val onlineOnly: Boolean,
    private val savedRefused: MutableState<List<String>>,
    private val savedReturn: MutableState<String?>,
) {
    var page by mutableStateOf(OnbPage.WELCOME)
    var forward by mutableStateOf(true)
    var grants by mutableStateOf(Grants())
    var online by mutableStateOf(settings.onlineChoice)
    var typing by mutableStateOf<OnbTyping?>(null)
    val entry = NameEntry()
    val primaries = mutableStateMapOf<OnbPage, OnbAction>()

    /** The line or button an Android trip, a keyboard or a restart started from: the page lands back on it. */
    var returnTo: String?
        get() = savedReturn.value
        set(value) {
            savedReturn.value = value
        }

    val refused: Set<OnbPage> get() = savedRefused.value.mapNotNull { OnboardingFlow.parse(it) }.toSet()

    fun refuse(page: OnbPage, yes: Boolean) {
        val now = savedRefused.value.toMutableSet()
        if (yes) now += page.name else now -= page.name
        savedRefused.value = now.toList()
    }

    fun prefer(id: String, default: Boolean): Boolean = returnTo?.let { it == id } ?: default

    var scope: CoroutineScope? = null

    /** Off the main thread: the PPSSPP check walks a SAF tree. [then] sees the grants just read. */
    fun refresh(then: (Grants) -> Unit = {}) {
        val launched = scope?.launch {
            val read = withContext(Dispatchers.IO) { OnboardingChecks.read(context) }
            grants = read
            if (read.vpn) refuse(OnbPage.VPN, false)
            if (read.battery) refuse(OnbPage.BATTERY, false)
            if (read.notifications) refuse(OnbPage.FRIENDS, false)
            if (read.home) refuse(OnbPage.HOME, false)
            if (read.mic) refuse(OnbPage.MIC, false)
            then(read)
        }
        if (launched == null) then(grants)
    }

    /** The accessibility toggle alone, cheap enough to read on the main thread every poll. */
    fun refreshLaunch() {
        val (on, bound) = OnboardingChecks.launch(context)
        if (on != grants.launchService || bound != grants.launchBound) grants = grants.copy(launchService = on, launchBound = bound)
    }

    fun type(typing: OnbTyping, initial: String, max: Int) {
        entry.start(initial, max)
        returnTo = typing.id
        this.typing = typing
    }

    fun saveTyping() {
        val t = typing ?: return
        if (t.check(entry.text) != null) return
        if (t.save(entry.text)) closeTyping()
    }

    fun closeTyping() {
        if (typing?.masked == true) entry.clear()
        typing = null
    }

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Android 13 says nothing of a permanent refusal: after one ask, no rationale and no grant means it is final. */
    var notificationsAsked: Boolean
        get() = prefs.getBoolean(KEY_NOTIF_ASKED, false)
        set(value) = prefs.edit { putBoolean(KEY_NOTIF_ASKED, value) }

    /** Bumped when a page swaps its controls under the cursor (a sign-in coming back): the ring lands again. */
    var landing by mutableIntStateOf(0)

    var pickFolder: () -> Unit = {}
    var pickSecondFolder: () -> Unit = {}
    var askNotifications: () -> Unit = {}
    var askVpn: () -> Unit = {}
    var askBattery: () -> Unit = {}
    var askHome: () -> Unit = {}
    var askMic: () -> Unit = {}
    var ppsspp: PpssppSetup? = null
    var ps2: Ps2Setup? = null
    var pictures: PictureFlow? = null

    fun open(intent: Intent) {
        runCatching { context.startActivity(intent) }
            .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) } }
    }

    companion object {
        private const val PREFS = "onboarding"
        private const val KEY_NOTIF_ASKED = "notifications_asked"
    }
}

/**
 * The first run, one step per page in an order decided for the player: a chapter strip, one plate split in two (what
 * and why on the left, the setting on the right), the pad's keys under it. [onlineOnly] walks only the online pages,
 * for Settings turning Emufii Online on the first time; [onCancel] leaves those without finishing.
 */
@Composable
fun OnboardingScreen(
    profileStore: ProfileStore,
    friendStore: FriendStore,
    folderLabel: String?,
    secondFolderLabel: String?,
    scanning: Boolean,
    gameCount: Int?,
    onPickFolder: (Uri) -> Unit,
    onPickSecondFolder: (Uri) -> Unit,
    onDone: () -> Unit,
    onlineOnly: Boolean = false,
    artworkOnly: Boolean = false,
    onCancel: () -> Unit = {},
) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val savedRefused = rememberSaveable { mutableStateOf(listOf<String>()) }
    val savedReturn = rememberSaveable { mutableStateOf<String?>(null) }
    val hidden by settings.hiddenConsoles.collectAsStateWithLifecycle()
    val display by rememberPresentationDisplay()
    val s = remember {
        OnbState(context, settings, profileStore, friendStore, onlineOnly, savedRefused, savedReturn).apply {
            val first = OnbInputs(online, hidden, PartyVoice.available, display != null, onlineOnly, artworkOnly)
            page = if (onlineOnly) OnbPage.ACCOUNT else OnboardingFlow.resume(first, OnboardingFlow.parse(settings.onboardingPage))
            if (!artworkOnly) grants = OnboardingChecks.read(context)
        }
    }
    s.scope = rememberCoroutineScope()
    val inputs = OnbInputs(s.online, hidden, PartyVoice.available, display != null, onlineOnly, artworkOnly)
    val pages = OnboardingFlow.pages(inputs)

    val moving = rememberAnimationsEnabled()
    val wasOnline = remember { EmufiiOnline.enabled.value }
    LaunchedEffect(Unit) {
        if (onlineOnly) {
            EmufiiOnline.set(context, true)
            s.online = true
        }
    }
    // A page that stops applying (its console unticked, the panel unplugged) gives way to the next one.
    if (s.page !in pages) s.page = OnboardingFlow.resume(inputs, s.page)
    LaunchedEffect(s.page) {
        if (artworkOnly) settings.markArtworkUpgradeSeen()
        else if (!onlineOnly) settings.setOnboardingPage(s.page.name)
    }

    // Resumed from Android's pages: every grant is read again, none is assumed.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    if (!artworkOnly) DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) s.refresh() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // The service binds a moment after its toggle: its page keeps looking while it is shown.
    LaunchedEffect(s.page) {
        if (s.page != OnbPage.LAUNCH) return@LaunchedEffect
        while (true) {
            delay(LAUNCH_POLL_MS)
            s.refreshLaunch()
        }
    }

    // Registered at the root, whatever the page: a result coming back after a process death finds its launcher.
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) onPickFolder(uri)
        s.refresh()
    }
    s.pickFolder = { runCatching { folderPicker.launch(null) } }
    val secondPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) onPickSecondFolder(uri)
        s.refresh()
    }
    s.pickSecondFolder = { runCatching { secondPicker.launch(null) } }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        s.notificationsAsked = true
        s.refresh { s.refuse(OnbPage.FRIENDS, !granted && !it.notifications) }
    }
    s.askNotifications = {
        val final = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || notificationsFinal(s)
        if (final) s.open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        else notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    val vpn = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        s.refresh { s.refuse(OnbPage.VPN, result.resultCode != Activity.RESULT_OK && !it.vpn) }
    }
    s.askVpn = {
        val prep = runCatching { VpnService.prepare(context) }.getOrNull()
        if (prep == null) s.refresh() else runCatching { vpn.launch(prep) }
    }
    val battery = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        s.refresh { s.refuse(OnbPage.BATTERY, !it.battery) }
    }
    s.askBattery = {
        BatteryAsk.markAsked(context)
        runCatching { battery.launch(BatteryAsk.intent(context)) }.onFailure { s.open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
    }
    val home = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        s.refresh { s.refuse(OnbPage.HOME, !it.home) }
    }
    s.askHome = {
        val roles = context.getSystemService(RoleManager::class.java)
        if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME) && !roles.isRoleHeld(RoleManager.ROLE_HOME)) {
            runCatching { home.launch(roles.createRequestRoleIntent(RoleManager.ROLE_HOME)) }
                .onFailure { s.open(Intent(Settings.ACTION_HOME_SETTINGS)) }
        } else s.open(Intent(Settings.ACTION_HOME_SETTINGS))
    }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        s.refresh { s.refuse(OnbPage.MIC, !granted && !it.mic) }
    }
    s.askMic = { mic.launch(Manifest.permission.RECORD_AUDIO) }
    val ppssppStore = remember { PpssppConfigStore(context) }
    s.ppsspp = rememberPpssppSetup(ppssppStore) { s.refresh() }
    val profile by profileStore.profile.collectAsStateWithLifecycle()
    s.ps2 = rememberPs2Setup(profile.name) { s.refresh() }
    s.pictures = rememberPictureFlow(profileStore)

    fun go(to: OnbPage?) {
        to ?: return
        s.forward = to.ordinal > s.page.ordinal
        s.closeTyping()
        s.returnTo = null
        s.page = to
    }

    fun finish() {
        if (onlineOnly) {
            settings.setOnboardingOnlineDone()
            settings.setOnboardingOnlineOnlyRequested(false)
        } else if (!artworkOnly) {
            if (s.online == true) settings.setOnboardingOnlineDone()
            settings.setOnboardingVersion(ONBOARDING_VERSION)
            settings.setOnboardingPage(null)
        }
        // The last page dissolves into the loading screen rather than being cut away from under the player.
        val activity = context as? Activity
        // The shell composes for the first time under the picture: the fade starts once those frames are drawn.
        if (activity != null) eu.emufii.app.ui.ScreenFade.around(
            activity, moving, change = onDone,
            settled = { repeat(END_SETTLE_FRAMES) { androidx.compose.runtime.withFrameNanos { } } },
            durationMs = END_FADE_MS,
        )
        else onDone()
    }

    fun next() {
        if (artworkOnly || s.page == OnbPage.DONE) finish() else go(OnboardingFlow.next(inputs, s.page))
    }

    val account = remember { DiscordAccount.get(context) }
    val step by account.step.collectAsStateWithLifecycle()
    fun back() {
        val typing = s.typing
        if (typing != null) {
            if (!s.entry.erase()) s.closeTyping()
            return
        }
        if (s.page == OnbPage.ACCOUNT && (step is DiscordAccount.Step.Waiting || step is DiscordAccount.Step.Starting)) {
            account.cancel()
            return
        }
        val previous = OnboardingFlow.previous(inputs, s.page)
        if (previous != null) go(previous)
        else if (artworkOnly) finish()
        else if (onlineOnly) {
            if (!wasOnline) EmufiiOnline.set(context, false)
            settings.setOnboardingOnlineOnlyRequested(false)
            onCancel()
        }
    }

    val nav = OnbNav(next = ::next, skip = ::next, chooseMode = { on ->
        EmufiiOnline.set(context, on)
        s.online = on
        go(OnboardingFlow.next(inputs.copy(online = on), OnbPage.MODE))
    })

    val canBack = s.typing != null || OnboardingFlow.previous(inputs, s.page) != null || onlineOnly || artworkOnly ||
        (s.page == OnbPage.ACCOUNT && step !is DiscordAccount.Step.Idle && step !is DiscordAccount.Step.Failed)
    NavBack(enabled = canBack) { back() }
    // Held even with nowhere to go: Emufii may be the home app, and the first page must not close it.
    BackHandler { if (canBack) back() }
    // Read here so X's hint follows what the pages change: a key typed, a download started, an account chosen.
    LaunchBoxDb.state.collectAsStateWithLifecycle().value
    settings.steamGridDbKey.collectAsStateWithLifecycle().value
    IiDb.keyRevision.collectAsStateWithLifecycle().value
    account.choice.collectAsStateWithLifecycle().value
    remember { RetroAchievements.get(context) }.account.collectAsStateWithLifecycle().value
    val primary = s.primaries[s.page]
    val skippable = s.typing == null && s.page.skippable && !pageDone(s, s.page)
    NavShortcut(NavKey.X, enabled = s.typing != null || skippable) {
        if (s.typing != null) s.closeTyping() else nav.skip()
    }
    NavShortcut(NavKey.Y, enabled = s.typing != null) { s.entry.shift = !s.entry.shift }
    NavShortcut(NavKey.Start) {
        if (s.typing != null) s.saveTyping() else if (primary != null && primary.enabled) primary.run()
    }

    // The notch in the top-right corner, as over the library: the chapter strip holds the other corner.
    val layout = LocalSkyLayout.current
    val upright = layout.isCompact
    val shell = LocalShellPadding.current
    // A landscape window taller than the plate's 4:3 keeps the plate at 4:3, the strip over it, the two centred:
    // stretched, the steps floated in a plate twice their height.
    val spare = if (upright) 0.dp else {
        val room = layout.height - shell.calculateTopPadding() - shell.calculateBottomPadding() - STRIP_TOP - STRIP_HEIGHT - STRIP_GAP - EDGE
        val wide = minOf(layout.width - shell.calculateLeftPadding(LayoutDirection.Ltr) - shell.calculateRightPadding(LayoutDirection.Ltr) - EDGE * 2, CARD_MAX)
        ((room - wide * CARD_TALLEST) / 2).coerceAtLeast(0.dp)
    }
    val stripTop = shell.calculateTopPadding() + spare + STRIP_TOP
    DisposableEffect(stripTop, upright) {
        // Upright the strip spans the width and no bar holds the bottom corner: the notch stood on the plate.
        StatusSpot.hidden = upright
        StatusSpot.topPadding = stripTop
        onDispose { StatusSpot.topPadding = null }
    }

    val pageMotion = updateTransition(s.page, label = "onboarding-page")
    val stepPosition = animateFloatAsState(pages.indexOf(s.page).toFloat(),
        if (moving) tween(PAGE_IN_MS, easing = eu.emufii.app.ui.Ease.Rail) else snap(), label = "onboarding-progress")
    if (moving && (pageMotion.currentState != pageMotion.targetState || pageMotion.isRunning)) {
        DisposableEffect(Unit) {
            Nav.paused = true
            onDispose { Nav.paused = false }
        }
    }
    NavLanding(s.page to (s.typing?.id))
    // A page that swapped its controls under the cursor: the ring lands among the stops already there, which a
    // fresh landing would skip as older than its request.
    LaunchedEffect(s.landing) { if (s.landing > 0) eu.emufii.app.ui.nav.Nav.landOnPage() }

    val dark = LocalEmufiiDarkTheme.current
    val oled = LocalEmufiiOledTheme.current
    val chapters = chaptersOf(pages)
    val inChapter = pages.filter { it.chapter == s.page.chapter }
    // OLED is black under the plate: the sky's nebula, kept at half strength there, read as the dark theme's.
    if (oled) Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black))
    OnbRear()
    if (!dualScreen() && !onlineOnly) {
        LibraryWallpaper(opacity = 0.22f)
    }
    Box(Modifier.fillMaxSize().padding(LocalShellPadding.current)) {
        Column(Modifier.fillMaxSize().padding(horizontal = EDGE, vertical = spare)) {
            Box(Modifier.fillMaxWidth().padding(top = STRIP_TOP, bottom = STRIP_GAP).height(STRIP_HEIGHT), contentAlignment = Alignment.CenterStart) {
                ChapterStrip(chapters, s.page.chapter, "${inChapter.indexOf(s.page) + 1}/${inChapter.size}")
            }
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = CARD_MAX)
                    .align(Alignment.CenterHorizontally)
                    .plate(CardShape, dark, oled)
            ) {
                pageMotion.AnimatedContent(
                    transitionSpec = { (EnterTransition.None togetherWith ExitTransition.None).using(null) },
                    modifier = Modifier.fillMaxSize()
                ) { shown ->
                    val live = shown == s.page
                    PageMotion(transition, s.forward, moving) {
                        // The card is the glass: the plates on it wear their face alone.
                        CompositionLocalProvider(LocalOnbLive provides live, LocalOnbStep provides stepPosition,
                            eu.emufii.app.ui.LocalGlassPane provides null, eu.emufii.app.ui.LocalOnGlass provides true) {
                            PageContent(shown, s, pages, nav, folderLabel, secondFolderLabel, scanning, gameCount)
                        }
                    }
                }
            }
            Spacer(Modifier.height(EDGE))
        }
    }
    StatusBox()
}

internal class OnbNav(val next: () -> Unit, val skip: () -> Unit, val chooseMode: (Boolean) -> Unit)

@Composable
private fun PageMotion(transition: Transition<EnterExitState>, forward: Boolean, moving: Boolean, content: @Composable () -> Unit) {
    val a by transition.animateFloat(
        transitionSpec = {
            when {
                !moving -> snap()
                targetState == EnterExitState.Visible -> tween(PAGE_IN_MS, PAGE_OVERLAP_MS, eu.emufii.app.ui.Ease.Glide)
                else -> tween(PAGE_OUT_MS, easing = eu.emufii.app.ui.Ease.Out)
            }
        },
        label = "onb-page"
    ) { if (it == EnterExitState.Visible) 1f else 0f }
    val entering = transition.targetState == EnterExitState.Visible
    val dir = if (forward) 1f else -1f
    ShadowsFollow({ a }) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                alpha = a
                // Per draw, never a layer the size of the plate: two of those per frame held the Thor under 60.
                compositingStrategy = CompositingStrategy.ModulateAlpha
                translationX = (1f - a) * SLIDE_DP.dp.toPx() * dir * if (entering) 1f else -0.5f
                scaleX = 0.97f + 0.03f * a
                scaleY = scaleX
            }
        ) { content() }
    }
}

@Composable
private fun PageContent(page: OnbPage, s: OnbState, pages: List<OnbPage>, nav: OnbNav, folderLabel: String?, secondFolderLabel: String?, scanning: Boolean, gameCount: Int?) {
    when (page) {
        OnbPage.WELCOME -> WelcomePage(s, nav)
        OnbPage.MODE -> ModePage(s, nav)
        OnbPage.ACCOUNT -> AccountPage(s, pages, nav)
        OnbPage.NAME -> NamePage(s, pages, nav)
        OnbPage.FOLDER -> FolderPage(s, pages, nav, folderLabel, secondFolderLabel, scanning, gameCount)
        OnbPage.CONSOLES -> ConsolesPage(s, pages, nav)
        OnbPage.ARTWORK -> ArtworkPage(s, pages, nav)
        OnbPage.LAUNCH -> LaunchPage(s, pages, nav)
        OnbPage.PSP -> PspPage(s, pages, nav)
        OnbPage.PS2 -> Ps2Page(s, pages, nav)
        OnbPage.VPN -> VpnPage(s, pages, nav)
        OnbPage.BATTERY -> BatteryPage(s, pages, nav)
        OnbPage.FRIENDS -> FriendsPage(s, pages, nav)
        OnbPage.MIC -> MicPage(s, pages, nav)
        OnbPage.OVERLAY -> OverlayPage(s, pages, nav)
        OnbPage.HOME -> HomePage(s, pages, nav)
        OnbPage.LISTENER -> ListenerPage(s, pages, nav)
        OnbPage.BRIGHTNESS -> BrightnessPage(s, pages, nav)
        OnbPage.LOOK -> LookPage(s, pages, nav)
        OnbPage.SECOND -> SecondPage(s, pages, nav)
        OnbPage.RA -> RaPage(s, pages, nav)
        OnbPage.DONE -> DonePage(s, pages, nav)
    }
}

/** The page's main action: the button drawn on the plate, and what A's hint and Start run. */
@Composable
internal fun PagePrimary(
    page: OnbPage,
    s: OnbState,
    label: String,
    enabled: Boolean = true,
    preferred: Boolean = true,
    large: Boolean = false,
    kind: ButtonKind = ButtonKind.PRIMARY,
    modifier: Modifier = Modifier,
    icon: (@Composable (androidx.compose.ui.graphics.Color) -> Unit)? = null,
    publish: Boolean = true,
    sizedFor: List<String> = emptyList(),
    onClick: () -> Unit,
) {
    val latest = androidx.compose.runtime.rememberUpdatedState(onClick)
    if (LocalOnbLive.current && publish) SideEffect { s.publish(page, label, enabled, latest) { latest.value() } }
    OnbButton(label, onClick, modifier, kind = kind, enabled = enabled, preferred = s.prefer(PRIMARY_ID, preferred), large = large, sizedFor = sizedFor, icon = icon)
}

@Composable
internal fun chaptersOf(pages: List<OnbPage>): List<Pair<OnbChapter, String>> =
    OnbChapter.entries.filter { c -> pages.any { it.chapter == c } }.map { it to stringResource(chapterName(it)) }

internal fun chapterName(c: OnbChapter): Int = when (c) {
    OnbChapter.YOU -> R.string.onb_chapter_you
    OnbChapter.GAMES -> R.string.onb_chapter_games
    OnbChapter.ONLINE -> R.string.onb_chapter_online
    OnbChapter.DEVICE -> R.string.onb_chapter_device
    OnbChapter.END -> R.string.onb_chapter_end
}

private fun notificationsFinal(s: OnbState): Boolean {
    if (!s.notificationsAsked) return false
    val activity = s.context as? Activity ?: return false
    return !activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
}

internal fun notificationsBlocked(s: OnbState): Boolean =
    !s.grants.notifications && (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || notificationsFinal(s))

/** Whether a page's work is done, read from Android and the stores: the recap and X's hint follow it. */
internal fun pageDone(s: OnbState, page: OnbPage): Boolean {
    val g = s.grants
    return when (page) {
        OnbPage.WELCOME, OnbPage.MODE, OnbPage.NAME, OnbPage.CONSOLES, OnbPage.LOOK, OnbPage.SECOND, OnbPage.DONE -> true
        OnbPage.ACCOUNT -> DiscordAccount.get(s.context).choice.value != null
        OnbPage.FOLDER -> g.folder
        OnbPage.ARTWORK -> IiDb.enabled(s.context) || s.settings.steamGridDbKey.value.isNotBlank() ||
            LaunchBoxDb.state.value !is LaunchBoxState.Missing && LaunchBoxDb.state.value !is LaunchBoxState.Failed
        OnbPage.LAUNCH -> g.launchBound
        OnbPage.PSP -> g.ppsspp
        OnbPage.PS2 -> g.ps2
        OnbPage.VPN -> g.vpn
        OnbPage.BATTERY -> g.battery
        OnbPage.FRIENDS -> g.notifications
        OnbPage.MIC -> g.mic
        OnbPage.OVERLAY -> g.overlay
        OnbPage.HOME -> g.home
        OnbPage.LISTENER -> g.listener
        OnbPage.BRIGHTNESS -> g.writeSettings
        OnbPage.RA -> RetroAchievements.get(s.context).account.value.ready
    }
}

internal const val PRIMARY_ID = "primary"
internal const val ONBOARDING_VERSION = 2
private val EDGE = 16.dp
private val STRIP_TOP = 14.dp
private val STRIP_HEIGHT = 36.dp
private val STRIP_GAP = 10.dp
private const val CARD_TALLEST = 0.75f
private val CARD_MAX = 1100.dp
private const val LAUNCH_POLL_MS = 700L
private const val END_FADE_MS = 620
private const val END_SETTLE_FRAMES = 10
private const val PAGE_IN_MS = 225
private const val PAGE_OUT_MS = 115
private const val PAGE_OVERLAP_MS = 45
private const val SLIDE_DP = 18
