package eu.emufii.app.ui.sky

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import eu.emufii.app.ui.FrostKind
import eu.emufii.app.ui.frost
import eu.emufii.app.ui.frostFace
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme
import eu.emufii.app.ui.theme.Night
import eu.emufii.app.ui.theme.SurfaceNames

/** The fill of the shelf's label plate, in every theme. */
@Composable
fun labelInk(): Color = when {
    LocalEmufiiOledTheme.current && LocalEmufiiDarkTheme.current -> Color.Black
    LocalEmufiiDarkTheme.current -> Night.label
    else -> Color.White
}

/**
 * The shelf's label plate as a material: its fill, the faint light along its top and its shadow, in [shape]. Frosted,
 * it cuts what it holds to [shape]; [moved] as for [frostFace].
 */
@Composable
fun Modifier.labelPlate(shape: Shape, kind: FrostKind = FrostKind.Menu, moved: (() -> Float)? = null): Modifier {
    val frost = frost(SurfaceNames.PLATE, kind)
    return this
        .shadow(8.dp, shape, clip = false, ambientColor = eu.emufii.app.ui.theme.ShadowTone.ambient, spotColor = eu.emufii.app.ui.theme.ShadowTone.spot)
        .then(if (frost == null) Modifier.background(labelInk(), shape) else Modifier.frostFace(frost, shape, moved))
        .background(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.035f), 0.4f to Color.Transparent), shape)
        .then(if (oledInk()) Modifier.border(1.dp, eu.emufii.app.ui.theme.Oled.hairline, shape) else Modifier)
}

/** OLED's black plates: no shadow shows on black, a hairline draws their edge instead. */
@Composable
fun oledInk(): Boolean = LocalEmufiiOledTheme.current && LocalEmufiiDarkTheme.current

val LabelCorner = 10.dp
