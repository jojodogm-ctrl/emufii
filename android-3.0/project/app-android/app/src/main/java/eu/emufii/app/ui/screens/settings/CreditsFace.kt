package eu.emufii.app.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import eu.emufii.app.BuildConfig
import eu.emufii.app.R
import eu.emufii.app.appCatalogue
import eu.emufii.app.ui.copyToClipboard

private data class Credit(
    val name: String,
    val description: Int,
    val url: String,
    val license: String? = null,
)

private data class CreditCategory(
    val face: SettingsFace,
    val title: Int,
    val description: Int,
    val glyph: SettingGlyph,
    val entries: List<Credit>,
)

@Composable
internal fun CreditsFace(face: SettingsFace, back: () -> Unit, openUrl: (String) -> Boolean) {
    if (face == SettingsFace.Credits || (face == SettingsFace.CreditsCompanion && !BuildConfig.WIIDS_COMPANION)) {
        FaceHeader(stringResource(R.string.settings_credits), stringResource(R.string.set_sub_credits), back)
        creditCategories.forEachIndexed { index, category ->
            SettingLine(
                id = category.face.name,
                label = stringResource(category.title),
                glyph = category.glyph,
                opens = category.face,
                first = index == 0,
                body = stringResource(category.description),
                showBody = true,
            )
        }
        SettingLine(
            id = SettingsFace.CreditsNotices.name,
            label = stringResource(R.string.credits_notices),
            glyph = SettingGlyph.Scale,
            opens = SettingsFace.CreditsNotices,
            body = stringResource(R.string.credit_intro_notices),
            showBody = true,
        )
        return
    }

    val category = creditCategories.first { it.face == face }
    val context = LocalContext.current
    var failedUrl by remember(face) { mutableStateOf<String?>(null) }
    FaceHeader(stringResource(category.title), stringResource(R.string.credit_open_hint), back)
    category.entries.forEachIndexed { index, credit ->
        val offerCopy = failedUrl == credit.url
        SettingLine(
            id = "${face.name}-$index",
            label = if (offerCopy) stringResource(R.string.credit_copy_link, credit.name) else credit.name,
            glyph = category.glyph,
            value = credit.license,
            chevron = true,
            first = index == 0,
            body = if (offerCopy) stringResource(R.string.credit_link_unavailable, credit.url) else stringResource(credit.description),
            showBody = true,
            onClick = {
                if (offerCopy) {
                    copyToClipboard(context, credit.name, credit.url)
                    failedUrl = null
                } else if (!openUrl(credit.url)) {
                    failedUrl = credit.url
                }
            },
        )
    }
}

