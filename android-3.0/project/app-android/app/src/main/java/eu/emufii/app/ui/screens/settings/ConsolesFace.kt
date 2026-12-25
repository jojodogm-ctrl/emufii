package eu.emufii.app.ui.screens.settings

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.library.Backend
import eu.emufii.app.library.Console
import eu.emufii.app.library.ConsoleSetup
import eu.emufii.app.library.EmulatorChoices
import eu.emufii.app.library.EmulatorPick
import eu.emufii.app.library.EmulatorVariant
import eu.emufii.app.library.emulatorIcon
import eu.emufii.app.ui.Motion
import eu.emufii.app.ui.components.ConsoleSetupDialog
import eu.emufii.app.ui.components.Leaving
import eu.emufii.app.ui.notify.Notices
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.wfc.MelonDsPackage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class ConsoleMenu {
    var selected by mutableStateOf(Console.entries.first())
    var choices by mutableStateOf(emptyMap<Console, EmulatorChoices>())
    var revision by mutableIntStateOf(0)
    var icons by mutableStateOf(emptyMap<Pair<String, Long>, ImageBitmap?>())

    fun icon(option: EmulatorVariant?) = option?.let { icons[it.packageName to it.lastUpdate] }

    fun leading(option: EmulatorVariant?): (@Composable () -> Unit)? {
        val icon = icon(option) ?: return null
        return { Image(icon, contentDescription = null, modifier = Modifier.size(26.dp)) }
    }
}

@Composable
internal fun ObserveEmulators(host: SettingsHost) {
    val context = host.context
    val menu = host.consoles
    LifecycleResumeEffect(context) {
        menu.revision++
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { menu.revision++ }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onPauseOrDispose { context.unregisterReceiver(receiver) }
    }
    LaunchedEffect(menu.revision) {
        val previous = menu.icons
        val (choices, icons) = withContext(Dispatchers.IO) {
            val choices = EmulatorPick.once { Console.entries.associateWith { EmulatorPick.choices(context, it) } }
            val apps = choices.values.flatMap { it.variants }.distinctBy { it.packageName }
            val icons = apps.associate { app ->
                val key = app.packageName to app.lastUpdate
                key to (previous[key] ?: emulatorIcon(context, app.packageName))
            }
            choices to icons
        }
        menu.icons = icons
        menu.choices = choices
    }
}

internal fun consoleCursor(shape: Shape): @Composable (Boolean) -> Modifier = { focused ->
    val accent = accentUi()
    val color by animateColorAsState(
        if (focused) accent else accent.copy(alpha = 0f),
        Motion.tween(if (focused) 85 else 55),
        label = "console-cursor"
    )
    Modifier.border(2.5.dp, color, shape)
}

internal val Console.displayName: String
    get() = when (this) {
        Console.DS, Console.THREE_DS, Console.SWITCH -> "Nintendo $label"
        Console.PS2 -> "PlayStation 2"
        else -> label
    }

internal val Console.recommendedEmulator: String
    get() = if (this == Console.DS) "WatermelonDS" else backend.emulatorName

internal val Console.recommendation: String?
    get() = when (this) {
        Console.DS -> MelonDsPackage.EDITION_URL
        Console.THREE_DS -> "https://github.com/azahar-emu/azahar/releases/latest"
        Console.PS2 -> "https://github.com/ARMSX2/ARMSX2/releases/latest"
        Console.SWITCH -> "https://github.com/jojodogm-ctrl/emufii/wiki/3DS-and-NS#sw"
        Console.GAMECUBE, Console.WII -> "https://github.com/jojodogm-ctrl/emufii/wiki/GC-and-RVL"
        Console.PSP -> "https://github.com/jojodogm-ctrl/emufii/wiki/PSP-and-PS2#psp"
        else -> null
    }

@Composable
internal fun ConsolesFace(host: SettingsHost, back: () -> Unit) {
    val hidden by host.settingsStore.hiddenConsoles.collectAsStateWithLifecycle()
    FaceHeader(
        stringResource(R.string.settings_page_consoles),
        stringResource(R.string.console_count, Console.entries.size - hidden.size, Console.entries.size),
        back,
    )
    val all = hidden.isEmpty()
    val firstSolo = Console.entries.firstOrNull { it.backend == Backend.NONE }
    SettingLine(
        id = "consoles-all",
        label = stringResource(if (all) R.string.console_hide_all else R.string.console_show_all),
        glyph = if (all) SettingGlyph.Hide else SettingGlyph.Eye,
        onClick = { host.settingsStore.setAllConsolesVisible(!all) },
        body = stringResource(R.string.consoles_pick_body),
    )
    Console.entries.forEach { console ->
        if (console == firstSolo) Caption(stringResource(R.string.console_only_solo))
        val shown = console !in hidden
        val id = "console-${console.name}"
        SettingLine(
            id = id,
            console = console,
            label = console.displayName,
            glyph = if (shown) SettingGlyph.Console else SettingGlyph.Hide,
            first = console == Console.entries.first(),
            value = stringResource(if (shown) R.string.console_visible else R.string.console_hidden),
            tone = if (shown) RowTone.GOOD else RowTone.NORMAL,
            chevron = true,
            onClick = {
                host.consoles.selected = console
                host.nav.open(SettingsFace.ConsoleDetail, id)
            },
        )
    }
    LaunchLine(host)
}

