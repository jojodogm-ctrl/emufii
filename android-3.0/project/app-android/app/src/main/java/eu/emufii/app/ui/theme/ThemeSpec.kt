package eu.emufii.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.ui.graphics.Color

/**
 * Everything a theme can change, as values. The names the app reads (`Teal.bright`, `Night.plate`, `ShellDark`…)
 * stay where they were and read the active spec; [ThemeSpec.Default] holds today's values, so with no theme the app
 * draws exactly what it drew before.
 */
@Immutable
data class ThemeSpec(
    val id: String,
    val shell: Shells,
    val plate: Plates,
    val edge: Edges,
    val ink: Inks,
    val teal: Cuts,
    val coral: Cuts,
    val violet: Color,
    val violetDark: Color,
    val skyNightTop: Color,
    val semantic: Semantic,
    val night: NightTokens,
    val day: DayTokens,
    val oled: OledTokens,
    val shelf: ShelfFills,
    val material: PlateMaterial,
    val typography: Typography,
    /** Colours a theme sets by name, over the defaults written where each is drawn ([themeColor]). */
    val colors: Map<String, Color> = emptyMap(),
    /** Sound files by slot name (`hover`, `click`, `card_seat`…), absolute paths in the theme's unpacked folder. */
    val sounds: Map<String, String> = emptyMap(),
    val cursor: CursorSpec = CursorSpec(),
    val backdrop: BackdropSpec = BackdropSpec(),
    val surfaces: SurfaceSpec = SurfaceSpec(),
    val layout: LayoutSpec = LayoutSpec(),
) {
    companion object {
        val Default = ThemeSpec(
            id = "emufii.default",
            shell = Shells(
                light = Color(0xFFF1EFEA), lightLow = Color(0xFFE2DFD7),
                dark = Color(0xFF120F1D), darkLow = Color(0xFF090711),
                oled = Color(0xFF000000),
            ),
            plate = Plates(
                light = Color(0xFFFFFFFF), lightLow = Color(0xFFF7F5F1),
                dark = Color(0xFF272238), darkLow = Color(0xFF1C1929),
                oled = Color(0xFF000000), oledLow = Color(0xFF000000),
            ),
            edge = Edges(light = Color(0x1F221B26), dark = Color(0x1FF0EAF5), oled = Color(0x24FFFFFF)),
            ink = Inks(
                text = Color(0xFF221B26), textMuted = Color(0xFF6E6475),
                darkText = Color(0xFFF0EAF5), darkTextMuted = Color(0xFFBDB6CC),
            ),
            teal = Cuts(
                bright = Color(0xFF3FCFC0), deep = Color(0xFF0E9C8F), ink = Color(0xFF0A4A44),
                darkBright = Color(0xFF5CE0D2), onBright = Color(0xFF0A4A44),
            ),
            coral = Cuts(
                bright = Color(0xFFEE6FA3), deep = Color(0xFFC24B7E), ink = Color(0xFF5A1D3E),
                darkBright = Color(0xFFF793BC), onBright = Color(0xFF3A0C22),
            ),
            violet = Color(0xFF6B72E0),
            violetDark = Color(0xFF8E93EC),
            skyNightTop = Color(0xFF0C0918),
            semantic = Semantic(
                goodLight = Color(0xFF1FA98B), goodDark = Color(0xFF3BC4A6),
                warnLight = Color(0xFFC98A12), warnDark = Color(0xFFE3A83C),
                errorLight = Color(0xFFE5604F), errorDark = Color(0xFFF0796A),
                infoLight = Color(0xFF5A8FD8), infoDark = Color(0xFF82AFE6),
            ),
            night = NightTokens(
                floor = Color(0xFF120F1D), floorLow = Color(0xFF090711),
                plate = Color(0xBF272238), plateLow = Color(0xB31C1929),
                hairline = Color(0x14FFFFFF),
                ink = Color(0xFFF0EAF5), inkSecondary = Color(0xFFBDB6CC), inkTertiary = Color(0xFFA8A0BA),
                label = Color(0xFF1E1B28), panel = Color(0xFF1C1929),
            ),
            day = DayTokens(
                floor = Color(0xFFF1EFEA), floorLow = Color(0xFFE2DFD7),
                plate = Color(0xE6FFFFFF), hairline = Color(0x14241610),
                ink = Color(0xFF221B26), inkSecondary = Color(0xFF6E6475), inkTertiary = Color(0xFF655B6E),
                rail = Color(0xEBFFFFFF),
            ),
            oled = OledTokens(plate = Color(0xFF000000), plateLow = Color(0xFF000000), hairline = Color(0x24FFFFFF)),
            shelf = ShelfFills(light = 0.17f, dark = 0.14f, oled = 0.13f),
            material = PlateMaterial(
                shadowInk = Color(0xFF241610),
                reach = 3f,
                spotLight = 0.10f, spotDark = 0.45f, spotTintLight = 0.22f, spotTintDark = 0.35f,
                ambientLight = 0.04f, ambientDark = 0.22f, ambientTintLight = 0.30f, ambientTintDark = 0.50f,
            ),
            typography = DefaultTypography,
        )
    }
}

