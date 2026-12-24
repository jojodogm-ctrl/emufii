package eu.emufii.app.ui.screens.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import eu.emufii.app.ui.frost
import eu.emufii.app.ui.frostFace
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.library.Backend
import eu.emufii.app.library.Console
import eu.emufii.app.library.EmulatorVariant
import eu.emufii.app.ui.theme.accentUi

internal fun SettingsHost.showConsole(face: SettingsFace): Boolean =
    face != SettingsFace.Consoles || focus.face != face || focus.info?.console != null

@Composable
internal fun ConsolePreview(host: SettingsHost, face: SettingsFace, large: Boolean, modifier: Modifier = Modifier) {
    val focused = if (face == SettingsFace.Consoles && host.focus.face == face) host.focus.info?.console else null
    val console = focused ?: host.consoles.selected
    val hidden by host.settingsStore.hiddenConsoles.collectAsStateWithLifecycle()
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val wide = large && maxWidth > 480.dp
        val scale = if (wide) minOf(maxWidth / 530.dp, maxHeight / 285.dp).coerceIn(1f, 1.65f) else 1f
        val top = if (wide) maxHeight * 0.12f else (maxHeight - 280.dp).coerceAtLeast(0.dp) * 0.4f
        val fit = remember(console) { mutableFloatStateOf(1f) }
        val room = remember(console) { intArrayOf(0) }
        val density = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(density.density, density.fontScale * fit.floatValue)
        ) {
            Column(
                Modifier.fillMaxWidth(if (wide) 0.9f else 1f).padding(top = top).fitHeight(fit, room),
                verticalArrangement = Arrangement.spacedBy(if (wide) 14.dp * scale else 9.dp)
            ) {
                ConsoleHeading(console, console !in hidden, scale)
                val choices = host.consoles.choices[console]
                val modes = @Composable { multi: Boolean, row: Modifier ->
                    val option = if (multi) choices?.multiplayer else choices?.solo
                    ModeSummary(console, multi, option, host.consoles.icon(option), choices == null, scale, wide, row)
                }
                if (wide) {
                    Row(
                        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(12.dp * scale)
                    ) {
                        val tile = Modifier.weight(1f).fillMaxHeight()
                        modes(false, tile)
                        if (console.backend != Backend.NONE) modes(true, tile)
                    }
                } else {
                    modes(false, Modifier.fillMaxWidth())
                    if (console.backend != Backend.NONE) modes(true, Modifier.fillMaxWidth())
                }
                if (console == Console.DS) Text(
                    stringResource(R.string.console_ds_builtin), fontSize = 11.sp * scale, lineHeight = 14.sp * scale,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f), fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun ConsoleHeading(console: Console, visible: Boolean, scale: Float) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val status = if (visible) accentUi() else quiet
    Column(verticalArrangement = Arrangement.spacedBy(4.dp * scale)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${stringResource(R.string.settings_page_consoles).uppercase()}   /   ${(console.ordinal + 1).toString().padStart(2, '0')}",
                Modifier.weight(1f), color = quiet, fontSize = 10.5.sp * scale, letterSpacing = 1.1.sp, fontWeight = FontWeight.ExtraBold,
            )
            Text(
                stringResource(if (visible) R.string.console_visible else R.string.console_hidden),
                Modifier.background(status.copy(alpha = 0.12f), RoundedCornerShape(50)).padding(horizontal = 10.dp * scale, vertical = 4.dp * scale),
                color = status, fontSize = 11.5.sp * scale, fontWeight = FontWeight.Bold,
            )
        }
        Text(
            console.displayName, color = MaterialTheme.colorScheme.onSurface, fontSize = 27.sp * scale, lineHeight = 29.sp * scale,
            fontWeight = FontWeight.Black, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ModeSummary(
    console: Console,
    multi: Boolean,
    selected: EmulatorVariant?,
    icon: ImageBitmap?,
    loading: Boolean,
    scale: Float,
    wide: Boolean,
    modifier: Modifier,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val shape = RoundedCornerShape(15.dp * scale)
    val frost = frost()
    val card = when {
        !wide -> modifier
        frost != null -> modifier.frostFace(frost, shape, MaterialTheme.colorScheme.surface).padding(15.dp * scale)
        else -> modifier.background(MaterialTheme.colorScheme.surface.copy(alpha = 0.88f), shape).padding(15.dp * scale)
    }
    Column(card, verticalArrangement = Arrangement.spacedBy(if (wide) 11.dp * scale else 6.dp)) {
        if (!wide) Box(Modifier.fillMaxWidth().height(1.dp).background(ink.copy(alpha = 0.12f)))
        val title = if (console.backend == Backend.NONE) stringResource(R.string.console_only_solo) else modeTitle(console, multi)
        Text(title.uppercase(), color = quiet, fontSize = 10.5.sp * scale, letterSpacing = 0.8.sp, fontWeight = FontWeight.ExtraBold)
        Row(
            Modifier.heightIn(min = 44.dp * scale),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp * scale)
        ) {
            if (icon != null) Image(icon, contentDescription = null, modifier = Modifier.size(44.dp * scale))
            Column {
                val value = when {
                    loading -> stringResource(R.string.console_checking)
                    selected == null -> stringResource(R.string.console_absent)
                    else -> selected.label
                }
                Text(
                    value, fontSize = 17.sp * scale, lineHeight = 20.sp * scale, color = ink, fontWeight = FontWeight.ExtraBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                val detail = if (multi && selected == null && !loading) {
                    stringResource(R.string.console_recommended, console.recommendedEmulator)
                } else selected?.version?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.emulators_version_short, it.removePrefix("v")) }
                if (detail != null) Text(
                    detail, color = quiet, fontSize = 11.5.sp * scale, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
