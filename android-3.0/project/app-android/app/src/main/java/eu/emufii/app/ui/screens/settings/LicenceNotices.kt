package eu.emufii.app.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.BuildConfig
import eu.emufii.app.R
import eu.emufii.app.ui.components.GhostButton
import eu.emufii.app.ui.components.PadDialog
import eu.emufii.app.ui.components.scrollFade
import eu.emufii.app.ui.copyToClipboard
import eu.emufii.app.ui.nav.NavBumpers
import eu.emufii.app.ui.screens.library.PopupFooter
import eu.emufii.app.update.PUBLIC_RELEASE_FILES
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class LicenceNotice(val name: String, val licence: String, val asset: String)

internal const val SOURCE_OFFER_ASSET = "licenses/SOURCE-OFFER.txt"
internal const val SOURCE_OFFER_CONTACT = "contact@emufii.com"

internal val emufiiLicence = LicenceNotice("Emufii", "AGPL-3.0", "licenses/Emufii-AGPL-3.0.txt")

internal val licenceNotices = listOf(
    emufiiLicence,
    LicenceNotice("Android · JVM", "Apache-2.0, MPL-2.0, 0BSD", "licenses/Android-JVM-NOTICES.txt"),
    LicenceNotice("melonDS, melonDS Android", "GPL-3.0-or-later, GPL-3.0", "licenses/melonDS-NOTICES.txt"),
    LicenceNotice("FreeBIOS", "BSD-2-Clause", "licenses/FreeBIOS-BSD.txt"),
    LicenceNotice("Teakra", "MIT", "licenses/Teakra-MIT.txt"),
    LicenceNotice("FatFs", "FatFs", "licenses/FatFs.txt"),
    LicenceNotice("libslirp", "BSD-3-Clause, MIT", "licenses/libslirp-BSD-3-Clause.txt"),
    LicenceNotice("Dolphin", "GPL-2.0-or-later", "licenses/Dolphin-NOTICES.txt"),
    LicenceNotice("Droid Sans · GameCube", "Apache-2.0", "dolphin-sys/GC/font-licenses.txt"),
    LicenceNotice("Bitstream Vera Mono", "Bitstream Vera", "dolphin-sys/Resources/OSD_Font_VeraMono_Copyright.txt"),
    LicenceNotice("Mupen64Plus-Next", "GPL-2.0, GPL-2.0-or-later, BSD, MIT, CC0, zlib, Info-ZIP", "licenses/Mupen64Plus-NOTICES.txt"),
    LicenceNotice("paraLLEl-RSP, GNU lightning", "MIT, BSD-3-Clause, LGPL-3.0-or-later", "licenses/N64-jingle-RSP.txt"),
    LicenceNotice("FCEUmm", "GPL-2.0-or-later, LGPL-2.1-or-later, BSD-3-Clause", "licenses/FCEUmm-NOTICES.txt"),
    LicenceNotice("Supafaust", "GPL-2.0-or-later", "licenses/Supafaust-NOTICES.txt"),
    LicenceNotice("SameBoy, libretro", "MIT", "licenses/SameBoy-NOTICES.txt"),
    LicenceNotice("mGBA, mGBAX wireless adapter", "MPL-2.0, LGPL-2.1-or-later, BSD-3-Clause", "licenses/mGBA-NOTICES.txt"),
    LicenceNotice("BlastEm, libchdr, libretro", "GPL-3.0-or-later, BSD, MIT", "licenses/BlastEm-NOTICES.txt"),
    LicenceNotice("WireGuard", "Apache-2.0, MIT, BSD-3-Clause, GPL-2.0, LGPL-2.1-or-later", "licenses/WireGuard-NOTICES.txt"),
    LicenceNotice("Mesa Turnip, libadrenotools", "MIT, BSD, Apache-2.0, SGI-B-2.0", "licenses/N64-Vulkan.txt"),
    LicenceNotice("Mesa", "Apache-2.0", "licenses/mesa/Apache-2.0"),
    LicenceNotice("Mesa", "BSL-1.0", "licenses/mesa/BSL-1.0"),
    LicenceNotice("Mesa", "MIT", "licenses/mesa/MIT"),
    LicenceNotice("Mesa", "SGI-B-2.0", "licenses/mesa/SGI-B-2.0"),
    LicenceNotice("Filament, AndroidX Graphics Path", "Apache-2.0, BSD, MIT", "licenses/Filament-NOTICES.txt"),
    LicenceNotice("PPSSPP ATRAC3", "LGPL-2.1-or-later", "licenses/PSP-ATRAC-LGPL-2.1.txt"),
    LicenceNotice("Game music", "ISC, BSD, MIT, 0BSD, CC0", "licenses/GameMusic-NOTICES.txt"),
    LicenceNotice("vgmstream", "ISC", "licenses/vgmstream-ISC.txt"),
    LicenceNotice("libchdr", "BSD-3-Clause", "licenses/libchdr-BSD.txt"),
    LicenceNotice("Zstandard", "BSD-3-Clause", "licenses/zstd-BSD.txt"),
    LicenceNotice("LLVM libc++", "Apache-2.0 WITH LLVM-exception", "licenses/LLVM-libcxx-NOTICES.txt"),
    LicenceNotice("RE2/J", "BSD-3-Clause", "licenses/RE2J-BSD.txt"),
    LicenceNotice("Apache Commons", "Apache-2.0", "licenses/Apache-Commons-NOTICES.txt"),
    LicenceNotice("BlastEm, Mupen64Plus", "GPL-3.0-or-later", "licenses/GPL-3.0.txt"),
    LicenceNotice("Game data", "CC BY-SA, CC0, MIT, GPL", "licenses/GameData-NOTICES.txt"),
    LicenceNotice("Figtree", "OFL-1.1", "FIGTREE-OFL.txt"),
    LicenceNotice("3D models, audio and viewer", "AGPL-3.0, CC0, CC BY, CC BY-SA, MIT, BSD, BSL-1.0", "physical-media/LICENSES.txt"),
    LicenceNotice("Three.js", "MIT", "physical-media/THREE-LICENSE.txt"),
    LicenceNotice("PDF.js", "Apache-2.0", "physical-media/PDFJS-LICENSE.txt"),
    LicenceNotice("PDF.js · core-js, Brotli, webpack", "MIT", "physical-media/PDFJS-NOTICES.txt"),
    LicenceNotice("Adobe CMaps", "BSD-3-Clause", "physical-media/cmaps/LICENSE"),
    LicenceNotice("Foxit · PDFium", "BSD-3-Clause", "physical-media/standard_fonts/LICENSE_FOXIT"),
    LicenceNotice("Liberation Sans", "OFL-1.1", "physical-media/standard_fonts/LICENSE_LIBERATION"),
    LicenceNotice("JBIG2 · PDFium", "BSD-3-Clause, Apache-2.0", "physical-media/wasm/LICENSE_JBIG2"),
    LicenceNotice("OpenJPEG", "BSD-2-Clause", "physical-media/wasm/LICENSE_OPENJPEG"),
    LicenceNotice("qcms", "MIT", "physical-media/wasm/LICENSE_QCMS"),
    LicenceNotice("PDF.js · JBIG2", "Apache-2.0", "physical-media/wasm/LICENSE_PDFJS_JBIG2"),
    LicenceNotice("PDF.js · OpenJPEG", "BSD-2-Clause", "physical-media/wasm/LICENSE_PDFJS_OPENJPEG"),
    LicenceNotice("PDF.js · qcms", "MIT", "physical-media/wasm/LICENSE_PDFJS_QCMS"),
    LicenceNotice("GNU GPL", "2.0", "licenses/GPL-2.0.txt"),
    LicenceNotice("GNU GPL", "3.0", "licenses/melonDS-GPL-3.0.txt"),
    LicenceNotice("GNU LGPL", "2.1", "licenses/LGPL-2.1.txt"),
    LicenceNotice("Apache License", "2.0", "licenses/Apache-2.0.txt"),
) + if (eu.emufii.app.BuildConfig.WIIDS_COMPANION) listOf(
    LicenceNotice("WiiDS artwork", "Notices", "licenses/WiiDS-art-NOTICES.md"),
    LicenceNotice("WiiDS Brawl", "Notices", "licenses/Brawl-WiiDS-NOTICES.md"),
    LicenceNotice("WiiDS Galaxy", "Notices", "licenses/Galaxy-WiiDS-NOTICES.md"),
    LicenceNotice("Super Mario Sunshine decompilation", "CC0-1.0", "licenses/Sunshine-CC0.txt"),
    LicenceNotice("gclib", "MIT", "licenses/gclib-MIT.txt"),
    LicenceNotice("noclip.website", "MIT", "licenses/noclip-MIT.txt"),
    LicenceNotice("Pillow", "HPND", "licenses/Pillow-HPND.txt"),
) else emptyList()

