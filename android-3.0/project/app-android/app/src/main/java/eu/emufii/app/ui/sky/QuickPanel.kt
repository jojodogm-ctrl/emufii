package eu.emufii.app.ui.sky

import eu.emufii.app.ui.components.scrollFade
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.secondscreen.panelDisplayId
import eu.emufii.app.settings.SettingsStore
import eu.emufii.app.ui.GlassPane
import eu.emufii.app.ui.OverAll
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.dual.DualOverlay
import eu.emufii.app.ui.dual.dualScreen
import eu.emufii.app.ui.nav.LocalNavLayer
import eu.emufii.app.ui.nav.NavKey
import eu.emufii.app.ui.nav.NavLayer
import eu.emufii.app.ui.nav.NavPanelOf
import eu.emufii.app.ui.nav.NavShortcut
import eu.emufii.app.ui.screens.library.CardCycle
import eu.emufii.app.ui.screens.library.CardEntrance
import eu.emufii.app.ui.screens.library.CardLine
import eu.emufii.app.ui.screens.library.GrowCard
import eu.emufii.app.ui.screens.library.PopupFooter
import eu.emufii.app.ui.tap
import eu.emufii.app.notify.SystemNote
import eu.emufii.app.notify.SystemNotes
import eu.emufii.app.ui.nav.NavDir
import eu.emufii.app.ui.nav.NavOwner
import eu.emufii.app.ui.nav.navItem
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.nav.windowRect
import androidx.compose.ui.layout.onGloballyPositioned
import eu.emufii.app.ui.screens.library.PopupTokens
import eu.emufii.app.ui.screens.library.wellInk
import android.text.format.DateUtils
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/** The notch's popup: open, and where the notch stood when ZR or a finger opened it. */
object QuickPanel {
    var open by mutableStateOf(false)
        private set

    /** The notch's bounds in its own window's root, for the popup to grow out of. */
    internal var notch by mutableStateOf<Rect?>(null)

    /** Which side of its window the notch stands on, read with [notch]; observed, so a turned screen places the popup again. */
    internal var notchRight by mutableStateOf(true)
    internal var notchLow by mutableStateOf(true)

    fun toggle() {
        open = !open
        if (open) Sfx.notchOpen() else Sfx.notchClose()
    }

    fun close() {
        if (open) {
            open = false
            Sfx.notchClose()
        }
    }
}

/**
 * The notch's few system settings in a small plate grown out of it: Wi-Fi and Bluetooth at a glance, the volume and
 * the brightness on the pad's Left and Right, Android's settings a press away. One screen: over the app, just above
 * the notch in the bottom-right corner. Two screens: on the panel, just under its notch in the top-left corner,
 * its stops the top screen's layer's own.
 */
@Composable
internal fun QuickPanelHost() {
    val dual = dualScreen()
    val open = QuickPanel.open
    var shown by remember { mutableFloatStateOf(0f) }
    if (!open && shown == 0f) return
    val notes = remember { NotesOwner() }
    val stacked = !dual && LocalSkyLayout.current.isCompact
    val plate: @Composable (Boolean) -> Unit = { live ->
        GrowCard(
            open = open,
            anchor = QuickPanel.notch,
            edge = Color.Transparent,
            onProgress = { shown = it },
            modifier = Modifier.widthIn(max = PLATE_WIDTH).fillMaxWidth(),
            entrance = CardEntrance.Notch,
        ) { androidx.compose.runtime.CompositionLocalProvider(eu.emufii.app.ui.nav.LocalNavSoftIn provides true) { QuickFace(live, notes, stacked) } }
    }
    // The layer lasts until the plate has folded: popped at once, the page's ring grew in over the plate going out.
    NavLayer(onBack = { QuickPanel.close() }, active = open || shown > 0f) {
        NavShortcut(NavKey.R2, priority = 3) { QuickPanel.toggle() }
        NavShortcut(NavKey.X, enabled = open && notes.focused && notes.count > 0, priority = 3) { notes.dismiss() }
        NavShortcut(NavKey.Y, enabled = open && notes.clearable, priority = 3) {
            Sfx.pop()
            SystemNotes.clearAll()
        }
        // Drawn over the rail, but its stops stay this layer's: the locals travel into the overlay with it.
        val locals = androidx.compose.runtime.currentCompositionLocalContext
        if (!dual) OverAll {
            androidx.compose.runtime.CompositionLocalProvider(locals) {
                GlassPane {
                    Box(Modifier.fillMaxSize().tap(enabled = open, sound = {}) { QuickPanel.close() })
                    Box(Modifier.fillMaxSize().cornerPlace()) { plate(open) }
                }
            }
        } else {
            val home = LocalNavLayer.current
            DualOverlay {
                NavPanelOf(home) {
                    Box(Modifier.fillMaxSize().tap(enabled = open, sound = {}) { QuickPanel.close() })
                    Box(Modifier.fillMaxSize().cornerPlace()) { plate(open) }
                }
            }
        }
    }
}

