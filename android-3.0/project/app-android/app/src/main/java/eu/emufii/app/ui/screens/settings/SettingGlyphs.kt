package eu.emufii.app.ui.screens.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** One glyph per kind of setting, on the rail's 24-unit grid; a [filled] one is a brand's own mark, Discord's from `ic_discord.xml`. */
enum class SettingGlyph(d: String, val filled: Boolean = false) {
    User("M12 12a4.5 4.5 0 1 0 0-9 4.5 4.5 0 0 0 0 9Zm-8 9c0-4 3.6-7 8-7s8 3 8 7"),
    Shelf("M4 4h4v16H4zM10 4h4v16h-4zM16 6l3.5-1 2 15-3.5 1z"),
    Grid("M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z"),
    Brush("M14 4l6 6-8 8H6v-6zM4 20h4"),
    Image("M4 5h16v14H4zM4 16l5-5 4 4 3-3 4 4M15 9.5a1.5 1.5 0 1 0 0-.01"),
    Sliders("M5 4v16M12 4v16M19 4v16M3 9h4M10 15h4M17 7h4"),
    Info("M12 22a10 10 0 1 0 0-20 10 10 0 0 0 0 20ZM12 11v6M12 7.5v.01"),
    Photo("M4 7h4l2-3h4l2 3h4v13H4zM12 17a4 4 0 1 0 0-8 4 4 0 0 0 0 8Z"),
    Pen("M4 20h4L20 8l-4-4L4 16zM14 6l4 4"),
    Discord("M18.94 5.56C17.65 4.95 16.26 4.51 14.82 4.26C14.64 4.58 14.43 5.01 14.29 5.36C12.75 5.12 11.22 5.12 9.71 5.36C9.57 5.01 9.36 4.58 9.18 4.26C7.73 4.51 6.34 4.95 5.05 5.56C2.44 9.51 1.73 13.35 2.09 17.15C3.82 18.44 5.5 19.23 7.15 19.74C7.55 19.18 7.92 18.58 8.23 17.95C7.63 17.73 7.06 17.45 6.52 17.12C6.67 17.02 6.81 16.91 6.94 16.79C10.23 18.33 13.81 18.33 17.06 16.79C17.2 16.91 17.34 17.02 17.48 17.12C16.94 17.45 16.36 17.73 15.77 17.96C16.08 18.58 16.44 19.18 16.85 19.74C18.5 19.23 20.18 18.44 21.91 17.15C22.33 12.75 21.21 8.94 18.94 5.56ZM8.68 14.81C7.69 14.81 6.88 13.89 6.88 12.77C6.88 11.64 7.67 10.72 8.68 10.72C9.68 10.72 10.49 11.64 10.48 12.77C10.48 13.89 9.68 14.81 8.68 14.81ZM15.32 14.81C14.33 14.81 13.52 13.89 13.52 12.77C13.52 11.64 14.32 10.72 15.32 10.72C16.33 10.72 17.14 11.64 17.12 12.77C17.12 13.89 16.33 14.81 15.32 14.81Z", filled = true),
    Eye("M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12Zm10 3a3 3 0 1 0 0-6 3 3 0 0 0 0 6Z"),
    Trash("M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13"),
    Folder("M3 6h6l2 2h10v11H3z"),
    Refresh("M20 12a8 8 0 1 1-2.3-5.6M20 4v5h-5"),
    Layout("M4 4h16v6H4zM4 14h7v6H4zM15 14h5v6h-5z"),
    Sort("M7 4v16M3 16l4 4 4-4M17 20V4M13 8l4-4 4 4"),
    Clock("M12 22a10 10 0 1 0 0-20 10 10 0 0 0 0 20ZM12 7v5l3 3"),
    Hide("M3 3l18 18M10.5 6.2A10 10 0 0 1 22 12s-1.2 2-3.4 3.9M6.4 6.5C3.8 8.3 2 12 2 12s4 7 10 7c1.6 0 3-.4 4.3-1"),
    Ban("M12 22a10 10 0 1 0 0-20 10 10 0 0 0 0 20ZM5 5l14 14"),
    Console("M3 8a3 3 0 0 1 3-3h12a3 3 0 0 1 3 3v8a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3zM7 10v4M5 12h4M16 11v.01M18 13v.01"),
    Magic("M5 19L15 9M14 4v3M19 9h-3M18 5l-2 2M9 4l.5 1.5M4 9l1.5.5"),
    Handheld("M2 9a3 3 0 0 1 3-3h14a3 3 0 0 1 3 3v6a3 3 0 0 1-3 3H5a3 3 0 0 1-3-3zM8 9h8v6H8z"),
    Card("M6 3h9l3 3v15H6zM9 3v5h6V3"),
    Theme("M12 3a9 9 0 1 0 9 9 7 7 0 0 1-9-9Z"),
    Shade("M3 5h18v14H3zM3 13c4-3 8 3 18 0"),
    Vignette("M3 5h18v14H3zM12 15a5 3 0 1 0 0-6 5 3 0 0 0 0 6Z"),
    Text("M5 6h14M12 6v13M8 19h8"),
    Motion("M4 16c3-8 6-8 8 0s5 8 8 0"),
    Sound("M4 9h4l5-4v14l-5-4H4zM17 8a5 5 0 0 1 0 8"),
    Music("M9 18V5l11-2v13M9 18a3 3 0 1 1-6 0 3 3 0 0 1 6 0ZM20 16a3 3 0 1 1-6 0 3 3 0 0 1 6 0Z"),
    Download("M12 3v12M7 10l5 5 5-5M4 20h16"),
    Check("M4 4h16v16H4zM8 12l3 3 5-6"),
    Database("M4 6c0-1.7 3.6-3 8-3s8 1.3 8 3-3.6 3-8 3-8-1.3-8-3Zm0 0v12c0 1.7 3.6 3 8 3s8-1.3 8-3V6M4 12c0 1.7 3.6 3 8 3s8-1.3 8-3"),
    Key("M14 10a5 5 0 1 0-4 4.9V18h3v3h4v-4l-3-3a5 5 0 0 0 0-4Zm-6 0v.01"),
    List("M8 6h12M8 12h12M8 18h12M4 6v.01M4 12v.01M4 18v.01"),
    Mode("M4 12a8 8 0 0 1 14-5.3M20 12a8 8 0 0 1-14 5.3M18 3v4h-4M6 21v-4h4"),
    Globe("M12 22a10 10 0 1 0 0-20 10 10 0 0 0 0 20ZM2 12h20M12 2c3 3 3 17 0 20M12 2c-3 3-3 17 0 20"),
    Bell("M6 16V11a6 6 0 1 1 12 0v5l2 2H4zM10 21h4"),
    Shield("M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6z"),
    Screen("M3 4h18v10H3zM7 18h10M9 14v4M15 14v4"),
    Gamepad("M6 9h12a4 4 0 0 1 4 4v1a3 3 0 0 1-5.4 1.8L15 14H9l-1.6 1.8A3 3 0 0 1 2 14v-1a4 4 0 0 1 4-4ZM8 11v3M6.5 12.5h3M16 12v.01M18 13.5v.01"),
    Bug("M8 9h8v7a4 4 0 0 1-8 0zM9 9a3 3 0 0 1 6 0M4 13h4M16 13h4M5 8l3 2M19 8l-3 2M5 19l3-2M19 19l-3-2"),
    Flag("M5 21V4M5 4h12l-2 4 2 4H5"),
    Heart("M12 20s-8-5-8-11a4.5 4.5 0 0 1 8-2.8A4.5 4.5 0 0 1 20 9c0 6-8 11-8 11Z"),
    Tag("M3 12V3h9l9 9-9 9zM7.5 7.5v.01"),
    Scale("M12 3v18M5 7h14M5 7l-3 6a3 3 0 0 0 6 0zM19 7l-3 6a3 3 0 0 0 6 0zM8 21h8"),
    Chat("M4 5h16v11H9l-5 4z"),
    Online("M2.5 9a14 14 0 0 1 19 0M5.5 12.5a9.5 9.5 0 0 1 13 0M8.6 16a5 5 0 0 1 6.8 0M12 19.5v.01"),
    Sun("M12 17a5 5 0 1 0 0-10 5 5 0 0 0 0 10ZM12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"),
    Battery("M3 7h15v10H3zM21 10v4M6.5 10v4M10 10v4"),
    Search("M11 18a7 7 0 1 0 0-14 7 7 0 0 0 0 14ZM21 21l-4.35-4.35");

    val path: Path by lazy { PathParser().parsePathString(d).toPath() }
}

@Composable
fun SettingGlyphIcon(glyph: SettingGlyph, color: Color, modifier: Modifier = Modifier, size: Dp = 22.dp) {
    Canvas(modifier.size(size)) { drawSettingGlyph(glyph, color) }
}

internal fun DrawScope.drawSettingGlyph(glyph: SettingGlyph, color: Color) {
    val unit = size.minDimension / 24f
    scale(unit, unit, pivot = Offset.Zero) {
        if (glyph.filled) drawPath(glyph.path, color = color)
        else drawPath(glyph.path, color = color, style = Stroke(width = 1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
