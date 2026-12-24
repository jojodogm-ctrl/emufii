package eu.emufii.app.ui.theme

import androidx.compose.ui.graphics.Color

// Each name reads the active theme; ThemeSpec.Default holds the values these used to be.
private val spec: ThemeSpec get() = ThemeRegistry.active

val ShellLight: Color get() = spec.shell.light
val ShellLightLow: Color get() = spec.shell.lightLow

val ShellDark: Color get() = spec.shell.dark
val ShellDarkLow: Color get() = spec.shell.darkLow

/** True black: OLED pixels stay off. */
val ShellOled: Color get() = spec.shell.oled

val PlateLight: Color get() = spec.plate.light
val PlateLightLow: Color get() = spec.plate.lightLow

val PlateDark: Color get() = spec.plate.dark
val PlateDarkLow: Color get() = spec.plate.darkLow

val PlateOled: Color get() = spec.plate.oled
val PlateOledLow: Color get() = spec.plate.oledLow

/** `--soft-border`: the ink at 12 %; OLED keeps the desktop's plate border. */
val EdgeLight: Color get() = spec.edge.light
val EdgeDark: Color get() = spec.edge.dark
val EdgeOled: Color get() = spec.edge.oled

val InkText: Color get() = spec.ink.text
val InkTextMuted: Color get() = spec.ink.textMuted
val InkDarkText: Color get() = spec.ink.darkText
val InkDarkTextMuted: Color get() = spec.ink.darkTextMuted

val GlyphInk: Color get() = InkText

object Coral {
    val bright: Color get() = spec.coral.bright
    val deep: Color get() = spec.coral.deep
    val ink: Color get() = spec.coral.ink
    val darkBright: Color get() = spec.coral.darkBright
    /** The ink the desktop sets on a coral fill. */
    val onBright: Color get() = spec.coral.onBright
    val soft: Color get() = bright.copy(alpha = 0.20f)
}

object Teal {
    val bright: Color get() = spec.teal.bright
    val deep: Color get() = spec.teal.deep
    val ink: Color get() = spec.teal.ink
    val darkBright: Color get() = spec.teal.darkBright
    val soft: Color get() = bright.copy(alpha = 0.20f)
}

object Shelf {
    val fillLight: Float get() = spec.shelf.light
    val fillDark: Float get() = spec.shelf.dark
    val fillOled: Float get() = spec.shelf.oled
}

val Violet: Color get() = spec.violet
val VioletDark: Color get() = spec.violetDark

object SkyInk {
    val nightTop: Color get() = spec.skyNightTop
    val nightFloor: Color get() = ShellDarkLow
    val dayFloor: Color get() = ShellLight
    val dayFloorLow: Color get() = ShellLightLow
}

val GoodLight: Color get() = spec.semantic.goodLight
val GoodDark: Color get() = spec.semantic.goodDark

val WarnLight: Color get() = spec.semantic.warnLight
val WarnDark: Color get() = spec.semantic.warnDark

/** Amber type by day: the beads' own amber is too pale to be read on glass. */
val WarnType: Color get() = themeColor("warn-type", 0xFF925E00)

val ErrorLight: Color get() = spec.semantic.errorLight
val ErrorDark: Color get() = spec.semantic.errorDark

val InfoLight: Color get() = spec.semantic.infoLight
val InfoDark: Color get() = spec.semantic.infoDark

@Deprecated("DUOTONE SHELVES: use Teal.bright", ReplaceWith("Teal.bright"))
val TrayCyan: Color get() = Teal.bright

@Deprecated("DUOTONE SHELVES: use Teal.soft", ReplaceWith("Teal.soft"))
val TrayCyanSoft: Color get() = Teal.soft

@Deprecated("DUOTONE SHELVES: use Teal.ink", ReplaceWith("Teal.ink"))
val TrayCyanInk: Color get() = Teal.ink

@Deprecated("DUOTONE SHELVES: use Teal.deep", ReplaceWith("Teal.deep"))
val TrayCyanDeep: Color get() = Teal.deep

@Deprecated("DUOTONE SHELVES: use ErrorLight/ErrorDark", ReplaceWith("ErrorLight"))
val ShellRed: Color get() = ErrorLight

@Deprecated("DUOTONE SHELVES: use GoodLight/GoodDark", ReplaceWith("GoodLight"))
val AccentGreen: Color get() = GoodLight

@Deprecated("DUOTONE SHELVES: use Teal.bright", ReplaceWith("Teal.bright"))
val Accent: Color get() = Teal.bright

@Deprecated("DUOTONE SHELVES: use Teal.soft", ReplaceWith("Teal.soft"))
val AccentSoft: Color get() = Teal.soft