/** Next to the notch, on the side of the screen it is not against: above one at the foot, under one at the top. */
private fun Modifier.cornerPlace(): Modifier = layout { measurable, constraints ->
    val edge = 12.dp.roundToPx()
    val gap = GAP.roundToPx()
    val notch = QuickPanel.notch
    val low = QuickPanel.notchLow
    val lip = if (low) notch?.top?.roundToInt() ?: (constraints.maxHeight - edge) else notch?.bottom?.roundToInt() ?: edge
    val available = (if (low) lip else constraints.maxHeight - lip) - edge - gap
    val placeable = measurable.measure(constraints.copy(
        minWidth = 0, minHeight = 0,
        maxWidth = (constraints.maxWidth - edge * 2).coerceAtLeast(0),
        maxHeight = available.coerceIn(0, constraints.maxHeight),
    ))
    layout(constraints.maxWidth, constraints.maxHeight) {
        val right = QuickPanel.notchRight
        val x = if (right) (notch?.right?.roundToInt() ?: (constraints.maxWidth - edge)) - placeable.width
        else notch?.left?.roundToInt() ?: edge
        val y = if (low) lip - gap - placeable.height else lip + gap
        placeable.place(x.coerceIn(edge, (constraints.maxWidth - placeable.width - edge).coerceAtLeast(edge)),
            y.coerceIn(edge, (constraints.maxHeight - placeable.height - edge).coerceAtLeast(edge)))
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.QuickFace(live: Boolean, notes: NotesOwner, stacked: Boolean) {
    val density = LocalDensity.current
    var settingsHeight by remember { mutableIntStateOf(0) }
    val settings = @Composable { modifier: Modifier ->
        Column(
            modifier.onSizeChanged { settingsHeight = it.height },
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) { SettingsLines(live, preferred = notes.count == 0) }
    }
    // Upright the plate is half the Thor's width: side by side, the lines' words were cut.
    if (stacked) {
        NotesColumn(live, notes, Modifier.fillMaxWidth().heightIn(max = with(density) { settingsHeight.toDp() }), fill = false)
        settings(Modifier.fillMaxWidth().padding(top = 7.dp))
    } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        NotesColumn(live, notes, Modifier.weight(0.53f).height(with(density) { settingsHeight.toDp() }))
        settings(Modifier.weight(0.47f))
    }
    // Folding away, the plate keeps the keys it showed: the layer is gone and the list no longer focused.
    val onNotes = remember { booleanArrayOf(false) }
    if (live) onNotes[0] = notes.focused && notes.count > 0
    if (onNotes[0]) PopupFooter(
        "X" to stringResource(R.string.notes_hint_dismiss),
        "Y" to stringResource(R.string.notes_clear_all),
        "ZR" to stringResource(R.string.panel_hint_back),
    ) else PopupFooter(
        "◄ ►" to stringResource(R.string.quick_hint_adjust),
        "ZR" to stringResource(R.string.panel_hint_back),
    )
}

@Composable
private fun SettingsLines(live: Boolean, preferred: Boolean) {
    val context = LocalContext.current
    val wifi = rememberWifi() > 0
    val bluetooth = rememberBluetooth()
    val volume = rememberVolume()
    val brightness = rememberBrightness()
    val open: (Intent) -> Unit = { intent ->
        QuickPanel.close()
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
    Text(
        stringResource(R.string.quick_title),
        fontSize = 15.sp,
        fontWeight = FontWeight.Black,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 4.dp, bottom = 3.dp),
    )
    CardLine(
        stringResource(R.string.quick_wifi),
        { drawWifiLine(it) },
        { open(Intent(Settings.Panel.ACTION_WIFI)) },
        live,
        preferred = preferred,
        plain = true,
        value = stringResource(if (wifi) R.string.quick_connected else R.string.quick_offline),
    )
    CardLine(
        stringResource(R.string.quick_bluetooth),
        { drawBluetooth(it) },
        { open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) },
        live,
        plain = true,
        value = stringResource(if (bluetooth) R.string.quick_on else R.string.quick_off),
    )
    CardLine(
        stringResource(R.string.quick_volume),
        { drawSpeaker(it) },
        { volume.step(1) },
        live,
        plain = true,
        cycle = CardCycle("${volume.percent} %", volume.level, volume.max + 1, turn = volume::step),
    )
    if (brightness.allowed) CardLine(
        stringResource(R.string.quick_brightness),
        { drawSun(it) },
        { brightness.step(1) },
        live,
        plain = true,
        cycle = CardCycle("${brightness.percent} %", brightness.level, BRIGHT_STEPS + 1, turn = brightness::step),
    ) else CardLine(
        stringResource(R.string.quick_brightness),
        { drawSun(it) },
        { open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, android.net.Uri.parse("package:${context.packageName}"))) },
        live,
        plain = true,
        value = stringResource(R.string.quick_allow),
    )
    CardLine(
        stringResource(R.string.quick_android),
        { drawGear(it) },
        { open(Intent(Settings.ACTION_SETTINGS)) },
        live,
        plain = true,
    )
}