@Composable
internal fun ConsoleDetail(host: SettingsHost, back: () -> Unit) {
    val menu = host.consoles
    val console = menu.selected
    val choices = menu.choices[console]
    val hidden by host.settingsStore.hiddenConsoles.collectAsStateWithLifecycle()
    val shown = console !in hidden
    FaceHeader(console.displayName, null, back)
    SettingLine(
        id = "visible",
        label = stringResource(R.string.console_library),
        glyph = SettingGlyph.Eye,
        first = true,
        toggle = shown,
        onClick = { host.settingsStore.setConsoleVisible(console, !shown) },
    )
    if (choices != null) {
        ModeLine(host, choices, multiplayer = false)
        if (console.backend != Backend.NONE) ModeLine(host, choices, multiplayer = true)
    }
    SettingLine(
        id = "player-settings",
        label = stringResource(R.string.console_player_settings),
        glyph = SettingGlyph.Sliders,
        opens = SettingsFace.ConsolePlayer,
    )
    if (console in ConsoleSetup.consoles) {
        var setup by remember { mutableStateOf(false) }
        val summary = remember(setup, console) {
            if (ConsoleSetup.done(host.context, console)) {
                val values = ConsoleSetup.load(host.context, console, "")
                listOfNotNull(
                    values.name.takeIf { console == Console.DS },
                    ConsoleSetup.languageNames[ConsoleSetup.languages(console).getOrNull(values.language)],
                ).joinToString(" · ")
            } else null
        }
        SettingLine(
            id = "setup",
            label = stringResource(R.string.console_setup_line),
            glyph = SettingGlyph.Globe,
            chevron = true,
            onClick = { setup = true },
            sub = summary ?: stringResource(R.string.console_setup_not_yet),
        )
        Leaving(console.takeIf { setup }) {
            ConsoleSetupDialog(it, stringResource(R.string.console_setup_save), onDone = { setup = false }, onDismiss = { setup = false })
        }
    }
}

@Composable
internal fun modeTitle(console: Console, multiplayer: Boolean) = stringResource(when {
    !multiplayer -> R.string.console_solo
    console == Console.DS -> R.string.console_external_multi
    else -> R.string.console_multi
})

@Composable
private fun ModeLine(host: SettingsHost, choices: EmulatorChoices, multiplayer: Boolean) {
    val console = choices.console
    val selected = if (multiplayer) choices.multiplayer else choices.solo
    val link = console.recommendation.takeIf { multiplayer && selected == null }
    val title = modeTitle(console, multiplayer)
    val glyph = if (multiplayer) SettingGlyph.Online else SettingGlyph.User
    if (link == null && (selected == null || multiplayer && console.backend == Backend.EMUFII)) {
        FactLine(title, selected?.label ?: stringResource(R.string.console_absent), glyph)
        return
    }
    val face = if (multiplayer) SettingsFace.MultiEmulator else SettingsFace.SoloEmulator
    SettingLine(
        id = face.name,
        label = title,
        glyph = if (link != null) SettingGlyph.Download else glyph,
        leading = host.consoles.leading(selected),
        sub = selected?.label ?: stringResource(R.string.console_get, console.recommendedEmulator),
        chevron = true,
        onClick = {
            if (link == null) host.nav.open(face, face.name)
            else if (!host.openUrl(link)) Notices.error(host.context.getString(R.string.credit_link_unavailable, link))
        },
    )
}

@Composable
internal fun EmulatorFace(host: SettingsHost, face: SettingsFace, back: () -> Unit) {
    val menu = host.consoles
    val console = menu.selected
    val choices = menu.choices[console] ?: return
    val multi = face == SettingsFace.MultiEmulator
    val options = if (multi) choices.online else choices.soloVariants
    val stored = if (multi) choices.multiplayerKey else choices.soloKey
    val active = options.firstOrNull { it.key == stored }
    FaceHeader(modeTitle(console, multi), console.displayName, back)
    val auto = choices.automatic(options)
    fun choose(option: EmulatorVariant?) {
        EmulatorPick.choose(host.context, console, multi, option?.key)
        val updated = if (multi) choices.copy(multiplayerKey = option?.key) else choices.copy(soloKey = option?.key)
        menu.choices = menu.choices + (console to updated)
        menu.revision++
        back()
    }
    SettingLine(
        id = "auto",
        label = stringResource(R.string.console_auto),
        sub = auto?.label ?: stringResource(R.string.console_absent),
        glyph = if (active == null) SettingGlyph.Check else SettingGlyph.Magic,
        value = if (active == null) stringResource(R.string.console_selected) else null,
        tone = RowTone.GOOD,
        first = active == null,
        onClick = { choose(null) },
    )
    val labels = options.groupingBy { it.label }.eachCount()
    options.forEach { option ->
        key(option.key) {
            val current = option == active
            SettingLine(
                id = option.key,
                label = option.label,
                sub = if (labels[option.label] != 1) option.key else option.version,
                glyph = if (current) SettingGlyph.Check else SettingGlyph.Console,
                leading = menu.leading(option),
                value = if (current) stringResource(R.string.console_selected) else null,
                tone = RowTone.GOOD,
                first = current,
                onClick = { choose(option) },
            )
        }
    }
}
