package eu.emufii.app.ui.sky

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import eu.emufii.app.ui.Ease
import eu.emufii.app.ui.PopupMotion
import eu.emufii.app.ui.beat

internal val FRAME_WIDE = 520.dp
internal const val FRAME_ART_HEIGHT = 0.62f

internal data class ProfileHeader(
    val width: Dp,
    val height: Dp,
    val portrait: Dp,
    val centerX: Dp,
    val centerY: Dp,
    val top: Dp = 0.dp,
    val banner: BannerLayer? = null,
)

internal data class FrameTransition(val progress: Float, val header: ProfileHeader, val pickerWidth: Dp) {
    val wide get() = pickerWidth >= FRAME_WIDE
    val width get() = header.width + (pickerWidth - header.width) * Ease.Land.transform(progress)
    val profileAlpha get() = 1f - smoothStep(0.06f, 0.46f, progress)
    val headerAlpha get() = 1f - smoothStep(0.06f, 0.12f, progress)
    val stageAlpha get() = smoothStep(0f, 0.06f, progress)
    val crop get() = smoothStep(0.10f, 0.46f, progress)
    val travel get() = ((progress - 0.12f) / 0.88f).coerceIn(0f, 1f)
    val controlsAlpha get() = smoothStep(0.30f, 0.94f, progress)
    val previewAlpha get() = smoothStep(0.42f, 0.86f, progress)
}

@Composable
internal fun frameProgress(menu: ProfileMenu): Float {
    val opening = menu.open && menu.face == ProfileFace.Frames
    return animateFloatAsState(
        if (opening) 1f else 0f,
        beat(if (opening) PopupMotion.IN_MS else PopupMotion.OUT_MS, Ease.Settle),
        label = "profile-frames",
    ).value
}