@Immutable data class Shells(val light: Color, val lightLow: Color, val dark: Color, val darkLow: Color, val oled: Color)

@Immutable data class Plates(
    val light: Color, val lightLow: Color, val dark: Color, val darkLow: Color, val oled: Color, val oledLow: Color,
)

@Immutable data class Edges(val light: Color, val dark: Color, val oled: Color)

@Immutable data class Inks(val text: Color, val textMuted: Color, val darkText: Color, val darkTextMuted: Color)

/** One accent's cuts: the play axis (teal by default) and the social one (coral). */
@Immutable data class Cuts(val bright: Color, val deep: Color, val ink: Color, val darkBright: Color, val onBright: Color)

@Immutable data class Semantic(
    val goodLight: Color, val goodDark: Color,
    val warnLight: Color, val warnDark: Color,
    val errorLight: Color, val errorDark: Color,
    val infoLight: Color, val infoDark: Color,
)

@Immutable data class NightTokens(
    val floor: Color, val floorLow: Color, val plate: Color, val plateLow: Color, val hairline: Color,
    val ink: Color, val inkSecondary: Color, val inkTertiary: Color, val label: Color, val panel: Color,
)

@Immutable data class DayTokens(
    val floor: Color, val floorLow: Color, val plate: Color, val hairline: Color,
    val ink: Color, val inkSecondary: Color, val inkTertiary: Color, val rail: Color,
)

@Immutable data class OledTokens(val plate: Color, val plateLow: Color, val hairline: Color)

@Immutable data class ShelfFills(val light: Float, val dark: Float, val oled: Float)

/** Where a backdrop glow takes its colour: the selected game's two cover tones, or one of the theme's accents. */
enum class GlowSource { CoverA, CoverB, Play, Social, Depth }

/** `radial-gradient(rx% ry% at x% y%, …)` over the box, at [alpha] of its source's colour. */
@Immutable data class Glow(val x: Float, val y: Float, val rx: Float, val ry: Float, val source: GlowSource, val alpha: Float)

/**
 * The light behind the library, drawn in order. The covers' tones stay the source wherever a glow names them: a
 * theme sets how they are spread, never what colour a game is.
 */
@Immutable data class BackdropSpec(
    val day: List<Glow> = listOf(
        Glow(0.78f, 0.22f, 0.40f, 0.36f, GlowSource.CoverA, 0.18f),
        Glow(0.92f, 0.92f, 0.50f, 0.44f, GlowSource.Play, 0.16f),
        Glow(0.18f, 0.10f, 0.50f, 0.44f, GlowSource.Social, 0.16f),
    ),
    val night: List<Glow> = listOf(
        Glow(0.00f, 1.00f, 0.60f, 0.50f, GlowSource.Social, 0.08f),
        Glow(0.82f, 0.12f, 0.50f, 0.40f, GlowSource.CoverA, 0.26f),
        Glow(0.70f, 0.64f, 0.40f, 0.36f, GlowSource.CoverB, 0.22f),
        Glow(0.24f, 0.34f, 0.48f, 0.42f, GlowSource.Depth, 0.17f),
    ),
)

/**
 * The pad's neon ring: its colours (the play accent's when unset), the band's share of the target, the halo's three
 * strengths, the white edges, and how long one breath lasts. Its moves and jumps are not a theme's to change.
 */
@Immutable data class CursorSpec(
    val startLight: Color? = null,
    val startDark: Color? = null,
    val end: Color? = null,
    val band: Float = 0.12f,
    val haloFar: Float = 0.16f,
    val haloNear: Float = 0.30f,
    val haloCore: Float = 0.55f,
    val edgeTop: Float = 0.50f,
    val edgeBottom: Float = 0.30f,
    val edgeInner: Float = 0.40f,
    val breathMs: Double = 1800.0,
)

/** The plates' shadows: their ink, how far they reach, and the alphas the window's full-strength shadows take. */
@Immutable data class PlateMaterial(
    val shadowInk: Color,
    val reach: Float,
    val spotLight: Float, val spotDark: Float, val spotTintLight: Float, val spotTintDark: Float,
    val ambientLight: Float, val ambientDark: Float, val ambientTintLight: Float, val ambientTintDark: Float,
)

/**
 * A colour drawn somewhere specific, by its theme name: the theme's if it sets one, else [default], the value that was
 * written there before themes. With no theme setting any, a read is one test.
 */
fun themeColor(key: String, default: Long): Color {
    val set = ThemeRegistry.active.colors
    return if (set.isEmpty()) Color(default) else set[key] ?: Color(default)
}

/**
 * The spec the app draws with. Held in snapshot state: a theme applied later redraws exactly what reads it, with
 * nothing torn down, and a read costs one state lookup, nothing per frame when nothing changes.
 */
object ThemeRegistry {
    private val state = mutableStateOf(ThemeSpec.Default, referentialEqualityPolicy())

    val active: ThemeSpec get() = state.value

    fun publish(spec: ThemeSpec) {
        state.value = spec
    }
}
