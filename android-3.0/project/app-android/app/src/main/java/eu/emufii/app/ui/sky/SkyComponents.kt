package eu.emufii.app.ui.sky

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.ui.LocalOnGlass
import eu.emufii.app.ui.Motion
import eu.emufii.app.ui.nav.LocalNavLayer
import eu.emufii.app.ui.controlRing
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.CardShape
import eu.emufii.app.ui.theme.Coral
import eu.emufii.app.ui.theme.ErrorDark
import eu.emufii.app.ui.theme.ErrorLight
import eu.emufii.app.ui.theme.Lift
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme
import eu.emufii.app.ui.theme.PillShape
import eu.emufii.app.ui.theme.Teal
import eu.emufii.app.ui.theme.TouchTarget
import eu.emufii.app.ui.theme.Soft
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.onAccentUi
import eu.emufii.app.ui.theme.onSocialUi
import eu.emufii.app.ui.theme.socialUi
import eu.emufii.app.ui.theme.plate

enum class SkyTone { Teal, Coral }

/** The axis colour as the current theme wants it: bright on the night, deep on the day. */
@Composable
fun SkyTone.color(): Color {
    val dark = LocalEmufiiDarkTheme.current
    return when (this) {
        SkyTone.Teal -> if (dark) Teal.bright else Teal.deep
        SkyTone.Coral -> if (dark) Coral.bright else Coral.deep
    }
}

/** For an icon or a label in the tone: the desktop lifts coral ink to #F793BC on the night. */
@Composable
fun SkyTone.ink(): Color {
    val dark = LocalEmufiiDarkTheme.current
    return when (this) {
        SkyTone.Teal -> if (dark) Teal.bright else Teal.deep
        SkyTone.Coral -> if (dark) Coral.darkBright else Coral.deep
    }
}

/**
 * Clickable for finger, mouse, keyboard and pad at once: the cursor ring shows only when focus came from a
 * key (touch never focuses), a press sinks it, and it is never smaller than a 48 dp target. [name] is for an icon alone:
 * the cursor shows it.
 */
@Composable
fun Modifier.skyTap(
    shape: Shape,
    enabled: Boolean = true,
    role: Role = Role.Button,
    interaction: MutableInteractionSource? = null,
    preferred: Boolean = false,
    navBounds: ((Rect) -> Rect)? = null,
    ringWidth: Dp = 4.dp,
    ringMax: Dp = 24.dp,
    ringClip: (() -> Rect?)? = null,
    renew: Any? = null,
    name: String? = null,
    onClick: () -> Unit,
): Modifier {
    val source = interaction ?: remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val sink by animateFloatAsState(if (pressed) 1f else 0f, Motion.press(), label = "sky-press")
    return this
        .defaultMinSize(TouchTarget, TouchTarget)
        .graphicsLayer {
            val s = 1f - PRESS_DROP * sink
            scaleX = s
            scaleY = s
        }
        .controlRing(
            shape,
            width = ringWidth,
            enabled = enabled,
            preferred = preferred,
            navBounds = navBounds,
            ringMax = ringMax,
            ringClip = ringClip,
            onActivate = if (LocalNavLayer.current?.panelOf != null) onClick else null,
            renew = renew,
            name = name,
        )
        .clip(shape)
        .tap(interactionSource = source, indication = null, enabled = enabled, role = role, onClick = onClick)
}

/**
 * Faded while it is off. Its layer stays when it comes on: `Modifier.alpha` drops its own at 1, and the ground drawn
 * before it goes with it.
 */
fun Modifier.fadedOff(on: Boolean, alpha: Float): Modifier = graphicsLayer { this.alpha = if (on) 1f else alpha }

