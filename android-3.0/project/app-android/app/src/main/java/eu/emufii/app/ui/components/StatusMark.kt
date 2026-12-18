package eu.emufii.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import eu.emufii.app.profile.OnlineStatus
import eu.emufii.app.profile.StatusChoice
import eu.emufii.app.ui.theme.GoodDark
import eu.emufii.app.ui.theme.GoodLight
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.WarnDark
import eu.emufii.app.ui.theme.WarnLight

enum class StatusShape { DOT, MOON, RING }

val OnlineStatus.shape: StatusShape
    get() = when (this) {
        OnlineStatus.ONLINE -> StatusShape.DOT
        OnlineStatus.AWAY -> StatusShape.MOON
        OnlineStatus.INVISIBLE -> StatusShape.RING
    }

@Composable
fun statusInk(status: OnlineStatus): Color {
    val dark = LocalEmufiiDarkTheme.current
    return when (status) {
        OnlineStatus.ONLINE -> if (dark) GoodDark else GoodLight
        OnlineStatus.AWAY -> if (dark) WarnDark else WarnLight
        OnlineStatus.INVISIBLE -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

/** Discord's marks on the app's colours, the moon and the ring cut through: they sit on a banner as well as on a plate. */
fun DrawScope.drawStatus(ink: Color, shape: StatusShape) {
    val r = size.minDimension / 2f
    when (shape) {
        StatusShape.DOT -> drawCircle(ink, r)
        StatusShape.RING -> drawCircle(ink, r * 0.775f, style = Stroke(r * 0.45f))
        StatusShape.MOON -> drawPath(
            Path().apply {
                op(
                    Path().apply { addOval(Rect(center, r)) },
                    Path().apply { addOval(Rect(center + Offset(-r * 0.42f, -r * 0.42f), r * 0.62f)) },
                    PathOperation.Difference
                )
            },
            ink
        )
    }
}

@Composable
fun StatusMark(status: OnlineStatus, modifier: Modifier = Modifier) {
    val ink = statusInk(status)
    val shape = status.shape
    Canvas(modifier) { drawStatus(ink, shape) }
}

@Composable
fun ownStatus(): OnlineStatus {
    val context = LocalContext.current
    val active = eu.emufii.app.profile.DeviceSession.state.collectAsState().value.active
    val selected = remember { StatusChoice.status(context) }.collectAsState().value
    return if (active) selected else OnlineStatus.INVISIBLE
}