/** The notifications' list as the pad walks it: Up and Down inside, Right out to the settings. */
private class NotesOwner : NavOwner() {
    var count by mutableIntStateOf(0)
    var selected by mutableIntStateOf(0)
    var clearable by mutableStateOf(false)
    var onActivate: () -> Unit = {}
    var onDismiss: () -> Unit = {}

    override fun move(dir: NavDir): Boolean {
        val next = when (dir) {
            NavDir.Up -> selected - 1
            NavDir.Down -> selected + 1
            else -> return false
        }
        if (next !in 0 until count) return false
        selected = next
        return true
    }

    fun dismiss() = onDismiss()

    override fun origin(): Rect? = itemRect(selected)
    override val cursorKey: Any? get() = selected
    override fun activate(): Boolean {
        onActivate()
        return true
    }
}

/**
 * Android's latest notifications, as its shade lists them: A or a tap opens one where it leads, X or a swipe puts
 * it away, Y clears them all. Until the player allows it, a single line leads to Android's page for it.
 */
@Composable
private fun NotesColumn(live: Boolean, owner: NotesOwner, modifier: Modifier, fill: Boolean = true) {
    val context = LocalContext.current
    val allowed = remember(QuickPanel.open) { SystemNotes.allowed(context) }
    val all by SystemNotes.notes.collectAsState()
    val notes = if (allowed) all else emptyList()
    owner.count = notes.size
    owner.clearable = notes.any { it.clearable }
    val openNote: (Int) -> Unit = { i ->
        notes.getOrNull(i)?.let { note ->
            QuickPanel.close()
            SystemNotes.open(context, note)
        }
    }
    owner.onActivate = { openNote(owner.selected) }
    owner.onDismiss = {
        notes.getOrNull(owner.selected)?.takeIf { it.clearable }?.let {
            Sfx.pop()
            SystemNotes.dismiss(it)
        }
    }
    LaunchedEffect(notes.size) { if (owner.selected >= notes.size) owner.selected = (notes.size - 1).coerceAtLeast(0) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.notes_title),
                fontSize = 15.sp,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            if (notes.isNotEmpty()) Text(
                "  ${notes.size}",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            if (owner.clearable) Text(
                stringResource(R.string.notes_clear_all),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .focusProperties { canFocus = false }
                    .tap(sound = Sfx::pop) { SystemNotes.clearAll() }
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        when {
            !allowed -> {
                Text(
                    stringResource(R.string.notes_allow_body),
                    fontSize = 12.5.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                )
                CardLine(
                    stringResource(R.string.notes_allow),
                    { drawBell(it) },
                    {
                        QuickPanel.close()
                        runCatching { context.startActivity(SystemNotes.allowIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    },
                    live,
                    plain = true,
                    value = "",
                )
            }
            notes.isEmpty() -> Box(Modifier.fillMaxWidth().weight(1f, fill), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.notes_empty),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> NotesList(notes, owner, live, openNote, Modifier.weight(1f, fill))
        }
    }
}

@Composable
private fun NotesList(notes: List<SystemNote>, owner: NotesOwner, live: Boolean, open: (Int) -> Unit, modifier: Modifier) {
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    // Layout rounds the row and gap separately. The last row must reach the scroll limit to clear the bottom fade.
    LaunchedEffect(owner.selected, scroll.viewportSize) {
        val row = with(density) { NOTE_ROW.roundToPx() }
        val gap = with(density) { NOTE_GAP.roundToPx() }
        val edge = with(density) { NOTE_EDGE.roundToPx() }
        val top = edge + owner.selected * (row + gap)
        val view = scroll.viewportSize
        if (view <= 0) return@LaunchedEffect
        val to = when {
            top - edge < scroll.value -> top - edge
            top + row + edge > scroll.value + view -> top + row + edge - view
            else -> return@LaunchedEffect
        }
        scroll.animateScrollTo(to.coerceIn(0, scroll.maxValue))
    }
    val shape = RoundedCornerShape(PopupTokens.itemCorner)
    val viewport = remember { arrayOfNulls<Rect>(1) }
    Column(
        modifier
            .fillMaxWidth()
            .onGloballyPositioned { viewport[0] = it.windowRect() }
            // The ring never leaves the list's window, gliding or scrolled to its edge: it crossed the title and the footer.
            .navTarget(owner = owner, preferred = true, enabled = live, shape = shape, ringWidth = 4.dp, ringMax = 7.dp, ringClip = { viewport[0] })
            .clipToBounds()
            .scrollFade(scroll)
            .verticalScroll(scroll)
            .padding(vertical = NOTE_EDGE),
        verticalArrangement = Arrangement.spacedBy(NOTE_GAP),
    ) {
        notes.forEachIndexed { i, note ->
            androidx.compose.runtime.key(note.key) { NoteRow(note, i, owner, open) }
        }
    }
}

@Composable
private fun noteAge(time: Long): String {
    val now = System.currentTimeMillis()
    return if (now - time < DateUtils.MINUTE_IN_MILLIS) stringResource(R.string.notes_now)
    else DateUtils.getRelativeTimeSpanString(time, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()
}

@Composable
private fun NoteRow(note: SystemNote, index: Int, owner: NotesOwner, open: (Int) -> Unit) {
    val scope = rememberCoroutineScope()
    val drag = remember { Animatable(0f) }
    val swipe = with(LocalDensity.current) { 72.dp.toPx() }
    val on = owner.selected == index && owner.focused
    val icon = remember(note.icon) { note.icon?.asImageBitmap() }
    val ink = MaterialTheme.colorScheme.onSurface
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val shape = RoundedCornerShape(PopupTokens.itemCorner)
    Row(
        Modifier
            .fillMaxWidth()
            .height(NOTE_ROW)
            .navItem(owner, index)
            .graphicsLayer {
                translationX = drag.value
                alpha = 1f - (abs(drag.value) / size.width.coerceAtLeast(1f)).coerceIn(0f, 1f)
            }
            .clip(shape)
            .background(wellInk())
            .background(if (on) ink.copy(alpha = 0.06f) else Color.Transparent)
            .pointerInput(note.key) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            if (note.clearable && abs(drag.value) > swipe) {
                                drag.animateTo(if (drag.value < 0) -size.width.toFloat() else size.width.toFloat(), tween(140))
                                Sfx.pop()
                                SystemNotes.dismiss(note)
                            } else drag.animateTo(0f, tween(160))
                        }
                    },
                    onDragCancel = { scope.launch { drag.animateTo(0f, tween(160)) } },
                    onHorizontalDrag = { change, dx ->
                        change.consume()
                        scope.launch { drag.snapTo(drag.value + dx) }
                    },
                )
            }
            .focusProperties { canFocus = false }
            .tap {
                owner.selected = index
                open(index)
            }
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(ink.copy(alpha = 0.06f))) {
            if (icon != null) Image(icon, null, Modifier.fillMaxSize())
        }
        // Lines of set heights, trimmed of the font's own leading: the block is as tall as it looks and sits centred.
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(note.app, style = NOTE_LINE, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold, color = secondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Text(
                    "  ·  " + noteAge(note.time),
                    style = NOTE_LINE,
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = secondary.copy(alpha = 0.8f),
                    maxLines = 1,
                )
            }
            if (note.title.isNotEmpty()) Text(note.title, style = NOTE_LINE, fontSize = 13.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (note.text.isNotEmpty()) Text(note.text, style = NOTE_LINE, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, color = secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private class Volume(private val audio: AudioManager?, initial: Int) {
    val max = audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15
    var level by mutableIntStateOf(initial)
    val percent get() = (level * 100f / max.coerceAtLeast(1)).roundToInt()

    fun step(by: Int) {
        val next = (level + by).coerceIn(0, max)
        if (next == level) return
        Sfx.tick()
        runCatching { audio?.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0) }
        level = next
    }
}

/** The media volume, kept in step with the console's own buttons while the popup is open. */
@Composable
private fun rememberVolume(): Volume {
    val context = LocalContext.current
    val audio = remember(context) { context.getSystemService(AudioManager::class.java) }
    val volume = remember(audio) { Volume(audio, audio?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                audio?.let { volume.level = it.getStreamVolume(AudioManager.STREAM_MUSIC) }
            }
        }
        context.registerReceiver(receiver, IntentFilter("android.media.VOLUME_CHANGED_ACTION"))
        onDispose { context.unregisterReceiver(receiver) }
    }
    return volume
}

private class Brightness(private val context: Context, private val dual: Boolean) {
    val allowed = Settings.System.canWrite(context)
    var level by mutableIntStateOf(
        (runCatching { Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) }.getOrDefault(128) * BRIGHT_STEPS / 255f).roundToInt()
    )
    val percent get() = level * 100 / BRIGHT_STEPS

    fun step(by: Int) {
        val panel = if (dual) panelDisplayId(context) else null
        val next = (level + by).coerceIn(1, BRIGHT_STEPS)
        if (next == level && panel == null) return
        val fraction = next.toFloat() / BRIGHT_STEPS
        val applied = runCatching {
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, (fraction * 255f).roundToInt())
        }.getOrDefault(false)
        if (!applied) return
        if (panel != null) {
            val displays = context.getSystemService(DisplayManager::class.java)
            val hardware = displays != null && Build.VERSION.SDK_INT >= 36 &&
                Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1 && runCatching {
                    displays.setBrightness(panel, fraction * 100f, DisplayManager.BRIGHTNESS_UNIT_PERCENTAGE)
                }.isSuccess
            // Older Android builds restrict hardware brightness on secondary displays to system apps.
            SettingsStore.get(context).setPanelDimming(if (hardware) 0f else 1f - fraction.pow(1f / 2.2f))
        }
        if (next != level) Sfx.tick()
        level = next
    }
}

