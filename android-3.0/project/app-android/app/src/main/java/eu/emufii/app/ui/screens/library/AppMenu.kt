package eu.emufii.app.ui.screens.library

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.ui.nav.NavAxis
import eu.emufii.app.ui.nav.NavGroup

/**
 * [openBelow]: two screens, where the app can go to the rear panel instead. [filter] on the apps' row, [leave] on the
 * medal it has among the games played last.
 */
internal class AppMenuActions(
    val open: () -> Unit,
    val openBelow: (() -> Unit)?,
    val favorite: () -> Unit,
    val filter: (() -> Unit)?,
    val leave: (() -> Unit)?,
    val info: () -> Unit,
)

/** An app's Y card, on the games' plate and in its lines: open it, star it, what its row offers, Android's page for it. */
@Composable
internal fun ColumnScope.AppMenuFace(app: LauncherApp, favoritesOnly: Boolean, enabled: Boolean, actions: AppMenuActions) {
    val favorites by AppFavorites.keys.collectAsStateWithLifecycle()
    val favorite = app.key in favorites
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(app.icon, contentDescription = null, modifier = Modifier.size(46.dp))
        Column(Modifier.weight(1f)) {
            Text(app.label, fontSize = 17.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.apps_menu_app), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = secondary, maxLines = 1)
                if (favorite) {
                    Box(Modifier.size(3.dp).clip(CircleShape).background(secondary))
                    Text(stringResource(R.string.apps_menu_favorite), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = secondary, maxLines = 1)
                }
            }
        }
    }
    val below = actions.openBelow
    // Held both ways, as the game card's lines: on the rear panel Up from the first line stays in the card.
    NavGroup(contain = NavAxis.Both) {
    if (below == null) {
        CardLine(stringResource(R.string.panel_hint_open), { drawPlayGlyph(it) }, actions.open, enabled, preferred = true)
    } else {
        CardLine(stringResource(R.string.panel_hint_open_top), { drawScreensGlyph(it, lower = false) }, actions.open, enabled, preferred = true)
        CardLine(stringResource(R.string.panel_hint_open_bottom), { drawScreensGlyph(it, lower = true) }, below, enabled)
    }
    CardLine(
        stringResource(if (favorite) R.string.apps_menu_favorite_remove else R.string.apps_menu_favorite_add),
        { drawStarGlyph(it, favorite) },
        actions.favorite,
        enabled,
    )
    actions.filter?.let {
        CardLine(
            stringResource(if (favoritesOnly) R.string.apps_menu_show_all else R.string.apps_menu_show_favorites),
            { drawSlidersGlyph(it) },
            it,
            enabled,
            plain = true,
        )
    }
    actions.leave?.let { CardLine(stringResource(R.string.apps_menu_leave), { drawBinGlyph(it) }, it, enabled, plain = true) }
    CardLine(stringResource(R.string.apps_menu_info), { drawAboutGlyph(it) }, actions.info, enabled, plain = true)
    }
    Spacer(Modifier.height(2.dp))
    PopupFooter("A" to stringResource(R.string.panel_hint_choose), "B" to stringResource(R.string.panel_hint_close))
}

/** The Thor's two screens, the one the app goes to filled. */
internal fun DrawScope.drawScreensGlyph(color: Color, lower: Boolean) {
    val s = size.minDimension
    val line = Stroke(width = s * 0.09f)
    val corner = CornerRadius(s * 0.08f)
    val top = Offset(s * 0.1f, s * 0.08f) to Size(s * 0.8f, s * 0.42f)
    val bottom = Offset(s * 0.2f, s * 0.6f) to Size(s * 0.6f, s * 0.32f)
    val (on, off) = if (lower) bottom to top else top to bottom
    drawRoundRect(color, on.first, on.second, corner)
    drawRoundRect(color, off.first, off.second, corner, style = line)
}

private fun DrawScope.drawAboutGlyph(color: Color) {
    val s = size.minDimension
    drawCircle(color, radius = s * 0.4f, center = Offset(s / 2, s / 2), style = Stroke(width = s * 0.09f))
    drawCircle(color, radius = s * 0.06f, center = Offset(s / 2, s * 0.31f))
    drawLine(color, Offset(s / 2, s * 0.45f), Offset(s / 2, s * 0.7f), strokeWidth = s * 0.1f, cap = StrokeCap.Round)
}

internal val APP_CARD_WIDTH = 360.dp
