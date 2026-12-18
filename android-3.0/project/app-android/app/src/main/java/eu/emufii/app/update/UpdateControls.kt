package eu.emufii.app.update

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.ui.Beat
import eu.emufii.app.ui.Ease
import eu.emufii.app.ui.beat
import eu.emufii.app.ui.nav.LocalNavLayer
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.screens.settings.SettingGlyphIcon
import eu.emufii.app.ui.sky.SkyButton
import eu.emufii.app.ui.sky.SkyButtonKind
import eu.emufii.app.ui.theme.Soft
import eu.emufii.app.ui.theme.accentUi
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt

internal data class UpdateActions(val close: Int, val action: Int?, val danger: Boolean)

@Composable
internal fun UpdateMessage(message: String, wide: Boolean) {
    val moving = rememberAnimationsEnabled()
    AnimatedContent(
        targetState = message,
        transitionSpec = {
            val enter = tween<Float>(if (moving) 180 else 0, if (moving) 36 else 0, Ease.Glide)
            val exit = tween<Float>(if (moving) 125 else 0, easing = Ease.Leave)
            (fadeIn(enter) + slideInVertically(tween(if (moving) 240 else 0, easing = Ease.Glide)) { it / 5 })
                .togetherWith(fadeOut(exit) + slideOutVertically(tween(if (moving) 110 else 0)) { -it / 6 })
        },
        label = "Update message"
    ) {
        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            minLines = if (wide) 2 else 1)
    }
}

@Composable
internal fun UpdateControls(
    morph: Animatable<Float, AnimationVector1D>,
    shown: AppUpdateState,
    actions: UpdateActions?,
    verified: Boolean,
    onVerified: () -> Unit,
    dismiss: () -> Unit,
    proceed: () -> Unit
) {
    var last by remember { mutableStateOf(actions) }
    if (actions != null) SideEffect { last = actions }
    val buttons = actions ?: last
    val busy = actions == null
    var source by remember { mutableStateOf(Rect.Zero) }
    Box(Modifier.fillMaxWidth().heightIn(min = 44.dp), contentAlignment = Alignment.CenterEnd) {
        if (buttons != null) {
            val layer = LocalNavLayer.current
            // Keep the row measured while its pill becomes the track, without keeping any hidden stops.
            CompositionLocalProvider(LocalNavLayer provides layer.takeUnless { busy }) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth()
                        .then(if (busy) Modifier.clearAndSetSemantics {} else Modifier)
                        .graphicsLayer {
                            alpha = 1f - morph.value.segment(0f, 0.22f)
                        },
                    horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    SkyButton(
                        stringResource(buttons.close), onClick = dismiss, enabled = !busy,
                        kind = SkyButtonKind.Ghost, preferred = true
                    )
                    if (buttons.action != null) {
                        SkyButton(
                            stringResource(buttons.action), onClick = proceed, enabled = !busy,
                            modifier = Modifier.onPlaced { source = it.boundsInParent() },
                            kind = if (buttons.danger) SkyButtonKind.Danger else SkyButtonKind.Primary,
                            icon = if (buttons.action == R.string.self_update_download) {
                                { ink -> SettingGlyphIcon(SettingGlyph.Download, ink, size = 20.dp) }
                            } else null
                        )
                    }
                }
            }
        }
        val visible by remember { derivedStateOf { morph.value > 0f } }
        if (busy || visible) {
            UpdateTransfer(
                Modifier.matchParentSize(), morph, { source }, shown as? AppUpdateState.Staging,
                busy, verified, onVerified
            )
        }
    }
}

