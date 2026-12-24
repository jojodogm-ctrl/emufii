package eu.emufii.app.ui.screens.library

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.artwork.ArtworkStore
import eu.emufii.app.artwork.ShellColors
import eu.emufii.app.artwork.saveArtworkBitmap
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.components.InspectLabels
import eu.emufii.app.ui.components.InspectView
import eu.emufii.app.ui.components.drawBoxGlyph
import eu.emufii.app.ui.components.drawImageGlyph
import eu.emufii.app.ui.components.physicalInspectUsesCard
import eu.emufii.app.ui.components.physicalMediaWebViewAvailable
import eu.emufii.app.ui.components.rememberInspectSession
import eu.emufii.app.ui.nav.navItem
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.notify.Notices
import eu.emufii.app.ui.tap
import kotlinx.coroutines.launch

internal enum class BoxPreviewPose(val label: Int) {
    Closed(R.string.studio_preview_closed), Open(R.string.studio_preview_open), Cartridge(R.string.studio_preview_cartridge),
}

@Composable
internal fun BoxTab(rom: Rom, enabled: Boolean, onCover: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { ArtworkStore(context.applicationContext) }
    val shellRevision by ArtworkStore.shellRevision.collectAsStateWithLifecycle()
    val artRevision by ArtworkStore.revision.collectAsStateWithLifecycle()
    val colors = remember(rom, shellRevision) { store.shellColors(rom) }
    val label = remember(rom, artRevision) { store.cartridgeLabelFor(rom) }
    val hasCartridge = physicalInspectUsesCard(rom.console)
    val poses = if (hasCartridge) BoxPreviewPose.entries else BoxPreviewPose.entries.take(2)
    var pose by remember(rom.libraryKey) { mutableStateOf(BoxPreviewPose.Closed) }
    val sprites by rememberBoxSprites(rom, enabled)
    var spriteIndex by remember(rom.libraryKey) { mutableIntStateOf(0) }
    val sprite = sprites.getOrNull(spriteIndex) ?: sprites.firstOrNull()
    val chooseLabel: (String?) -> Unit = {
        pose = BoxPreviewPose.Cartridge
        store.chooseCartridgeLabel(rom, it).forEach { old -> discardStudioImage(context, old) }
    }
    val owner = remember { StudioGrid() }
    owner.columns = shellPalette.size
    owner.count = if (hasCartridge) 2 * owner.columns else owner.columns
    owner.perPage = owner.count
    owner.onActivate = {
        val cartridge = owner.selected >= owner.columns
        val color = shellPalette[owner.selected % owner.columns].second
        if (cartridge) pose = BoxPreviewPose.Cartridge
        else if (pose == BoxPreviewPose.Cartridge) pose = BoxPreviewPose.Closed
        val current = if (cartridge) colors.cartridge else colors.box
        if (color != current) store.chooseShellColor(rom, cartridge, color)
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(BODY_GAP)) {
        val previewPose = when {
            !owner.focused -> pose
            owner.selected >= owner.columns -> BoxPreviewPose.Cartridge
            pose == BoxPreviewPose.Cartridge -> BoxPreviewPose.Closed
            else -> pose
        }
        if (enabled) ShellPreview(rom, colors, previewPose, label, sprite, if (sprites.size > 1) ({
            spriteIndex = (spriteIndex + 1) % sprites.size
        }) else null)
        val names = poses.map { stringResource(it.label) }
        val turn: (Int) -> Unit = { step -> pose = poses[(pose.ordinal + step).mod(poses.size)] }
        CardLine(
            stringResource(R.string.studio_preview), { drawBoxGlyph(it) }, { turn(1) }, enabled, plain = true,
            cycle = CardCycle(names[pose.ordinal], pose.ordinal, poses.size, names, turn),
        )
        Column(
            Modifier.fillMaxWidth().navTarget(
                owner = owner, preferred = true, enabled = enabled,
                shape = RoundedCornerShape(PopupTokens.itemCorner), ringWidth = 3.dp, ringMax = 6.dp,
                name = stringResource(shellPalette[owner.selected % owner.columns].first),
            ),
            verticalArrangement = Arrangement.spacedBy(BODY_GAP),
        ) {
            ShellPalette(stringResource(R.string.studio_box_color), colors.box, owner, 0, enabled)
            if (hasCartridge) ShellPalette(stringResource(R.string.studio_cartridge_color), colors.cartridge, owner, owner.columns, enabled)
        }
        CardLine(stringResource(R.string.studio_change_cover), { drawImageGlyph(it) }, onCover, enabled)
        if (hasCartridge) {
            val importLabel = rememberStudioImport { chooseLabel(it) }
            val scope = rememberCoroutineScope()
            val failed = stringResource(R.string.studio_import_failed)
            var savingSprite by remember { mutableStateOf(false) }
            val busy = importLabel.busy || savingSprite
            CardLine(stringResource(R.string.studio_import_label), { drawImageGlyph(it) }, {
                pose = BoxPreviewPose.Cartridge
                importLabel.open()
            }, enabled, blocked = busy)
            if (sprite != null) CardLine(stringResource(R.string.studio_sprite_label), { drawImageGlyph(it) }, {
                savingSprite = true
                scope.launch {
                    try {
                        if (!storeStudioImage(context, chooseLabel) { saveArtworkBitmap(it, sprite, 100) }) Notices.error(failed)
                    } finally {
                        savingSprite = false
                    }
                }
            }, enabled, blocked = busy)
            if (label != null) CardLine(stringResource(R.string.studio_reset_label), { drawImageGlyph(it) }, {
                chooseLabel(null)
            }, enabled, blocked = busy, plain = true)
        }
    }
}

