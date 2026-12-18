package eu.emufii.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object Radius {
    val inset = 14.dp
    val artwork = 16.dp
    val action = 18.dp
    val tile = 20.dp
    val panel = 24.dp
    val card = CardCorner
}

val PanelShape = RoundedCornerShape(Radius.panel)

object Spacing {
    val xxs = 2.dp
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    val xxxl = 48.dp
}

object Lift {
    val chip = 2.dp
    val card = 4.dp
    val selected = 10.dp
    val floating = 16.dp
}

/** Android's minimum touch target; the gamepad ring is drawn around it, not around the visual. */
val TouchTarget = 48.dp

/** The desktop's dark theme (`app-desktop/.../theme.css`), value for value: the default sky. */
object Night {
    val floor: Color get() = ThemeRegistry.active.night.floor
    val floorLow: Color get() = ThemeRegistry.active.night.floorLow
    /** rgba(39, 34, 56, 0.75): the stars show through, as on the PC. */
    val plate: Color get() = ThemeRegistry.active.night.plate
    val plateLow: Color get() = ThemeRegistry.active.night.plateLow
    val hairline: Color get() = ThemeRegistry.active.night.hairline
    val ink: Color get() = ThemeRegistry.active.night.ink
    val inkSecondary: Color get() = ThemeRegistry.active.night.inkSecondary
    val inkTertiary: Color get() = ThemeRegistry.active.night.inkTertiary
    /** The shelf's label plate; the rail wears it too. */
    val label: Color get() = ThemeRegistry.active.night.label
    val railTop: Color get() = label
    val railBottom: Color get() = label
    /** Flyouts and the profile card: `#floatingCloudPanel`. */
    val panel: Color get() = ThemeRegistry.active.night.panel
}

object Day {
    val floor: Color get() = ThemeRegistry.active.day.floor
    val floorLow: Color get() = ThemeRegistry.active.day.floorLow
    val plate: Color get() = ThemeRegistry.active.day.plate
    val hairline: Color get() = ThemeRegistry.active.day.hairline
    val ink: Color get() = ThemeRegistry.active.day.ink
    val inkSecondary: Color get() = ThemeRegistry.active.day.inkSecondary
    val inkTertiary: Color get() = ThemeRegistry.active.day.inkTertiary
    val rail: Color get() = ThemeRegistry.active.day.rail
}

object Oled {
    val plate: Color get() = ThemeRegistry.active.oled.plate
    val plateLow: Color get() = ThemeRegistry.active.oled.plateLow
    val hairline: Color get() = ThemeRegistry.active.oled.hairline
}

/** `--soft-bg`, `--soft-bg-hover`, `--soft-border`: the ink at 6, 11 and 12 %, for wells, ghost buttons and rows. */
object Soft {
    @Composable
    fun bg(): Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)

    @Composable
    fun hover(): Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.11f)

    @Composable
    fun border(): Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)

    /** `.btn-secondary` and `.hero-more`: 9 %. */
    @Composable
    fun button(): Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f)
}

/** `--accent-ui` / `--on-accent`: what carries a primary button, per theme. */
@Composable
fun accentUi(): Color = if (LocalEmufiiDarkTheme.current) Teal.darkBright else Teal.deep

@Composable
fun onAccentUi(): Color = if (LocalEmufiiDarkTheme.current) Teal.ink else Color.White

/** The PC's coral buttons (`.sky-join`, `.hero-join`): #EE6FA3 under #3A0C22 on the night, deep under white by day. */
@Composable
fun socialUi(): Color = if (LocalEmufiiDarkTheme.current) Coral.bright else Coral.deep

@Composable
fun onSocialUi(): Color = if (LocalEmufiiDarkTheme.current) Coral.onBright else Color.White

@Composable
fun hairline(): Color = when {
    LocalEmufiiOledTheme.current -> Oled.hairline
    LocalEmufiiDarkTheme.current -> Night.hairline
    else -> Day.hairline
}