internal class SourceDownloads(val android: String, val services: String)

internal fun sourceDownloads(
    publicSources: Boolean,
    applicationId: String,
    buildType: String,
    versionName: String,
    versionCode: Int,
    coordinator: String,
): SourceDownloads? {
    val origin = coordinator.trimEnd('/')
    if (!publicSources || buildType != "release" || applicationId != "eu.emufii.app" || origin != "https://coord.emufii.xyz") return null
    if (versionCode !in 1..2_100_000_000 || !versionName.matches(Regex("""[0-9]+\.[0-9]+\.[0-9]+"""))) return null
    val release = "$PUBLIC_RELEASE_FILES/v$versionName"
    return SourceDownloads("$release/Emufii-$versionName-$versionCode-sources.zip", "$origin/source")
}

@Composable
internal fun SourceDownloadLines(openUrl: (String) -> Boolean) {
    val downloads = remember {
        sourceDownloads(
            BuildConfig.PUBLIC_SOURCES, BuildConfig.APPLICATION_ID, BuildConfig.BUILD_TYPE,
            BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, BuildConfig.COORDINATOR_BASE_URL,
        )
    } ?: return
    SourceDownloadLine("sources-android", stringResource(R.string.source_android), downloads.android, openUrl)
    SourceDownloadLine("sources-services", stringResource(R.string.source_services), downloads.services, openUrl)
}

