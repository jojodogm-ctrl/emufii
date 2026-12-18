package eu.emufii.app

import eu.emufii.app.settings.ScrapeField

internal class CataloguePolicy(val release: Boolean) {
    private val edition = "android-3"

    val scrapeFields = if (release) {
        listOf(ScrapeField.ICON, ScrapeField.HERO, ScrapeField.LOGO, ScrapeField.SCREENSHOTS, ScrapeField.JINGLE)
    } else ScrapeField.entries

    fun accepts(value: String?): Boolean = !release || value == edition

    fun cache(file: String): String = if (release) "$edition-$file" else file

    fun blocked(host: String, path: String = ""): Boolean {
        if (!release) return false
        val domain = host.lowercase().trimEnd('.')
        if (domain == "raw.githubusercontent.com") {
            val resource = path.trimStart('/').lowercase()
            return resource.substringBefore('/') in legacyArchives && !resource.startsWith("xlenore/ps2-covers/")
        }
        if (domain == "art.gametdb.com" || domain == "images.launchbox-app.com" || domain == "photos.imageevent.com") return false
        return oldMedia.any { domain == it || domain.endsWith(".$it") }
    }

    private val legacyArchives = setOf("johaknigiu", "xlenore", "libretro-thumbnails")
    private val oldMedia = setOf("gametdb.com", "launchbox-app.com", "videogamemanual.com", "imageevent.com")
}

internal val appCatalogue = CataloguePolicy(BuildConfig.BUILD_TYPE == "release")