@Composable
private fun UpdateTransfer(
    modifier: Modifier,
    morph: Animatable<Float, AnimationVector1D>,
    source: () -> Rect,
    staging: AppUpdateState.Staging?,
    busy: Boolean,
    verified: Boolean,
    onVerified: () -> Unit
) {
    val percent = staging?.percent?.collectAsStateWithLifecycle()?.value
    val target = remember { mutableStateOf(0f) }
    if (busy) SideEffect { target.value = if (verified) 1f else (percent ?: 0) / 100f }
    val progress = animateFloatAsState(target.value, beat(135, Ease.Glide), label = "APK download")
    val check = remember { Animatable(0f) }
    val finish by rememberUpdatedState(onVerified)
    val checkSpec = beat<Float>(510, LinearEasing)
    LaunchedEffect(verified) {
        if (verified) {
            snapshotFlow { morph.value == 1f && progress.value == 1f }.first { it }
            check.animateTo(1f, checkSpec)
            finish()
        } else {
            check.snapTo(0f)
        }
    }
    val unknown = busy && percent == null && !verified
    val known = animateFloatAsState(if (unknown) 0f else 1f, beat(240, Ease.Settle), label = "Update size known")
    val moving = rememberAnimationsEnabled()
    val sweep = remember { Animatable(if (moving) 0f else 0.5f) }
    LaunchedEffect(unknown, moving) {
        if (unknown && moving) {
            sweep.animateTo(1f, infiniteRepeatable(tween(840, easing = Ease.Dissolve), RepeatMode.Reverse))
        }
    }
    val accent = accentUi()
    val track = Soft.button()
    val semantics = when {
        !busy -> Modifier
        unknown -> Modifier.progressSemantics()
        else -> Modifier.progressSemantics(if (verified) 1f else (percent ?: 0) / 100f)
    }
    Box(modifier.then(semantics), contentAlignment = Alignment.CenterEnd) {
        Canvas(Modifier.matchParentSize()) {
            val t = morph.value
            val rect = source()
            val end = Rect(0f, center.y - 3.dp.toPx(), (size.width - 68.dp.toPx()).coerceAtLeast(0f), center.y + 3.dp.toPx())
            val start = rect.takeUnless { it.isEmpty } ?: end
            val pill = lerp(start, end, Ease.Settle.transform(t.segment(0.22f, 0.96f)))
            val radius = CornerRadius(pill.height * 0.5f)
            val alpha = t.segment(0f, 0.16f)
            drawRoundRect(track, pill.topLeft, pill.size, radius, alpha = alpha)
            val reveal = Ease.Settle.transform(t.segment(0.35f, 1f))
            val width = lerp(0.27f, progress.value, known.value)
            val span = (1f - reveal) + width * reveal
            val offset = sweep.value * (1f - known.value) * (1f - span)
            if (span > 0f) {
                drawRoundRect(accent, Offset(pill.left + offset * pill.width, pill.top),
                    pill.size.copy(width = pill.width * span), radius, alpha = alpha)
            }
            if (check.value > 0.10f) {
                val k = check.value
                val at = Offset(size.width - 22.dp.toPx(), center.y)
                val a = at + Offset(-9.dp.toPx(), 0f)
                val b = at + Offset(-2.dp.toPx(), 6.dp.toPx())
                val c = at + Offset(10.dp.toPx(), -7.dp.toPx())
                drawLine(accent, a, lerp(a, b, k.segment(0.10f, 0.27f)), 3.dp.toPx(), StrokeCap.Round)
                if (k > 0.27f) drawLine(accent, b, lerp(b, c, k.segment(0.27f, 0.56f)), 3.dp.toPx(), StrokeCap.Round)
            }
        }
        if (!unknown) {
            Text(
                "${(progress.value * 100).roundToInt()}%",
                Modifier.width(58.dp).graphicsLayer {
                    alpha = known.value * morph.value.segment(0.55f, 1f) * (1f - check.value.segment(0f, 0.16f))
                    translationY = 5.dp.toPx() * (1f - alpha)
                },
                textAlign = TextAlign.End, maxLines = 1, fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

private fun Float.segment(start: Float, end: Float) = ((this - start) / (end - start)).coerceIn(0f, 1f)
