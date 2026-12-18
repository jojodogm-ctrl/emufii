package eu.emufii.app.update

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.ui.theme.Coral
import eu.emufii.app.ui.theme.InkDarkText
import eu.emufii.app.ui.theme.ShellDark
import eu.emufii.app.ui.theme.Teal

internal val ART_WIDTH = 202.dp

@Composable
internal fun UpdateArtwork(version: String) {
    Column(
        Modifier.width(ART_WIDTH).fillMaxHeight().clipToBounds().drawBehind {
            drawRect(ShellDark)
            drawRect(Brush.radialGradient(listOf(Coral.soft, Color.Transparent), Offset.Zero, size.height))
            drawRect(Brush.radialGradient(listOf(Teal.soft, Color.Transparent), Offset(size.width, size.height), size.height))
            val center = Offset(size.width / 2, size.height * 0.4f)
            val radii = Offset(size.width * 0.75f, size.height * 0.2f)
            for (angle in listOf(-32f, 38f)) {
                rotate(angle, center) {
                    drawOval(InkDarkText.copy(alpha = 0.14f), center - radii,
                        Size(radii.x * 2, radii.y * 2), style = Stroke(1.dp.toPx()))
                }
            }
        }.padding(horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Image(painterResource(R.drawable.emufii_logo_v3), null, Modifier.size(112.dp).rotate(-9f))
        val size = when {
            version.length <= 7 -> 36.sp
            version.length <= 12 -> 24.sp
            else -> 18.sp
        }
        Text(
            version, Modifier.padding(top = 18.dp), color = InkDarkText,
            fontSize = size, lineHeight = size * 1.1f, fontWeight = FontWeight.Black,
            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis
        )
        Text("GitHub Releases", Modifier.padding(top = 4.dp), color = InkDarkText.copy(alpha = 0.8f),
            fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun UpdateHeading(title: String, inlineVersion: String?) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        if (inlineVersion != null) {
            Image(painterResource(R.drawable.emufii_logo_v3), null, Modifier.size(52.dp))
        }
        Column {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onSurface)
            if (inlineVersion != null) {
                Text("$inlineVersion  ·  GitHub Releases", fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