/** The screen's own brightness; Android lets an app write it only once the player allowed it in Android's settings. */
@Composable
private fun rememberBrightness(): Brightness {
    val context = LocalContext.current
    val dual = dualScreen()
    return remember(context, QuickPanel.open, dual) { Brightness(context.applicationContext, dual) }
}

/**
 * Whether Bluetooth is on. Android 13 lets no app switch it on or off itself, so the line opens Android's Bluetooth
 * page, where the switch is.
 */
@Composable
private fun rememberBluetooth(): Boolean {
    val context = LocalContext.current
    val adapter = remember(context) { context.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter }
    var on by remember { mutableStateOf(runCatching { adapter?.isEnabled == true }.getOrDefault(false)) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                on = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.STATE_OFF) == BluetoothAdapter.STATE_ON
            }
        }
        context.registerReceiver(receiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
        onDispose { context.unregisterReceiver(receiver) }
    }
    return on
}

private fun DrawScope.stroke(width: Float = 0.1f) = Stroke(size.minDimension * width, cap = StrokeCap.Round)

private fun DrawScope.drawWifiLine(c: Color) {
    val s = size.minDimension
    val centre = Offset(size.width / 2f, size.height * 0.78f)
    for (r in listOf(0.62f, 0.4f)) {
        val radius = s * r
        drawArc(c, -135f, 90f, false, Offset(centre.x - radius, centre.y - radius), Size(radius * 2, radius * 2), style = stroke())
    }
    drawCircle(c, s * 0.08f, centre)
}

