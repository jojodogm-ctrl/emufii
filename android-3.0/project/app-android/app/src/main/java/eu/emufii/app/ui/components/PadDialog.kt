package eu.emufii.app.ui.components

import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import android.os.Build
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import eu.emufii.app.secondscreen.SecondScreen
import eu.emufii.app.secondscreen.SecondScreenModel
import eu.emufii.app.ui.PopupClock
import eu.emufii.app.ui.SilenceSystemSfx
import eu.emufii.app.ui.grownFromMiddle
import eu.emufii.app.ui.rowsFromMiddle
import androidx.compose.ui.graphics.graphicsLayer
import eu.emufii.app.ui.sky.LocalSkyLayout
import eu.emufii.app.ui.sky.SkyPlate
import eu.emufii.app.ui.sky.buttonGlow
import eu.emufii.app.ui.sky.skyTap
import eu.emufii.app.ui.nav.NavLayer
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.onAccentUi
import eu.emufii.app.ui.sounded
import eu.emufii.app.ui.theme.CardShape
import eu.emufii.app.ui.theme.CardCorner
import eu.emufii.app.ui.theme.ErrorDark
import eu.emufii.app.ui.theme.ErrorLight
import eu.emufii.app.ui.theme.Lift
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme
import eu.emufii.app.ui.theme.Night
import eu.emufii.app.ui.theme.PillShape
import eu.emufii.app.ui.theme.TouchTarget

@Composable
fun PrimaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    /** For the one action that cannot be taken back. */
    danger: Boolean = false,
) {
    val dark = LocalEmufiiDarkTheme.current
    val container = if (danger) (if (dark) ErrorDark else ErrorLight) else accentUi()
    val ink = if (danger) Color.White else onAccentUi()
    Row(
        modifier = modifier
            .heightIn(min = 44.dp)
            .then(if (enabled && dark) Modifier.buttonGlow(container) else Modifier)
            .skyTap(PillShape, enabled = enabled, onClick = sounded(onClick))
            .background(container)
            .alpha(if (enabled) 1f else 0.45f)
            .padding(horizontal = 22.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        leading?.invoke()
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 14.sp,
            color = ink,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * The window every prompt sits in: a floating sheet at the foot of a portrait phone, a centred plate
 * everywhere else, never taller than the window.
 */
@Composable
fun SkyDialogFrame(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    dismissOnOutside: Boolean = true,
    maxWidth: Dp = DIALOG_MAX_WIDTH,
    plateModifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 22.dp, vertical = 20.dp),
    spacing: Dp = 14.dp,
    clock: PopupClock? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val open = LocalDialogOpen.current
    eu.emufii.app.ui.sky.CanvasDialog(
        onDismissRequest = { if (open) onDismiss() },
        properties = DialogProperties(
            dismissOnClickOutside = dismissOnOutside,
            dismissOnBackPress = true,
            usePlatformDefaultWidth = false
        )
    ) {
        NavLayer {
        val motion = clock ?: eu.emufii.app.ui.rememberPopupClock(open)
        val opened = rememberUpdatedState(open)
        val hold = remember { androidx.compose.runtime.derivedStateOf { !opened.value || !motion.settled } }
        CompositionLocalProvider(eu.emufii.app.ui.nav.LocalNavHold provides hold) {
        SilenceSystemSfx()
        val layout = LocalSkyLayout.current
        val sheet = layout.isCompact && !layout.isLandscape
        val view = LocalView.current
        val blurPx = with(androidx.compose.ui.platform.LocalDensity.current) { BLUR_DP.dp.toPx() }
        // The window's dim and blur come and leave with the plate, not before it nor after it.
        val veil = remember { floatArrayOf(0f) }
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { window ->
                window.setGravity(if (sheet) Gravity.BOTTOM else Gravity.CENTER)
                // The system's own fade of the window ran under the plate's growth: the page showed through it.
                window.setWindowAnimations(0)
                // `dialog::backdrop`: rgba(8, 6, 14, 0.6) and blur(8px) where the device blurs across windows.
                window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                window.setDimAmount(SCRIM * veil[0])
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && window.windowManager.isCrossWindowBlurEnabled) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                }
            }
        }
        LaunchedEffect(open) {
            val window = (view.parent as? DialogWindowProvider)?.window ?: return@LaunchedEffect
            val blur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && window.windowManager.isCrossWindowBlurEnabled
            fun dim(v: Float) {
                veil[0] = v
                window.setDimAmount(SCRIM * v)
                if (blur) window.attributes = window.attributes.apply { blurBehindRadius = (blurPx * v).toInt() }
            }
            if (clock != null) {
                snapshotFlow { clock.value }.collect { dim(it) }
            } else {
                val spec = if (open) eu.emufii.app.ui.PopupMotion.opening<Float>() else eu.emufii.app.ui.PopupMotion.closing()
                androidx.compose.animation.core.animate(veil[0], if (open) 1f else 0f, animationSpec = spec) { v, _ -> dim(v) }
            }
        }
        val dark = LocalEmufiiDarkTheme.current
        val oled = LocalEmufiiOledTheme.current
        // The window's own blur is what its plate frosts: without it, the page would show sharp through the prompt.
        val blurred = remember(view) {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && (view.parent as? DialogWindowProvider)?.window?.windowManager?.isCrossWindowBlurEnabled == true
        }
        val face = if (!blurred) eu.emufii.app.ui.FROST_FACE_BARE else if (dark) eu.emufii.app.ui.FROST_FACE_WINDOW else eu.emufii.app.ui.FROST_FACE_DIMMED
        eu.emufii.app.ui.GlassPane(null, face) {
        eu.emufii.app.ui.ShadowsFollow({ motion.rowsLight }) {
        SkyPlate(
            lift = Lift.floating,
            shape = CardShape,
            fill = when {
                eu.emufii.app.ui.frost() != null -> null
                dark && !oled -> Night.panel
                !dark -> androidx.compose.ui.graphics.Color.White
                else -> null
            },
            modifier = modifier
                .padding(horizontal = if (sheet) 8.dp else 24.dp, vertical = if (sheet) 8.dp else 12.dp)
                .then(if (sheet) Modifier.fillMaxWidth() else Modifier.widthIn(max = maxWidth))
                .heightIn(max = layout.height - DIALOG_SCREEN_MARGIN)
                .grownFromMiddle(motion, CardCorner)
                .then(plateModifier)
        ) {
            Column(
                modifier = Modifier
                    .rowsFromMiddle(motion)
                    .fillMaxWidth()
                    .padding(contentPadding),
                verticalArrangement = Arrangement.spacedBy(spacing),
                content = content
            )
        }
        }
        }
        }
        }
    }
}

