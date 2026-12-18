package eu.emufii.app.ui.screens.library

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.components.drawFolderGlyph
import eu.emufii.app.ui.components.scrollFade
import eu.emufii.app.ui.nav.Nav
import eu.emufii.app.ui.nav.RING_ROOM
import eu.emufii.app.ui.nav.navItem
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.nav.rememberListNavOwner
import eu.emufii.app.ui.nav.ringWindow
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.screens.settings.drawSettingGlyph
import eu.emufii.app.ui.tap

@Composable
internal fun ColumnScope.GameFileList(games: List<Rom>, enabled: Boolean, onBrowse: () -> Unit, onFile: (Uri) -> Unit) {
    val files = remember(games) {
        games.flatMap { it.dumps }.filter { it.uri.scheme == "content" }
            .distinctBy { it.uri }.sortedBy { it.displayName.lowercase() }
    }
    val count = files.size + 1
    val state = rememberLazyListState()
    var cursor by rememberSaveable { mutableIntStateOf(0) }
    val index = cursor.coerceIn(0, files.size)
    fun choose(i: Int) {
        if (i == 0) onBrowse() else files.getOrNull(i - 1)?.let { onFile(it.uri) }
    }
    val owner = rememberListNavOwner(state, count, index, { cursor = it }, { choose(index) },
        margin = RING_ROOM, followSteps = true)
    val shape = RoundedCornerShape(PopupTokens.itemCorner)
    LazyColumn(state = state, contentPadding = PaddingValues(vertical = RING_ROOM),
        modifier = Modifier.weight(1f, fill = false).fillMaxWidth().background(wellInk(), shape)
            .ringWindow().scrollFade(state).navTarget(owner = owner, preferred = true, enabled = enabled, shape = shape)) {
        items(count, key = { i -> files.getOrNull(i - 1)?.uri?.toString() ?: "browse" }) { i ->
            val rom = files.getOrNull(i - 1)
            Row(Modifier.fillMaxWidth().navItem(owner, i).clip(shape).tap(enabled = enabled, role = Role.Button) {
                cursor = i
                choose(i)
            }.heightIn(min = 45.dp).padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                CardMark({ ink -> if (rom == null) drawFolderGlyph(ink) else drawSettingGlyph(SettingGlyph.Card, ink) })
                Column(Modifier.weight(1f)) {
                    Text(rom?.displayName ?: stringResource(R.string.library_browse_files), color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 14.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (rom != null && rom.filename != rom.displayName) Text(rom.filename, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 11.5.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (rom != null) Text(rom.console.shortLabel, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        PopupHint("A", stringResource(R.string.panel_hint_choose))
        PopupHint("B", stringResource(R.string.panel_hint_back))
        Spacer(Modifier.weight(1f))
        val at = if (owner.focused && Nav.keyboard) index else state.firstVisibleItemIndex
        Text("${at + 1} / $count", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
    }
}
