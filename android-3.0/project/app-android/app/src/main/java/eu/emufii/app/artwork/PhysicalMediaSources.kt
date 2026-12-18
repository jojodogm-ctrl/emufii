package eu.emufii.app.artwork

import eu.emufii.app.library.Console
import java.net.URLEncoder

internal fun libretroCoverUrl(console: Console, filename: String): String {
    val system = when (console) {
        Console.THREE_DS -> "Nintendo - Nintendo 3DS"
        Console.DS -> "Nintendo - Nintendo DS"
        Console.PS2 -> "Sony - PlayStation 2"
        Console.PSP -> "Sony - PlayStation Portable"
        Console.GAMECUBE -> "Nintendo - GameCube"
        Console.WII -> "Nintendo - Wii"
        Console.SWITCH -> "Nintendo - Nintendo Switch"
        Console.NES -> "Nintendo - Nintendo Entertainment System"
        Console.SNES -> "Nintendo - Super Nintendo Entertainment System"
        Console.N64 -> "Nintendo - Nintendo 64"
        Console.GB -> "Nintendo - Game Boy"
        Console.GBC -> "Nintendo - Game Boy Color"
        Console.GBA -> "Nintendo - Game Boy Advance"
        Console.PS1 -> "Sony - PlayStation"
        Console.MASTER_SYSTEM -> "Sega - Master System - Mark III"
        Console.MEGA_DRIVE -> "Sega - Mega Drive - Genesis"
        Console.GAME_GEAR -> "Sega - Game Gear"
        Console.SATURN -> "Sega - Saturn"
        Console.DREAMCAST -> "Sega - Dreamcast"
        Console.NEO_GEO -> "SNK - Neo Geo"
        Console.FDS -> "Nintendo - Family Computer Disk System"
        Console.WII_U -> "Nintendo - Wii U"
        Console.PS3 -> "Sony - PlayStation 3"
        Console.SEGA_CD -> "Sega - Mega-CD - Sega CD"
        Console.SEGA_32X -> "Sega - 32X"
        Console.NGP -> "SNK - Neo Geo Pocket"
        Console.NGPC -> "SNK - Neo Geo Pocket Color"
        Console.NEO_GEO_CD -> "SNK - Neo Geo CD"
        Console.ARCADE -> "MAME"
        Console.NAOMI -> "Sega - Naomi"
        Console.ATOMISWAVE -> "Atomiswave"
        Console.XBOX -> "Microsoft - Xbox"
        Console.XBOX_360 -> "Microsoft - Xbox 360"
        Console.PS_VITA -> "Sony - PlayStation Vita"
        Console.DOS -> "DOS"
        Console.SCUMMVM -> "ScummVM"
        Console.WINDOWS -> "Microsoft - Windows"
    }
    val extension = filename.substringAfterLast('.', "").lowercase()
    val stem = if (extension in console.extensions || extension in console.folderExtensions || extension in setOf("iso", "chd", "zip", "7z")) filename.substringBeforeLast('.') else filename
    val name = stem
        .map { if (it in "&*/:`<>?\\|") '_' else it }.joinToString("")
    fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    return "https://thumbnails.libretro.com/${encode(system)}/Named_Boxarts/${encode(name)}.png"
}