private fun DrawScope.drawBluetooth(c: Color) {
    val s = size.minDimension
    val x = size.width / 2f
    val path = androidx.compose.ui.graphics.Path().apply {
        moveTo(x - s * 0.22f, s * 0.3f)
        lineTo(x + s * 0.2f, s * 0.68f)
        lineTo(x, s * 0.86f)
        lineTo(x, s * 0.14f)
        lineTo(x + s * 0.2f, s * 0.32f)
        lineTo(x - s * 0.22f, s * 0.7f)
    }
    drawPath(path, c, style = Stroke(size.minDimension * 0.09f, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
}

internal fun DrawScope.drawSpeaker(c: Color) {
    val s = size.minDimension
    val path = androidx.compose.ui.graphics.Path().apply {
        moveTo(s * 0.14f, s * 0.38f)
        lineTo(s * 0.32f, s * 0.38f)
        lineTo(s * 0.52f, s * 0.2f)
        lineTo(s * 0.52f, s * 0.8f)
        lineTo(s * 0.32f, s * 0.62f)
        lineTo(s * 0.14f, s * 0.62f)
        close()
    }
    drawPath(path, c)
    drawArc(c, -50f, 100f, false, Offset(s * 0.42f, s * 0.3f), Size(s * 0.4f, s * 0.4f), style = stroke(0.08f))
}

private fun DrawScope.drawSun(c: Color) {
    val s = size.minDimension
    val centre = Offset(size.width / 2f, size.height / 2f)
    drawCircle(c, s * 0.17f, centre)
    for (i in 0 until 8) {
        val a = Math.toRadians(i * 45.0)
        val from = centre + Offset((kotlin.math.cos(a) * s * 0.3f).toFloat(), (kotlin.math.sin(a) * s * 0.3f).toFloat())
        val to = centre + Offset((kotlin.math.cos(a) * s * 0.42f).toFloat(), (kotlin.math.sin(a) * s * 0.42f).toFloat())
        drawLine(c, from, to, s * 0.08f, StrokeCap.Round)
    }
}

private fun DrawScope.drawBell(c: Color) {
    val s = size.minDimension
    val x = size.width / 2f
    val path = androidx.compose.ui.graphics.Path().apply {
        moveTo(x - s * 0.32f, s * 0.72f)
        lineTo(x - s * 0.26f, s * 0.42f)
        quadraticTo(x - s * 0.24f, s * 0.14f, x, s * 0.14f)
        quadraticTo(x + s * 0.24f, s * 0.14f, x + s * 0.26f, s * 0.42f)
        lineTo(x + s * 0.32f, s * 0.72f)
        close()
    }
    drawPath(path, c)
    drawCircle(c, s * 0.08f, Offset(x, s * 0.84f))
}

private fun DrawScope.drawGear(c: Color) {
    val s = size.minDimension
    val centre = Offset(size.width / 2f, size.height / 2f)
    for (i in 0 until 8) {
        val a = Math.toRadians(i * 45.0)
        val from = centre + Offset((kotlin.math.cos(a) * s * 0.26f).toFloat(), (kotlin.math.sin(a) * s * 0.26f).toFloat())
        val to = centre + Offset((kotlin.math.cos(a) * s * 0.4f).toFloat(), (kotlin.math.sin(a) * s * 0.4f).toFloat())
        drawLine(c, from, to, s * 0.13f, StrokeCap.Round)
    }
    drawCircle(c, s * 0.28f, centre, style = stroke(0.1f))
}

private val PLATE_WIDTH = 640.dp
private val NOTE_ROW = 64.dp
private val NOTE_LINE = androidx.compose.ui.text.TextStyle(
    platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
        androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
        androidx.compose.ui.text.style.LineHeightStyle.Trim.Both,
    ),
)
private val NOTE_GAP = 5.dp
private val NOTE_EDGE = 8.dp
private val GAP = 8.dp
private const val BRIGHT_STEPS = 10