@Composable
private fun SourceDownloadLine(id: String, title: String, url: String, openUrl: (String) -> Boolean) {
    val context = LocalContext.current
    var offerCopy by remember(url) { mutableStateOf(false) }
    SettingLine(
        id = id,
        label = if (offerCopy) stringResource(R.string.credit_copy_link, title) else title,
        glyph = SettingGlyph.Download,
        chevron = true,
        body = if (offerCopy) stringResource(R.string.credit_link_unavailable, url) else null,
        showBody = offerCopy,
        onClick = {
            if (offerCopy) {
                copyToClipboard(context, title, url)
                offerCopy = false
            } else if (!openUrl(url)) {
                offerCopy = true
            }
        },
    )
}

@Composable
internal fun LicenceNoticesFace(back: () -> Unit, openUrl: (String) -> Boolean, show: (LicenceNotice) -> Unit) {
    val offer = stringResource(R.string.source_offer_title)
    FaceHeader(stringResource(R.string.credits_notices), stringResource(R.string.credit_intro_notices), back)
    PlateNote(stringResource(R.string.source_offer_body))
    SettingLine(
        id = SOURCE_OFFER_ASSET,
        label = offer,
        glyph = SettingGlyph.Scale,
        chevron = true,
        first = true,
        onClick = { show(LicenceNotice(offer, "", SOURCE_OFFER_ASSET)) },
    )
    SourceDownloadLines(openUrl)
    Rule()
    licenceNotices.forEach { notice ->
        SettingLine(
            id = notice.asset,
            label = notice.name,
            glyph = SettingGlyph.Scale,
            value = notice.licence,
            body = if (notice === emufiiLicence) stringResource(R.string.about_redistribution) else null,
            showBody = notice === emufiiLicence,
            chevron = true,
            onClick = { show(notice) },
        )
    }
}

@Composable
internal fun LicenceNoticeView(notice: LicenceNotice, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val blocks by produceState<List<String>?>(null, notice.asset) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.assets.open(notice.asset).bufferedReader().use { noticeBlocks(it.readText()) } }.getOrDefault(emptyList())
        }
    }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val page = with(LocalDensity.current) { NOTICE_PAGE.toPx() }
    PadDialog(
        title = notice.name,
        onDismiss = onDismiss,
        maxWidth = NOTICE_WIDTH,
        actions = { GhostButton(label = stringResource(R.string.crash_logs_detail_close), onClick = onDismiss) },
    ) {
        NavBumpers { step -> scope.launch { list.animateScrollBy(step * page) } }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (blocks?.isEmpty() == true) PlateNote(stringResource(R.string.notice_unavailable), warn = true)
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(vertical = 10.dp),
                modifier = Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .heightIn(max = NOTICE_HEIGHT)
                    .background(Color.Black.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
                    .scrollFade(list)
                    .padding(horizontal = 12.dp),
            ) {
                items(blocks ?: emptyList()) { block ->
                    Text(
                        block,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
            PopupFooter("LB RB" to stringResource(R.string.notice_hint_scroll))
        }
    }
}

/** Blocks of lines for a lazy list: Dolphin's notice is 120 KB, too long to lay out as one text. */
internal fun noticeBlocks(text: String): List<String> =
    text.replace("\r\n", "\n").trimEnd().split('\n').chunked(NOTICE_BLOCK_LINES) { it.joinToString("\n") }

private const val NOTICE_BLOCK_LINES = 40
// 80 columns of 11 sp monospace: the width licence texts are wrapped at.
private val NOTICE_WIDTH = 640.dp
private val NOTICE_HEIGHT = 300.dp
private val NOTICE_PAGE = 240.dp