/** A flat surface under the two drop shadows; clickable when [onClick] is given. */
@Composable
fun SkyPlate(
    modifier: Modifier = Modifier,
    shape: Shape = CardShape,
    lift: Dp = Lift.card,
    fill: Color? = null,
    shadowTint: Color? = null,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    val dark = LocalEmufiiDarkTheme.current
    val oled = LocalEmufiiOledTheme.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier = modifier
            .then(if (onClick != null) Modifier.controlRing(shape) else Modifier)
            .plate(shape = shape, dark = dark, oled = oled, lift = lift, pressed = pressed, fill = fill, tint = shadowTint)
            .then(
                if (onClick != null) Modifier.tap(interactionSource = interaction, indication = null, onClick = onClick)
                else Modifier
            )
            .padding(contentPadding)
    ) {
        // On the plate's own face, not a caller's fill, what stands on it stands on glass.
        CompositionLocalProvider(LocalOnGlass provides (fill == null || LocalOnGlass.current)) { content() }
    }
}

enum class SkyButtonKind { Primary, Social, Ghost, Danger }

@Composable
fun SkyButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: SkyButtonKind = SkyButtonKind.Primary,
    enabled: Boolean = true,
    large: Boolean = false,
    fillWidth: Boolean = false,
    icon: (@Composable (Color) -> Unit)? = null,
    preferred: Boolean = false,
    contentColor: Color? = null,
) {
    val dark = LocalEmufiiDarkTheme.current
    // `.btn-primary`, `.sky-join`, `.hero-more`, `.btn-danger` from the desktop's app.css and sky.css.
    val (container, ink) = when (kind) {
        SkyButtonKind.Primary -> accentUi() to onAccentUi()
        SkyButtonKind.Social -> socialUi() to onSocialUi()
        SkyButtonKind.Danger -> (if (dark) ErrorDark else ErrorLight).let { it.copy(alpha = 0.14f) to it }
        SkyButtonKind.Ghost -> Soft.button() to MaterialTheme.colorScheme.onSurface
    }
    val glow = when (kind) {
        SkyButtonKind.Primary -> container
        SkyButtonKind.Social -> container
        else -> null
    }
    Row(
        modifier = modifier
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
            .heightIn(min = if (large) LARGE_HEIGHT else BUTTON_HEIGHT)
            .then(if (glow != null && enabled && dark) Modifier.buttonGlow(glow) else Modifier)
            .skyTap(PillShape, enabled = enabled, preferred = preferred, onClick = onClick)
            .background(container)
            .fadedOff(enabled, DISABLED_ALPHA)
            .padding(horizontal = if (large) 28.dp else 22.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val tint = contentColor ?: ink
        icon?.invoke(tint)
        Text(
            label,
            style = if (large) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.ExtraBold,
            fontSize = if (large) 16.sp else 14.sp,
            color = tint,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Teal: play, launch, confirm. The one obvious action of a screen. */
@Composable
fun SkyPrimaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    large: Boolean = false,
    fillWidth: Boolean = false,
    icon: (@Composable (Color) -> Unit)? = null,
    preferred: Boolean = false,
) = SkyButton(label, onClick, modifier, SkyButtonKind.Primary, enabled, large, fillWidth, icon, preferred)

@Composable
fun SkyGhostButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    fillWidth: Boolean = false,
    icon: (@Composable (Color) -> Unit)? = null,
) = SkyButton(label, onClick, modifier, SkyButtonKind.Ghost, enabled, false, fillWidth, icon)

/** The desktop's `0 6px 18px var(--accent-subtle)` under a filled button: one soft tinted shadow. */
fun Modifier.buttonGlow(color: Color): Modifier = this.graphicsLayer {
    shadowElevation = 6.dp.toPx()
    shape = PillShape
    clip = false
    spotShadowColor = color
    ambientShadowColor = color.copy(alpha = 0.4f)
}

private const val PRESS_DROP = 0.03f
private const val DISABLED_ALPHA = 0.45f
private val BUTTON_HEIGHT = 44.dp
private val LARGE_HEIGHT = 56.dp