/** False while a dialog plays its way out: its frame fades, its window's dim with it, and it takes no dismissal. */
val LocalDialogOpen = androidx.compose.runtime.compositionLocalOf { true }

/**
 * Shows [value]'s dialog, and keeps showing the last one for the length of its exit once [value] is gone, so a
 * dialog closes the way it opened instead of vanishing.
 */
@Composable
fun <T : Any> Leaving(value: T?, content: @Composable (T) -> Unit) {
    val last = remember { arrayOfNulls<Any>(1) }
    if (value != null) last[0] = value
    var gone by remember { mutableStateOf(value == null) }
    LaunchedEffect(value == null) {
        if (value != null) {
            gone = false
        } else {
            delay(eu.emufii.app.ui.PopupMotion.OUT_MS + LEAVE_SLACK_MS)
            gone = true
            last[0] = null
        }
    }
    @Suppress("UNCHECKED_CAST")
    val shown = (value ?: if (gone) null else last[0]) as T? ?: return
    CompositionLocalProvider(LocalDialogOpen provides (value != null)) { content(shown) }
}

private const val LEAVE_SLACK_MS = 30L

/** Replaces `AlertDialog`, whose `TextButton`s lose the pad cursor with the focus veil off. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PadDialog(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    dismissOnOutside: Boolean = true,
    panelDetail: String? = null,
    panelSocial: Boolean = false,
    maxWidth: Dp = DIALOG_MAX_WIDTH,
    actions: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    DisposableEffect(title, panelDetail, panelSocial) {
        val token = SecondScreen.putAside(
            SecondScreenModel.Asking(
                title = title,
                detail = panelDetail.orEmpty(),
                social = panelSocial
            )
        )
        onDispose { SecondScreen.takeBack(token) }
    }

    SkyDialogFrame(onDismiss = onDismiss, modifier = modifier, dismissOnOutside = dismissOnOutside, maxWidth = maxWidth) {
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.onSurface
        )
        // The content gives way first: in landscape (411 dp on the Thor) the buttons must stay on screen. A column: several
        // children in a box are drawn over each other.
        Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            actions()
        }
    }
}

@Composable
fun PadDialogText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

private const val SCRIM = 0.6f
private const val BLUR_DP = 8f
private val DIALOG_MAX_WIDTH = 480.dp
private val DIALOG_SCREEN_MARGIN = 48.dp
