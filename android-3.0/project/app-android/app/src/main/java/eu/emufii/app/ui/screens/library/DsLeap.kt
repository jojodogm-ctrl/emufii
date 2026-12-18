package eu.emufii.app.ui.screens.library

import eu.emufii.app.ui.theme.themeColor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import eu.emufii.app.R
import eu.emufii.app.ds.DsCatalog
import eu.emufii.app.ds.DsRuntimeProfile
import eu.emufii.app.library.Console
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.components.GhostButton
import eu.emufii.app.ui.components.PadDialog
import eu.emufii.app.ui.components.PadDialogText
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.PillShape
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal object DsCartridgeProfiles {
    private data class Copy(val uri: Uri, val size: Long, val addedAt: Long)
    private val read = mutableStateMapOf<Copy, DsRuntimeProfile?>()
    private val asked = ConcurrentHashMap.newKeySet<Copy>()
    private val checks = Semaphore(2)

    // Not the screen's: a cover scrolled away mid-read threw the hash away and started it over the next time.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun eligible(rom: Rom): Boolean = DsCatalog.enabled && eu.emufii.dshle.DsHleRuntime.supported &&
        rom.console == Console.DS

    fun of(rom: Rom): DsRuntimeProfile? =
        if (eligible(rom)) read[Copy(rom.uri, rom.size, rom.addedAt)] else null

    fun ask(context: Context, rom: Rom) {
        val copy = Copy(rom.uri, rom.size, rom.addedAt)
        if (!asked.add(copy)) return
        val app = context.applicationContext
        scope.launch {
            try {
                // The library's own read when it has one: assessed, every DS cartridge was hashed whole at each start.
                val identity = DsCatalog.hinted(app, rom) ?: checks.withPermit { DsCatalog.assess(app, rom.uri) }
                read[copy] = identity.profile?.takeIf { it.availableForLaunch }
            } catch (_: Exception) {
                asked.remove(copy)
            }
        }
    }
}

@Composable
internal fun DsProfileCheck(rom: Rom) {
    if (!DsCartridgeProfiles.eligible(rom)) return
    val context = LocalContext.current
    LaunchedEffect(rom.uri, rom.size, rom.addedAt) {
        delay(250)
        DsCartridgeProfiles.ask(context, rom)
    }
}

@Composable
internal fun LeapPill(modifier: Modifier = Modifier, dark: Boolean = LocalEmufiiDarkTheme.current) {
    val ink = if (dark) themeColor("library.leap.ink-dark", 0xFF62EFD3) else themeColor("library.leap.ink-light", 0xFF006D62)
    val fill = if (dark) themeColor("library.leap.fill-dark", 0xFF0A483C) else themeColor("library.leap.fill-light", 0xFFC7F5E6)
    Row(
        modifier.heightIn(min = 22.dp).background(fill, PillShape).padding(start = 5.dp, end = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(painterResource(R.drawable.ic_leap), contentDescription = null, modifier = Modifier.size(16.dp), tint = ink)
        Text(stringResource(R.string.ds_leap), fontSize = 12.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.ExtraBold, color = ink, maxLines = 1)
    }
}

@Composable
internal fun LeapInfo(rom: Rom) {
    var shown by remember(rom.libraryKey) { mutableStateOf(false) }
    val description = stringResource(R.string.ds_medal_title)
    LeapPill(
        Modifier.focusProperties { canFocus = false }.clickable(role = Role.Button, onClickLabel = description) { shown = true },
        dark = true
    )
    eu.emufii.app.ui.components.Leaving(Unit.takeIf { shown }) { PadDialog(title = description, onDismiss = { shown = false }, actions = {
        GhostButton(stringResource(R.string.ds_medal_close), onClick = { shown = false })
    }) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DsProfileCheck(rom)
            val profile = DsCartridgeProfiles.of(rom)
            if (profile == null) {
                PadDialogText(stringResource(R.string.ds_medal_versions))
            } else {
                PadDialogText(stringResource(if (profile.guestBoot == "download-play") R.string.ds_medal_download else R.string.ds_medal_cartridge))
                PadDialogText(stringResource(R.string.ds_medal_beta))
            }
        }
    } }
}
