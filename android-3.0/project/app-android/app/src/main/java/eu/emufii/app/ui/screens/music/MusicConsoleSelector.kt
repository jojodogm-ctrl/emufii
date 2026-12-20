package eu.emufii.app.ui.screens.music

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.ui.Ease
import eu.emufii.app.ui.components.horizontalScrollFade
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.library.Console
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.screens.settings.SettingGlyphIcon
import eu.emufii.app.ui.screens.library.plateInk
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.accentUi
import kotlin.math.roundToInt

internal data class MusicTab(val console: Console? = null, val favorites: Boolean = false, val personal: Boolean = false) {
    val token get() = console?.name ?: when {
        personal -> "personal"
        favorites -> "favorites"
        else -> "all"
    }
}

@Composable
internal fun MusicConsoleSelector(
    tabs: List<MusicTab>,
    current: MusicTab,
    active: Boolean,
    select: (MusicTab) -> Unit,
    step: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val accent = accentUi()
    val satin = plateInk()
    val shape = RoundedCornerShape(10.dp)
    val index = tabs.indexOf(current).coerceAtLeast(0)
    val scroll = rememberScrollState()
    val centers = remember(tabs) { mutableStateMapOf<MusicTab, Float>() }
    val center = centers[current]
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val moving = rememberAnimationsEnabled()
    val viewport = scroll.viewportSize
    val limit = scroll.maxValue
    LaunchedEffect(center, viewport, limit, rtl, moving) {
        if (center == null || viewport == 0 || limit == Int.MAX_VALUE) return@LaunchedEffect
        val offset = (center - viewport / 2f).roundToInt().coerceIn(0, limit)
        val target = if (rtl) limit - offset else offset
        if (moving) scroll.animateScrollTo(target, tween(180, easing = Ease.Settle)) else scroll.scrollTo(target)
    }

    Box(modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
        Spacer(Modifier.matchParentSize().padding(vertical = 6.dp)
            .background(Brush.horizontalGradient(listOf(satin.copy(alpha = 0.52f), satin.copy(alpha = 0.88f), satin.copy(alpha = 0.52f))), shape)
            .border(0.75.dp, ink.copy(alpha = 0.15f), shape))
        Row(Modifier.fillMaxWidth().fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            if (tabs.size > 1) {
                ConsoleKey("L1", stringResource(R.string.music_previous_category, tabs[(index - 1).mod(tabs.size)].musicLabel()), active) { step(-1) }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().horizontalScrollFade(scroll)) {
                Box(Modifier.fillMaxHeight().horizontalScroll(scroll).widthIn(min = maxWidth)) {
                    Row(Modifier.widthIn(min = this@BoxWithConstraints.maxWidth).selectableGroup(), horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically) {
                        tabs.forEach { tab ->
                            val on = current == tab
                            val color by animateColorAsState(if (on) ink else secondary, if (moving) tween(180) else snap(), label = "category")
                            Box(Modifier.fillMaxHeight().widthIn(min = 48.dp)
                                .onGloballyPositioned { centers[tab] = it.positionInParent().x + it.size.width / 2f }
                                .focusProperties { canFocus = false }
                                .semantics { selected = on }
                                .tap(enabled = active, role = Role.Tab) { select(tab) }
                                .padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (tab.favorites) FavoriteStar(on, if (on) accent else secondary, 13.dp)
                                    if (tab.personal) SettingGlyphIcon(SettingGlyph.Music, color, size = 14.dp)
                                    Text(tab.musicLabel(), fontSize = 13.sp, lineHeight = 16.sp, maxLines = 1,
                                        color = color, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    if (center != null) {
                        val x by animateFloatAsState(center, if (moving) tween(180, easing = Ease.Settle) else snap(), label = "music-tab")
                        Spacer(Modifier.align(if (rtl) Alignment.BottomEnd else Alignment.BottomStart)
                            .absoluteOffset { IntOffset(x.roundToInt() - 8.dp.roundToPx(), 0) }
                            .padding(bottom = 8.dp).size(16.dp, 2.dp).background(accent, RoundedCornerShape(1.dp)))
                    }
                }
            }
            if (tabs.size > 1) {
                ConsoleKey("R1", stringResource(R.string.music_next_category, tabs[(index + 1) % tabs.size].musicLabel()), active) { step(1) }
            }
        }
    }
}

@Composable
private fun MusicTab.musicLabel(): String = when {
    personal -> stringResource(R.string.music_personal)
    favorites -> stringResource(R.string.music_favorites)
    console != null -> console.label
    else -> stringResource(R.string.music_all_consoles)
}

@Composable
private fun ConsoleKey(key: String, destination: String, active: Boolean, press: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    Box(Modifier.width(48.dp).fillMaxHeight().focusProperties { canFocus = false }
        .semantics { contentDescription = destination }.tap(enabled = active, role = Role.Button, onClick = press),
        contentAlignment = Alignment.Center) {
        Text(key, Modifier.border(0.75.dp, ink.copy(alpha = 0.35f), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp),
            color = ink, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold)
    }
}
