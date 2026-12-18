package eu.emufii.app.party

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.Display
import android.view.WindowManager
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.NotificationCompat
import eu.emufii.app.MainActivity
import eu.emufii.app.R
import eu.emufii.app.ds.DsSessionManager
import eu.emufii.app.notify.AppForeground
import eu.emufii.app.secondscreen.SecondScreenWindowOwner
import eu.emufii.app.secondscreen.panelDisplayId
import eu.emufii.app.secondscreen.watchDisplays
import eu.emufii.app.settings.SettingsStore
import eu.emufii.app.ui.nav.NavLayer
import eu.emufii.app.ui.theme.EmufiiTheme
import eu.emufii.dshle.DsHleRuntime
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class PartyService : Service() {
    private var view: ComposeView? = null
    private var manager: WindowManager? = null
    private var owner: SecondScreenWindowOwner? = null
    private var expanded by mutableStateOf(false)
    private var preferLower: Boolean? = null
    private var lowerDisplayId by mutableStateOf<Int?>(null)
    private var displayListener: DisplayManager.DisplayListener? = null
    private var voiceTab by mutableStateOf(true)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching = false

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "leave") { PartyController.leave(); stopSelf(); return START_NOT_STICKY }
        if (intent?.action == OPEN_MENU && !AppForeground.launcherShown.value) expanded = true
        val notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(NotificationChannel("party", "Salon Emufii", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, PartyGatewayActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val leave = PendingIntent.getService(this, 1, Intent(this, PartyService::class.java).setAction("leave"), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, "party").setSmallIcon(android.R.drawable.ic_menu_myplaces)
            .setContentTitle("Salon Emufii").setContentText("Salon de jeu actif")
            .setContentIntent(open).setOngoing(true).addAction(0, "Quitter", leave).build()
        startForeground(731, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        PartyController.refreshVoice(this)
        if (!watching) {
            watching = true
            displayListener = getSystemService(DisplayManager::class.java).watchDisplays(::refreshDisplays)
            scope.launch { SettingsStore.get(this@PartyService).secondScreen.collect { refreshDisplays() } }
            scope.launch {
                AppForeground.launcherShown.collect { front ->
                    if (front) { expanded = false; voiceTab = true }
                    render()
                }
            }
            scope.launch {
                VoiceSession.state.map { it != null }.distinctUntilChanged().collect {
                    if (!it) { expanded = false; preferLower = null; voiceTab = true }
                    render()
                    if (!it && !PartyController.active) stopSelf()
                }
            }
            scope.launch {
                var previous = ""
                var previousSession: String? = null
                PartyController.state.collect { state ->
                    val game = state.party?.games?.firstOrNull { state.memberId in it.players }
                    val command = game?.let { "${it.id}:${it.generation}:${it.running}" }.orEmpty()
                    if (command != previous) {
                        val sessionCode = game?.sessionCode ?: previousSession
                        val ds = sessionCode?.let { DsSessionManager.get(this@PartyService).session.value }
                        val showingGame = ds != null && ds.hasHleLobby && ds.code == sessionCode &&
                            (ds.launching || ds.runtimeActive || DsHleRuntime.active.value)
                        if (!showingGame && (game != null || previous.isNotEmpty())) {
                            startActivity(Intent(this@PartyService, MainActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
                        }
                        previous = command
                        previousSession = game?.sessionCode
                    }
                    if (state.party == null && VoiceSession.state.value == null) { hide(); stopSelf() }
                }
            }
        }
        render()
        return START_NOT_STICKY
    }

    private fun refreshDisplays() {
        val id = if (SettingsStore.get(this).secondScreen.value) panelDisplayId(this) else null
        if (id != lowerDisplayId) {
            lowerDisplayId = id
            render()
        }
    }
    private fun hide() {
        view?.let { runCatching { manager?.removeView(it) } }
        view?.disposeComposition()
        owner?.detach()
        view = null
        owner = null
        manager = null
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (view != null) {
            hide()
            render()
        }
    }

    private fun render() {
        if (!voiceOverlayVisible(AppForeground.launcherShown.value, VoiceSession.state.value) || !Settings.canDrawOverlays(this)) {
            hide()
            return
        }
        val displays = getSystemService(DisplayManager::class.java)
        val panel = lowerDisplayId?.let(displays::getDisplay)?.takeIf { it.isValid && it.state == Display.STATE_ON }
        val target = panel.takeIf { preferLower ?: expanded } ?: displays.getDisplay(Display.DEFAULT_DISPLAY) ?: return hide()
        val onPanel = target.displayId != Display.DEFAULT_DISPLAY
        val previous = view?.takeIf { it.display?.displayId == target.displayId }
        if (previous == null) hide()
        val windowContext = previous?.context ?: createWindowContext(target, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        val windows = windowContext.getSystemService(WindowManager::class.java)
        manager = windows
        val density = windowContext.resources.displayMetrics.density
        val size = if (expanded) WindowManager.LayoutParams.MATCH_PARENT else WindowManager.LayoutParams.WRAP_CONTENT
        val flags = if (expanded) 0 else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        val layout = WindowManager.LayoutParams(size, size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            if (!expanded) {
                x = (8 * density).toInt()
                y = (8 * density).toInt()
            }
        }
        if (previous != null) {
            windows.updateViewLayout(previous, layout)
            return
        }
        val windowOwner = SecondScreenWindowOwner()
        owner = windowOwner
        view = ComposeView(windowContext).apply {
            windowOwner.attachTo(this)
            setContent {
                val settings = SettingsStore.get(this@PartyService)
                val theme by settings.theme.collectAsState()
                var bubble by remember { mutableStateOf<Rect?>(null) }
                EmufiiTheme(darkTheme = theme.isDark(isSystemInDarkTheme()), oled = theme.isOled) {
                    val call = VoiceSession.state.collectAsState().value ?: return@EmufiiTheme
                    if (expanded) {
                        val fold = { expanded = false; voiceTab = true; render() }
                        if (android.os.Build.VERSION.SDK_INT >= 33) {
                            DisposableEffect(Unit) {
                                val dispatcher = findOnBackInvokedDispatcher()
                                val back = android.window.OnBackInvokedCallback { fold() }
                                dispatcher?.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, back)
                                onDispose { dispatcher?.unregisterOnBackInvokedCallback(back) }
                            }
                        }
                        NavLayer(onBack = fold, modifier = Modifier.fillMaxSize()) {
                            val anchor = bubble.takeUnless { onPanel }
                            VoiceMenuPlacement(onPanel, anchor, fold) {
                                PartyPanel(call, PartyController.state.collectAsState().value, lowerDisplayId != null, onPanel, anchor,
                                    voiceTab, onTab = { voiceTab = it }, onFold = fold, onDisplay = { preferLower = !onPanel; render() },
                                    onLeave = { PartyController.leave() },
                                    onLauncher = {
                                        fold()
                                        startActivity(Intent(this@PartyService, MainActivity::class.java)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
                                    })
                            }
                        }
                    } else Column {
                        VoiceBubble(call, onOpen = { expanded = true; render() },
                            modifier = Modifier.onGloballyPositioned {
                                bubble = it.boundsInRoot().translate(8f * density, 8f * density)
                            }, discreet = settings.discreetBubbles.collectAsState().value)
                        InviteToasts()
                    }
                }
            }
        }
        windows.addView(view, layout)
    }
    override fun onDestroy() {
        displayListener?.let { getSystemService(DisplayManager::class.java).unregisterDisplayListener(it) }
        scope.cancel()
        hide()
        super.onDestroy()
    }
    companion object {
        private const val OPEN_MENU = "eu.emufii.app.party.OPEN_MENU"
        fun open(context: Context) = context.startActivity(Intent(context, PartyGatewayActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        fun show(context: Context, openMenu: Boolean = false) = context.startForegroundService(
            Intent(context, PartyService::class.java).apply { if (openMenu) action = OPEN_MENU }
        )
        fun stop(context: Context) = context.stopService(Intent(context, PartyService::class.java))
    }
}
