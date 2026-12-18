package eu.emufii.app.ui.components

import eu.emufii.app.ui.theme.themeColor

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import eu.emufii.app.R

/** Front of the same UMD used by the 3D launch. The opening in the caddy exposes the release's artwork. */
@Composable
internal fun UmdFace(modifier: Modifier, artwork: @Composable () -> Unit) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth, maxHeight)
        // Orthographic bake: 63.5 mm square, label radius 28.7 mm, centre 1.29 mm above the caddy centre.
        Box(
            Modifier.offset(y = -side * (1.29f / 63.5f))
                .size(side * (57.6f / 63.5f)).clip(CircleShape).background(themeColor("umd-face.background", 0xFFE7E8EB)),
            contentAlignment = Alignment.TopCenter
        ) { artwork() }
        Image(
            painterResource(R.drawable.psp_umd_shell), contentDescription = null,
            contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()
        )
    }
}
