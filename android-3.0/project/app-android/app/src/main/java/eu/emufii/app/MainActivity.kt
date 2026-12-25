package eu.emufii.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import eu.emufii.app.secondscreen.PanelLent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import eu.emufii.app.notify.AppForeground
import eu.emufii.app.notify.Notifications
import eu.emufii.app.secondscreen.SecondScreenHost
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import eu.emufii.app.settings.BatteryAsk
import eu.emufii.app.settings.SettingsStore
import eu.emufii.app.ui.EmufiiApp
import eu.emufii.app.ui.theme.EmufiiTheme
import eu.emufii.app.wg.EmufiiWgManager
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.nav.Nav
import eu.emufii.app.update.AppUpdates

/** [onDenied] must tear down the session already created on the coordinator. */
fun interface EnsureVpnPermission {
    operator fun invoke(onGranted: () -> Unit, onDenied: () -> Unit)
}

val LocalEnsureVpnPermission =
    compositionLocalOf { EnsureVpnPermission { granted, _ -> granted() } }

class MainActivity : ComponentActivity() {

    private companion object {
        var live: java.lang.ref.WeakReference<MainActivity>? = null
    }

    private val launcherContent = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }
    private var started = false

    private fun updateContentLifecycle() {
        launcherContent.lifecycle.currentState =
            if (started || PanelLent.upperApp) Lifecycle.State.STARTED else Lifecycle.State.CREATED
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(eu.emufii.app.settings.SettingsStore.legacyLocaleContext(newBase))
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) PanelLent.returnToTop()
    }

    // The Thor keeps the focus on each screen apart: an app closed on the panel hands the keys to its own launcher
    // there, and Emufii learns the player is back only from a touch on the top screen.
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
            PanelLent.returnToTop()
            eu.emufii.app.ui.nav.Nav.lastInputAt = android.os.SystemClock.uptimeMillis()
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onResume() {
        super.onResume()
        if (PanelLent.upperApp) PanelLent.returnToTop()
        eu.emufii.app.library.PlayLog.resumed()
        AppForeground.set(true)
        eu.emufii.app.profile.DeviceSession.activate()
        Notifications.PendingOpen.offer(intent)
        // Posted: on the first resume the RenderThread is started only once the window is added.
        window.decorView.post { eu.emufii.app.ui.FrameBoost.apply() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        Notifications.PendingOpen.offer(intent)
    }

    /** Ahead of Compose: with nothing focused, Compose's own traversal would grab the top-left control. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        Nav.pre(event, window.decorView) || super.dispatchKeyEvent(event) || Nav.post(event, window.decorView)

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean =
        Nav.motion(ev, window.decorView) || super.dispatchGenericMotionEvent(ev)

    override fun onPause() {
        super.onPause()
        eu.emufii.app.ui.FrameBoost.release()
        if (!isChangingConfigurations) eu.emufii.app.library.PlayLog.paused()
        AppForeground.set(false)
    }

    override fun onStart() {
        super.onStart()
        started = true
        updateContentLifecycle()
        AppForeground.setShown(true)
        eu.emufii.app.library.PlayLog.back()
    }

    /** Android draws the splash before any of Emufii runs: it is told the theme now, for the next launch. */
    private fun applySplashTheme(theme: eu.emufii.app.settings.AppTheme) {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) return
        val style = when (theme) {
            eu.emufii.app.settings.AppTheme.LIGHT -> R.style.Theme_Emufii_Launch_Light
            eu.emufii.app.settings.AppTheme.OLED -> R.style.Theme_Emufii_Launch_Oled
            eu.emufii.app.settings.AppTheme.DARK -> R.style.Theme_Emufii_Launch_Dark
            eu.emufii.app.settings.AppTheme.SYSTEM -> R.style.Theme_Emufii_Launch_System
        }
        runCatching { splashScreen.setSplashScreenTheme(style) }
    }

    override fun onDestroy() {
        launcherContent.lifecycle.currentState = Lifecycle.State.DESTROYED
        if (live?.get() === this) {
            if (!isChangingConfigurations) PanelLent.returnToTop()
            live = null
        }
        super.onDestroy()
    }

    override fun onStop() {
        super.onStop()
        started = false
        updateContentLifecycle()
        AppForeground.setShown(false)
        if (!isChangingConfigurations) eu.emufii.app.library.PlayLog.left()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Taking the home role starts a second instance in a home task while the first stays in its own: the pad's
        // navigator and the panel answered the hidden one, and the screen in front took no key at all.
        live?.get()?.takeIf { it !== this && !it.isFinishing && !it.isDestroyed }?.finishAndRemoveTask()
        live = java.lang.ref.WeakReference(this)
        eu.emufii.discord.DiscordSocial.attach(this)
        eu.emufii.app.library.PlayLog.init(this)
        eu.emufii.app.library.GameOverrides.init(this)
        eu.emufii.app.library.GameFolders.init(this)
        eu.emufii.app.library.PileFronts.init(this)
        eu.emufii.app.library.LastPlayed.init(this)
        eu.emufii.app.ui.screens.library.HomePages.init(this)
        eu.emufii.app.library.GameInfoStore.init(this)
        eu.emufii.app.artwork.LaunchBoxDb.init(this)
        eu.emufii.app.theme.ThemeStore.awaitStartup()
        if (eu.emufii.app.theme.ThemeStore.takeFellBack(this)) eu.emufii.app.ui.notify.Notices.info(getString(R.string.themes_fell_back))
        // Decoded before the first screen: loaded lazily, the first hover is silent.
        Sfx.prepare(this)
        // First added, so the lowest: any page's BackHandler runs ahead of it.
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = Nav.backFromSystem(window.decorView)
        })
        enableEdgeToEdge()
        // The Thor's d-pad arrives as hat axes, which Android holds back to the next frame like a finger's moves: a
        // press then waited up to a frame before the cursor saw it. Keys were never held.
        window.decorView.requestUnbufferedDispatch(android.view.InputDevice.SOURCE_CLASS_JOYSTICK)
        updateContentLifecycle()
        lifecycleScope.launch {
            snapshotFlow { PanelLent.upperApp }.collect { updateContentLifecycle() }
        }
        AppUpdates.get(this)?.let { updates ->
            lifecycleScope.launch {
                repeatOnLifecycle(Lifecycle.State.RESUMED) { updates.monitorForeground() }
            }
        }
        // The panel inherits this composition even when Android stops the activity on the main display.
        val recomposer = window.decorView.createLifecycleAwareWindowRecomposer(lifecycle = launcherContent.lifecycle)
        setContent(parent = recomposer) {
            eu.emufii.app.ui.QuietSemantics()
            val pending = remember { mutableStateOf<Pair<() -> Unit, () -> Unit>?>(null) }
            val vpnLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult()
            ) { result: ActivityResult ->
                val cb = pending.value
                pending.value = null
                if (result.resultCode == RESULT_OK) cb?.first?.invoke() else cb?.second?.invoke()
            }
            val batteryNext = remember { mutableStateOf<(() -> Unit)?>(null) }
            val batteryLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult()
            ) {
                batteryNext.value?.invoke()
                batteryNext.value = null
            }
            // Asked once, at the first session: the answer goes ahead either way.
            val withBattery: (() -> Unit) -> Unit = { next ->
                if (!BatteryAsk.dueAtSession(this@MainActivity)) {
                    next()
                } else {
                    BatteryAsk.markAsked(this@MainActivity)
                    batteryNext.value = next
                    runCatching { batteryLauncher.launch(BatteryAsk.intent(this@MainActivity)) }
                        .onFailure { batteryNext.value = null; next() }
                }
            }
            val ensureVpn = EnsureVpnPermission { onGranted, onDenied ->
                val granted = { withBattery(onGranted) }
                val prep: Intent? = EmufiiWgManager.prepare(this@MainActivity)
                if (prep == null) granted()
                else {
                    pending.value = granted to onDenied
                    vpnLauncher.launch(prep)
                }
            }

            // Hoisted out of EmufiiApp so theme and settings page share one store.
            val settings = remember { SettingsStore.get(this@MainActivity) }
            val wanted by settings.theme.collectAsStateWithLifecycle()
            if (eu.emufii.app.ui.ScreenFade.shownTheme == null) eu.emufii.app.ui.ScreenFade.shownTheme = wanted
            val theme = eu.emufii.app.ui.ScreenFade.shownTheme ?: wanted
            val moving = eu.emufii.app.ui.rememberAnimationsEnabled()
            LaunchedEffect(wanted) {
                applySplashTheme(wanted)
                // The value under the cursor changes first, on its own: taken in the middle of its change, the fade's
                // picture held the two words over each other for the whole fade.
                if (wanted != theme && moving) kotlinx.coroutines.delay(eu.emufii.app.ui.screens.settings.EXPLAIN_VALUE_MS.toLong() + 16)
                if (wanted != theme) eu.emufii.app.ui.ScreenFade.around(this@MainActivity, moving, change = {
                    eu.emufii.app.ui.ScreenFade.shownTheme = settings.theme.value
                })
            }
            val dark = theme.isDark(isSystemInDarkTheme())

            val view = LocalView.current
            SideEffect {
                WindowCompat.getInsetsController(window, view).run {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                    // A frontend: Wi-Fi, battery and time are in the notch, Android's own bar stays out of sight,
                    // a swipe from the top still shows it for a moment.
                    systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
                }
            }

            val secondScreen by settings.secondScreen.collectAsStateWithLifecycle()
            SecondScreenHost(enabled = secondScreen)

            EmufiiTheme(darkTheme = dark, oled = theme.isOled) {
                CompositionLocalProvider(LocalEnsureVpnPermission provides ensureVpn) {
                    androidx.compose.foundation.layout.Box {
                        EmufiiApp(settings = settings)
                        eu.emufii.app.ui.ScreenFade.Host()
                    }
                }
            }
        }
    }
}
