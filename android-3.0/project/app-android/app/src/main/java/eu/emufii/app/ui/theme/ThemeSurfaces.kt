package eu.emufii.app.ui.theme

import androidx.compose.ui.graphics.Color

/** How a theme's picture fills the surface it is laid on. */
enum class SurfaceFit(val key: String) { COVER("cover"), TILE("tile"), STRETCH("stretch") }

/** One picture on one surface. [path] is absolute once the spec is built, relative to the theme's folder before. */
data class SurfaceImage(val path: String, val fit: SurfaceFit = SurfaceFit.COVER, val opacity: Float = 1f, val tint: Color? = null)

/**
 * The pictures a theme lays on the app's surfaces, by surface name ([SurfaceNames]), for the light and the dark mode.
 * A surface with no picture is drawn as Emufii draws it: the default spec holds none.
 */
data class SurfaceSpec(val day: Map<String, SurfaceImage> = emptyMap(), val night: Map<String, SurfaceImage> = emptyMap()) {
    val isEmpty: Boolean get() = day.isEmpty() && night.isEmpty()

    /** The dark mode falls back to the light one's picture: one picture is enough for a theme that wants one look. */
    fun of(name: String, dark: Boolean): SurfaceImage? = if (dark) night[name] ?: day[name] else day[name]

    /** The surface's own picture in either mode before its fallback's: a card named by day keeps it at night over a night plate. */
    fun resolve(name: String, dark: Boolean): SurfaceImage? {
        var n: String? = name
        while (n != null) {
            of(n, dark)?.let { return it }
            n = SurfaceNames.fallback(n)
        }
        return null
    }
}

/** The surfaces a theme can name. A page falls back to [PAGE] when it has no picture of its own. */
object SurfaceNames {
    const val PAGE = "page"
    const val PAGE_LIBRARY = "page.library"
    const val PAGE_SESSIONS = "page.sessions"
    const val PAGE_SETTINGS = "page.settings"
    const val PAGE_STORE = "page.store"
    const val PLATE = "plate"
    const val CARD = "card"
    const val RAIL = "rail"
    const val STRIP = "strip"
    const val PANEL = "panel"

    fun fallback(name: String): String? = when (name) {
        CARD, RAIL, STRIP -> PLATE
        PANEL, PAGE_LIBRARY, PAGE_SESSIONS, PAGE_SETTINGS, PAGE_STORE -> PAGE
        else -> null
    }

    val ALL = listOf(PAGE, PAGE_LIBRARY, PAGE_SESSIONS, PAGE_SETTINGS, PAGE_STORE, PLATE, CARD, RAIL, STRIP, PANEL)
}