@Composable
private fun ShellPreview(
    rom: Rom, colors: ShellColors, pose: BoxPreviewPose, label: String?, sprite: Bitmap?, onNext: (() -> Unit)?,
) {
    var failed by remember(rom.libraryKey) { mutableStateOf(!physicalMediaWebViewAvailable) }
    Box(
        Modifier.fillMaxWidth().height(132.dp).clip(RoundedCornerShape(PopupTokens.itemCorner)).background(wellInk()),
        contentAlignment = Alignment.Center,
    ) {
        if (failed) {
            Text(stringResource(R.string.studio_preview_unavailable), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else key(label) {
            val session = rememberInspectSession(rom, InspectLabels("", ""), appearancePreview = true) { event, _ ->
                if (event == "unavailable") failed = true
            }
            if (!session.ready) Text(stringResource(R.string.shell_loading), color = MaterialTheme.colorScheme.onSurfaceVariant)
            InspectView(session, android.graphics.Color.TRANSPARENT, { failed = true }, Modifier.fillMaxSize())
            LaunchedEffect(session.ready, colors, pose) {
                if (session.ready) session.command("appearance(${colors.json()}, '${pose.name.lowercase()}')")
            }
        }
        BoxSprite(sprite, pose, colors, label, onNext)
    }
}

@Composable
private fun ShellPalette(title: String, rgb: Int?, owner: StudioGrid, first: Int, enabled: Boolean) {
    val ink = MaterialTheme.colorScheme.onSurface
    val neutral = MaterialTheme.colorScheme.surface
    Text(title, Modifier.padding(horizontal = 4.dp), color = ink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        shellPalette.forEachIndexed { index, (name, color) ->
            val chosen = rgb == color
            val label = stringResource(name)
            Box(
                Modifier.weight(1f).height(42.dp).navItem(owner, first + index).clip(CircleShape)
                    .tap(enabled, role = Role.RadioButton) {
                        owner.selected = first + index
                        owner.onActivate()
                    }
                    .semantics {
                        contentDescription = "$title, $label"
                        selected = chosen
                    },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(28.dp)) {
                    if (chosen) drawCircle(ink, style = Stroke(1.5.dp.toPx()))
                    drawCircle(color?.let { Color(it or 0xFF000000.toInt()) } ?: neutral, radius = 10.dp.toPx())
                    if (color == null) drawLine(
                        ink, center - Offset(4.dp.toPx(), -4.dp.toPx()), center + Offset(4.dp.toPx(), -4.dp.toPx()),
                        strokeWidth = 1.5.dp.toPx(), cap = StrokeCap.Round,
                    )
                }
            }
        }
    }
}

private val shellPalette = listOf(
    R.string.studio_color_original to null,
    R.string.studio_color_white to 0xF2F1EE,
    R.string.studio_color_black to 0x20232A,
    R.string.studio_color_red to 0xD63D52,
    R.string.studio_color_orange to 0xE79736,
    R.string.studio_color_green to 0x3E9F72,
    R.string.studio_color_blue to 0x417CCA,
    R.string.studio_color_purple to 0x8B56BD,
)
