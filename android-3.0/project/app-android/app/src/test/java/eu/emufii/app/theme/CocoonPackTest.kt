package eu.emufii.app.theme

import androidx.compose.ui.graphics.Color
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class CocoonPackTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10)
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 16)
    private val gif = "GIF89a".toByteArray()

    private fun zip(vararg files: Pair<String, ByteArray>): File = tmp.newFile().also { file ->
        ZipOutputStream(file.outputStream()).use { out ->
            for ((path, data) in files) {
                out.putNextEntry(ZipEntry(path))
                out.write(data)
                out.closeEntry()
            }
        }
    }

    private fun theme(vararg colours: Pair<String, String>, more: JSONObject.() -> Unit = {}): ByteArray = JSONObject()
        .put("name", "Harbour at dusk").put("author", "A player").put("version", "1.2.0")
        .put("color_scheme", JSONObject().apply { for ((k, v) in colours) put(k, v) })
        .apply(more).toString().toByteArray()

    private fun palette(converted: CocoonPack.Converted): JSONObject =
        JSONObject(String(converted.files.getValue("tokens.json"))).getJSONObject("palette")

    private fun parsed(converted: CocoonPack.Converted): ThemeData =
        ThemeTokens.parse(String(converted.files.getValue("tokens.json")), emptySet())

    private fun colour(palette: JSONObject, name: String): Color = requireNotNull(ThemeTokens.parseColor(palette.getString(name)))

    private val dusk = arrayOf(
        "background_gradient_start" to "#2B2530", "background_gradient_end" to "#1D1822",
        "card_gradient_start" to "#E8A8D8", "card_gradient_end" to "#D9B4E4",
        "text_primary" to "#FAFAFA", "text_secondary" to "#C4EFE3",
        "accent_gradient_start" to "#14868A", "accent_gradient_end" to "#0F6C70",
    )

    @Test
    fun aPackZippedWithItsFolderInstallsAsATheme() {
        val pack = zip(
            "Harbour Pack/theme.json" to theme(*dusk) { put("wallpaper_main", "main.png").put("wallpaper_external", "external.png").put("music_playlist", "music/a.mp3") },
            "Harbour Pack/wallpapers/main.png" to jpeg,
            "Harbour Pack/wallpapers/external.png" to png,
            "Harbour Pack/preview.png" to png,
            "Harbour Pack/music/a.mp3" to ByteArray(64),
            "Harbour Pack/smart_folders/by_platform/gba/icon.png" to png,
            "__MACOSX/Harbour Pack/._theme.json" to ByteArray(4),
        )
        assertTrue(CocoonPack.holds(pack))
        val converted = CocoonPack.read(pack)
        assertEquals(setOf("images/main.jpg", "images/external.png", "previews/card.png", "README.txt", "tokens.json"), converted.files.keys)
        assertEquals(setOf(CocoonPack.Left.MUSIC, CocoonPack.Left.FOLDER_ICONS), converted.left)

        val archive = tmp.newFile()
        archive.outputStream().use { ThemeArchive.write(it, converted.manifest, converted.files) }
        val manifest = ThemeArchive.unpack(archive, tmp.newFolder(), appVersion = 0)
        assertEquals("Harbour at dusk", manifest.name)
        assertTrue(manifest.id.startsWith("cocoon.harbour-at-dusk-"))

        val data = parsed(converted)
        assertTrue(data.warnings.toString(), data.warnings.isEmpty())
        assertEquals(setOf(ThemePart.COLORS, ThemePart.SURFACES), data.parts)
        assertEquals("images/main.jpg", data.surfaces?.day?.get("page")?.path)
        assertEquals("images/external.png", data.surfaces?.day?.get("panel")?.path)
    }

    @Test
    fun lightCardsOverADarkFloorAreDrawnBackUntilTheTextReads() {
        val p = palette(CocoonPack.read(zip("theme.json" to theme(*dusk))))
        val ink = colour(p, "ink.dark-text")
        assertEquals("#FAFAFA", p.getString("ink.dark-text"))
        assertEquals("#2B2530", p.getString("shell.dark"))
        assertNotEquals("#E8A8D8", p.getString("plate.dark"))
        for (ground in listOf("shell.dark", "shell.dark-low", "plate.dark", "plate.dark-low", "night.label")) {
            assertTrue(ground, ThemeTokens.contrast(ink, colour(p, ground)) >= 4.5f)
            assertTrue(ground, ThemeTokens.contrast(colour(p, "ink.dark-text-muted"), colour(p, ground)) >= 4.5f)
        }
        assertFalse(p.has("plate.light"))
        assertFalse(p.has("day.ink"))
    }

    @Test
    fun aLightSchemeFillsTheLightTokensAndKeepsWhatAlreadyReads() {
        val p = palette(CocoonPack.read(zip("theme.json" to theme(
            "background_gradient_start" to "#F4EFE6", "card_gradient_start" to "#FFFFFF", "text_primary" to "#2A2A2A",
        ))))
        assertEquals("#FFFFFF", p.getString("plate.light"))
        assertEquals("#2A2A2A", p.getString("ink.text"))
        assertEquals("#2A2A2A", p.getString("day.ink"))
        assertFalse(p.has("plate.dark"))
        assertFalse(p.has("play.bright"))
    }

    @Test
    fun textThatDoesNotReadOnItsOwnFloorIsReplaced() {
        val p = palette(CocoonPack.read(zip("theme.json" to theme("background_gradient_start" to "#202020", "text_primary" to "#303030"))))
        assertEquals("#FFFFFF", p.getString("ink.dark-text"))
    }

    @Test
    fun theAccentComesWithALabelThatReadsOnIt() {
        val alone = ThemeTokens.parse("""{"palette":{"play.bright":"#14868A"}}""", emptySet())
        assertFalse("Emufii's own label reads on this accent: pick a dimmer one", ThemePart.COLORS in alone.parts)

        val p = palette(CocoonPack.read(zip("theme.json" to theme(*dusk))))
        assertEquals("#14868A", p.getString("play.bright"))
        assertTrue(ThemeTokens.contrast(colour(p, "play.on-bright"), colour(p, "play.bright")) >= 3f)
        assertTrue(ThemeTokens.contrast(colour(p, "play.ink"), colour(p, "play.dark-bright")) >= 4.5f)
        assertTrue(ThemeTokens.contrast(colour(p, "play.dark-bright"), colour(p, "plate.dark")) >= 3f)
        assertTrue(ThemeTokens.contrast(Color.White, colour(p, "play.deep")) >= 3f)
    }

    @Test
    fun everySchemeKeepsItsColoursThroughTheGate() {
        val shades = listOf("#000000", "#1C2333", "#5A4A6A", "#777777", "#B8A0C8", "#F3E9D2", "#FFFFFF", "#80FF4081")
        val accents = listOf("#FFD400", "#14868A", "#101010", "#FFFFFF")
        for (floor in shades.dropLast(1)) for (card in shades) for (text in shades) for (accent in accents) {
            val converted = CocoonPack.read(zip("theme.json" to theme(
                "background_gradient_start" to floor, "background_gradient_end" to card, "card_gradient_start" to card,
                "card_gradient_end" to text, "text_primary" to text, "text_secondary" to accent, "accent_gradient_start" to accent,
            )))
            val data = parsed(converted)
            assertTrue("$floor $card $text $accent: ${data.warnings}", ThemePart.COLORS in data.parts && data.warnings.isEmpty())
        }
    }

    @Test
    fun aWallpaperIsFoundByItsNameWhateverItsExtension() {
        val converted = CocoonPack.read(zip(
            "theme.json" to theme { put("wallpaper_main", "main.png").put("wallpaper_external", "Top Screen") },
            "wallpapers/main.jpg" to jpeg,
            "wallpapers/main copy 2.jpg" to png,
            "wallpapers/top screen.webp" to "RIFF\u0000\u0000\u0000\u0000WEBPVP8 ".toByteArray(Charsets.ISO_8859_1),
        ))
        assertEquals(jpeg.toList(), converted.files.getValue("images/main.jpg").toList())
        assertTrue("images/external.webp" in converted.files)
        assertTrue(converted.left.isEmpty())
    }

    @Test
    fun aWallpaperThatMovesOrIsTooLargeIsLeftOut() {
        val heavy = png + ByteArray(8 * 1024 * 1024)
        val converted = CocoonPack.read(zip(
            "theme.json" to theme(*dusk) { put("wallpaper_main", "main.gif").put("wallpaper_external", "external.png") },
            "wallpapers/main.gif" to gif,
            "wallpapers/external.png" to heavy,
        ))
        assertEquals(setOf("README.txt", "tokens.json"), converted.files.keys)
        assertEquals(setOf(CocoonPack.Left.WALLPAPER), converted.left)
        assertNull(parsed(converted).surfaces)
    }

    @Test
    fun soundsTakeTheSlotsTheyHaveHere() {
        val converted = CocoonPack.read(zip(
            "theme.json" to theme(),
            "sounds/navigate.ogg" to ByteArray(8), "sounds/select.wav" to ByteArray(8),
            "sounds/error.ogg" to ByteArray(8), "sounds/pop.flac" to ByteArray(8),
        ))
        assertEquals(setOf("sounds/hover.ogg", "sounds/click.wav", "README.txt", "tokens.json"), converted.files.keys)
        assertEquals(setOf(CocoonPack.Left.SOUNDS), converted.left)
        assertEquals(mapOf("hover" to "sounds/hover.ogg", "click" to "sounds/click.wav"), parsed(converted).sounds)
    }

    @Test
    fun whatIsNotACocoonPackIsLeftToTheThemeReader() {
        assertFalse(CocoonPack.holds(zip("manifest.json" to ByteArray(2), "tokens.json" to ByteArray(2), "theme.json" to theme(*dusk))))
        assertFalse(CocoonPack.holds(zip("games/saves/theme.json" to theme(*dusk))))
        assertFalse(CocoonPack.holds(zip("readme.txt" to ByteArray(2))))
        assertFalse(CocoonPack.holds(tmp.newFile().apply { writeText("not a zip") }))
    }

    @Test
    fun aPackWithNothingEmufiiShowsIsRefused() {
        assertThrows(ThemeFormatException::class.java) { CocoonPack.read(zip("theme.json" to """{"name":"Empty"}""".toByteArray())) }
        assertThrows(ThemeFormatException::class.java) { CocoonPack.read(zip("theme.json" to "[]".toByteArray())) }
    }

    @Test
    fun theManifestHoldsWhateverThePackSays() {
        val long = zip("theme.json" to ("\uFEFF" + JSONObject()
            .put("name", "n".repeat(90)).put("author", "a".repeat(90)).put("version", "v".repeat(40)).put("description", "d".repeat(700))
            .put("credits", "Someone else").put("color_scheme", JSONObject().put("background_gradient_start", "#101010"))).toByteArray(),
            "ReadMe.txt" to "Art by its painter.".toByteArray())
        val converted = CocoonPack.read(long)
        ThemeManifest.parse(converted.manifest.toJson().toString())
        val readme = String(converted.files.getValue("README.txt"))
        assertTrue(readme, "Credits: Someone else" in readme && "Art by its painter." in readme)

        fun id(name: String, author: String) = CocoonPack.read(zip("theme.json" to JSONObject()
            .put("name", name).put("author", author).put("color_scheme", JSONObject().put("background_gradient_start", "#101010")).toString().toByteArray())).manifest.id
        assertEquals(id("夜の港", "A player"), id("夜の港", "A player"))
        assertNotEquals(id("夜の港", "A player"), id("夜の港", "Another"))
        ThemeManifest.parse(JSONObject().put("format", "emufii-theme").put("id", id("夜の港", "A player"))
            .put("name", "x").put("author", "x").put("version", "1").toString())
    }
}
