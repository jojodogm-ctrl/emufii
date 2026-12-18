package eu.emufii.app.ui.screens.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.ui.theme.accentUi

internal const val ADD_KEY = "library:add"

@Composable
internal fun AddGamesMark(size: Dp, ink: Color = accentUi()) {
    Canvas(Modifier.size(size)) {
        val u = this.size.minDimension / 32f
        val corner = CornerRadius(3.5f * u)
        drawRoundRect(ink.copy(alpha = .23f), Offset(1f, 4f) * u, Size(20f * u, 23f * u), corner)
        drawRoundRect(ink.copy(alpha = .14f), Offset(7f, 7f) * u, Size(23f * u, 23f * u), corner)
        drawRoundRect(ink, Offset(7f, 7f) * u, Size(23f * u, 23f * u), corner, style = Stroke(1.7f * u))
        drawLine(ink.copy(alpha = .55f), Offset(11f, 8f) * u, Offset(11f, 29f) * u, 1.3f * u)
        drawLine(ink, Offset(16f, 18.5f) * u, Offset(25f, 18.5f) * u, 2.4f * u, StrokeCap.Round)
        drawLine(ink, Offset(20.5f, 14f) * u, Offset(20.5f, 23f) * u, 2.4f * u, StrokeCap.Round)
    }
}

@Composable
internal fun AddStageBackdrop() {
    val base = MaterialTheme.colorScheme.surface
    val light = lerp(base, accentUi(), .21f)
    Spacer(Modifier.fillMaxSize().drawWithCache {
        val wash = Brush.radialGradient(listOf(light, base), center = Offset(size.width * .49f, size.height * .45f),
            radius = size.maxDimension * .65f)
        onDrawBehind { drawRect(wash) }
    })
}

@Composable
internal fun AddStageTitle(maxHeight: Dp) {
    val mark = (maxHeight * .42f).coerceIn(24.dp, 55.dp)
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        AddGamesMark(mark)
        Text(stringResource(R.string.library_add_games), color = MaterialTheme.colorScheme.onSurface,
            fontSize = (mark.value * .46f).coerceIn(15f, 24f).sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