private val creditCategories = listOfNotNull(
    CreditCategory(
        SettingsFace.CreditsTeam, R.string.credits_team, R.string.credit_intro_team, SettingGlyph.Heart,
        listOf(
            Credit("Jow", R.string.credit_team_0, "https://github.com/jojodogm-ctrl"),
            Credit("ThePastPlayer", R.string.credit_team_1, "https://github.com/ThePastPlayer"),
            Credit("Brian Jr", R.string.credit_team_2, "https://github.com/BrianJr03"),
            Credit("Noobiez", R.string.credit_team_3, "https://github.com/Noobiez16"),
            Credit("22sh", R.string.credit_team_4, "https://github.com/sofianeelhor"),
        ),
    ),
    CreditCategory(
        SettingsFace.CreditsEmulators, R.string.credits_emulators, R.string.credit_intro_emulators, SettingGlyph.Gamepad,
        listOf(
            Credit("melonDS", R.string.credit_emulators_0, "https://github.com/melonDS-emu/melonDS", "GPL-3.0"),
            Credit("Dolphin", R.string.credit_emulators_1, "https://github.com/dolphin-emu/dolphin", "GPL-2.0-or-later"),
            Credit("FCEUmm", R.string.credit_emulators_2, "https://github.com/libretro/libretro-fceumm", "GPL-2.0-or-later"),
            Credit("Supafaust", R.string.credit_emulators_3, "https://github.com/libretro/supafaust", "GPL-2.0-or-later"),
            Credit("Mupen64Plus-Next", R.string.credit_emulators_4, "https://github.com/libretro/mupen64plus-libretro-nx"),
            Credit("Azahar", R.string.credit_emulators_5, "https://github.com/azahar-emu/azahar"),
            Credit("Eden", R.string.credit_emulators_6, "https://github.com/eden-emulator/mirror"),
            Credit("PPSSPP", R.string.credit_emulators_7, "https://github.com/hrydgard/ppsspp"),
            Credit("ARMSX2", R.string.credit_emulators_8, "https://github.com/ARMSX2/ARMSX2"),
            Credit("ParaLLEl PS2", R.string.credit_lrps2, "https://github.com/libretro/ps2", "GPL-3.0"),
        ),
    ),
    CreditCategory(
        SettingsFace.CreditsNetwork, R.string.credits_network, R.string.credit_intro_network, SettingGlyph.Online,
        listOf(
            Credit("WireGuard", R.string.credit_network_0, "https://github.com/WireGuard/wireguard-android", "Apache-2.0, MIT, GPL-2.0"),
            Credit("Kaeru WFC", R.string.credit_network_1, "https://kaeru.world/projects/wfc"),
            Credit("Discord Social SDK", R.string.credit_network_2, "https://docs.discord.com/developers/discord-social-sdk/overview"),
            Credit("Express", R.string.credit_express, "https://github.com/expressjs/express", "MIT"),
            Credit("node-qrcode", R.string.credit_qrcode, "https://github.com/soldair/node-qrcode", "MIT"),
        ),
    ),
    CreditCategory(
        SettingsFace.CreditsData, R.string.credits_data, R.string.credit_intro_data, SettingGlyph.Database,
        listOfNotNull(
            Credit("GameTDB", R.string.credit_data_0, "https://www.gametdb.com").takeUnless { appCatalogue.release },
            Credit("titledb", R.string.credit_data_titledb, "https://github.com/blawar/titledb", "MIT"),
            Credit("PCSX2", R.string.credit_data_gameindex, "https://github.com/PCSX2/pcsx2", "GPL-3.0-or-later"),
            if (appCatalogue.release) Credit("Wikipedia", R.string.release_online_ps2, "https://en.wikipedia.org/wiki/Special:PermanentLink/1376139519", "CC BY-SA 4.0")
            else Credit("Wikipedia", R.string.credit_data_wikipedia, "https://www.wikipedia.org", "CC BY-SA 4.0"),
            Credit("Wikidata", if (appCatalogue.release) R.string.release_wikidata else R.string.credit_data_wikidata, "https://www.wikidata.org", "CC0 1.0"),
            Credit("Dolphin", R.string.release_disc_ids, "https://github.com/dolphin-emu/dolphin", "GPL-2.0-or-later").takeIf { appCatalogue.release },
            Credit("No-Intro", R.string.release_handheld_ids, "https://datomatic.no-intro.org/terms.html").takeIf { appCatalogue.release },
            Credit("SteamGridDB", R.string.credit_data_1, "https://www.steamgriddb.com"),
            Credit("LaunchBox Games Database", R.string.credit_data_2, "https://gamesdb.launchbox-app.com").takeUnless { appCatalogue.release },
            Credit("iiDB", R.string.credit_data_iidb, "https://iidb.iisu.network/"),
            Credit("RetroAchievements", R.string.credit_data_3, "https://github.com/RetroAchievements/RAWeb"),
            Credit("libretro-database", R.string.credit_data_4, "https://github.com/libretro/libretro-database", "CC BY-SA 4.0"),
        ),
    ),
    CreditCategory(
        SettingsFace.CreditsCases, R.string.credits_cases, R.string.credit_intro_cases, SettingGlyph.Image,
        listOf(
            Credit("Three.js", R.string.credit_cases_0, "https://github.com/mrdoob/three.js", "MIT"),
            Credit("Grab3D", R.string.credit_cases_1, "https://grab3d.com/models/electronics/cd/", "CC0 1.0"),
            Credit("satchii_", R.string.credit_cases_2, "https://sketchfab.com/stachiii_", "CC BY 4.0"),
            Credit("Multicherry", R.string.credit_cases_3, "https://commons.wikimedia.org/wiki/User:Multicherry", "CC BY-SA 4.0"),
            Credit("Cutlass Digital", R.string.credit_cases_4, "https://sketchfab.com/3d-models/psp-umd-c7948faaa2f14d65a0c701cebbf93729", "CC BY 4.0"),
            Credit("HippoStance", R.string.credit_cases_5, "https://sketchfab.com/3d-models/nes-cartridge-e3c8de99be1740ae8fa551aa9b2596d2", "CC BY 4.0"),
            Credit("jmsaltzman", R.string.credit_cases_6, "https://gamepayne.com/3D-Prints/", "CC0"),
            Credit("PDF.js", R.string.credit_pdfjs, "https://github.com/mozilla/pdf.js", "Apache-2.0"),
        ),
    ),
    if (BuildConfig.WIIDS_COMPANION) CreditCategory(
        SettingsFace.CreditsCompanion, R.string.credits_companion, R.string.credit_intro_companion, SettingGlyph.Console,
        listOf(
            Credit("WiiDS", R.string.credit_companion_0, "https://github.com/Maddex712/WiiDS", "GPL-3.0"),
            Credit("DriftDroid", R.string.credit_companion_1, "https://github.com/dorPXP"),
            Credit("WiiCompiled", R.string.credit_companion_2, "https://github.com/patchzyy"),
            Credit("WitherBlitz", R.string.credit_companion_3, "https://github.com/WitherBlitz"),
            Credit("gclib", R.string.credit_companion_4, "https://github.com/LagoLunatic/gclib", "MIT"),
            Credit("noclip.website", R.string.credit_companion_5, "https://github.com/magcius/noclip.website", "MIT"),
            Credit("Pillow", R.string.credit_companion_6, "https://github.com/python-pillow/Pillow", "HPND"),
            Credit("Petari", R.string.credit_companion_7, "https://github.com/SMGCommunity/Petari"),
            Credit("Super Mario Sunshine decompilation", R.string.credit_companion_8, "https://github.com/doldecomp/sms", "CC0 1.0"),
            Credit("Brawl decompilation", R.string.credit_companion_9, "https://github.com/doldecomp/brawl"),
        ),
    ) else null,
    CreditCategory(
        SettingsFace.CreditsType, R.string.credits_type, R.string.credit_intro_type, SettingGlyph.Text,
        listOf(
            Credit("Figtree", R.string.credit_type_0, "https://github.com/erikdkennedy/figtree", "OFL-1.1"),
        ),
    ),
    CreditCategory(
        SettingsFace.CreditsLibraries, R.string.credits_libraries, R.string.credit_intro_libraries, SettingGlyph.Scale,
        listOf(
            Credit("AndroidX & Jetpack Compose", R.string.credit_libraries_0, "https://github.com/androidx/androidx", "Apache-2.0"),
            Credit("Kotlin", R.string.credit_libraries_1, "https://github.com/JetBrains/kotlin", "Apache-2.0"),
            Credit("Coil", R.string.credit_libraries_2, "https://github.com/coil-kt/coil", "Apache-2.0"),
            Credit("OkHttp", R.string.credit_libraries_3, "https://github.com/square/okhttp", "Apache-2.0"),
            Credit("Haze", R.string.credit_libraries_4, "https://github.com/chrisbanes/haze", "Apache-2.0"),
            Credit("Backdrop", R.string.credit_libraries_5, "https://github.com/Kyant0/AndroidLiquidGlass", "Apache-2.0"),
            Credit("Filament", R.string.credit_libraries_6, "https://github.com/google/filament", "Apache-2.0"),
            Credit("Media3", R.string.credit_libraries_7, "https://github.com/androidx/media", "Apache-2.0"),
            Credit("RE2/J", R.string.credit_libraries_8, "https://github.com/google/re2j", "BSD-3-Clause"),
            Credit("Aircompressor", R.string.credit_libraries_9, "https://github.com/airlift/aircompressor", "Apache-2.0"),
            Credit("XZ for Java", R.string.credit_libraries_10, "https://github.com/tukaani-project/xz-java", "0BSD"),
            Credit("Apache Commons Compress", R.string.credit_commons_compress, "https://commons.apache.org/proper/commons-compress/", "Apache-2.0"),
            Credit("Mesa Turnip", R.string.credit_libraries_11, "https://gitlab.freedesktop.org/mesa/mesa/-/tree/e9a83d530cce5505c605d906477753021ef4a368/src/freedreno/vulkan"),
            Credit("libadrenotools", R.string.credit_libraries_12, "https://github.com/bylaws/libadrenotools", "BSD-2-Clause"),
            Credit("liblinkernsbypass", R.string.credit_libraries_13, "https://github.com/bylaws/liblinkernsbypass", "BSD-2-Clause"),
            Credit("Electron", R.string.credit_electron, "https://github.com/electron/electron", "MIT"),
            Credit("sax", R.string.credit_sax, "https://github.com/isaacs/sax-js", "BlueOak-1.0.0"),
            Credit("ws", R.string.credit_ws, "https://github.com/websockets/ws", "MIT"),
            Credit("yauzl", R.string.credit_yauzl, "https://github.com/thejoshwolfe/yauzl", "MIT"),
            Credit("MoltenVK", R.string.credit_moltenvk, "https://github.com/KhronosGroup/MoltenVK", "Apache-2.0"),
            Credit("NSOGCKit", R.string.credit_nsogc, "https://github.com/pookee/nso-gamecube-ios", "MIT"),
            Credit("Accompanist", R.string.credit_accompanist, "https://github.com/google/accompanist", "Apache-2.0"),
            Credit("Guava", R.string.credit_guava, "https://github.com/google/guava", "Apache-2.0"),
            Credit("Okio", R.string.credit_okio, "https://github.com/square/okio", "Apache-2.0"),
            Credit("Shapes", R.string.credit_shapes, "https://github.com/Kyant0/Shapes", "Apache-2.0"),
            Credit("Compose Multiplatform", R.string.credit_compose_multiplatform, "https://github.com/JetBrains/compose-multiplatform", "Apache-2.0"),
            Credit("kotlinx.coroutines", R.string.credit_coroutines, "https://github.com/Kotlin/kotlinx.coroutines", "Apache-2.0"),
            Credit("kotlinx.serialization", R.string.credit_serialization, "https://github.com/Kotlin/kotlinx.serialization", "Apache-2.0"),
            Credit("JetBrains Annotations", R.string.credit_jetbrains_annotations, "https://github.com/JetBrains/java-annotations", "Apache-2.0"),
            Credit("JSpecify", R.string.credit_jspecify, "https://github.com/jspecify/jspecify", "Apache-2.0"),
        ),
    ),
)
