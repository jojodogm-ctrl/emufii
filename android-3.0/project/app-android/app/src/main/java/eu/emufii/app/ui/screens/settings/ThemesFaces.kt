package eu.emufii.app.ui.screens.settings

import android.app.Activity
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.theme.CocoonPack
import eu.emufii.app.theme.ThemePart
import eu.emufii.app.theme.ThemeStore
import eu.emufii.app.ui.screens.library.CardCycle
import eu.emufii.app.ui.rememberAnimationsEnabled
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal val CocoonPack.Left.labelRes: Int
    get() = when (this) {
        CocoonPack.Left.MUSIC -> R.string.themes_cocoon_music
        CocoonPack.Left.FOLDER_ICONS -> R.string.themes_cocoon_icons
        CocoonPack.Left.WALLPAPER -> R.string.themes_cocoon_wallpaper
        CocoonPack.Left.SOUNDS -> R.string.themes_cocoon_sounds
    }

internal val ThemePart.labelRes: Int
    get() = when (this) {
        ThemePart.COLORS -> R.string.themes_part_colors
        ThemePart.BACKDROP -> R.string.themes_part_backdrop
        ThemePart.SOUNDS -> R.string.themes_part_sounds
        ThemePart.FONTS -> R.string.themes_part_fonts
        ThemePart.MATERIAL -> R.string.themes_part_material
        ThemePart.SURFACES -> R.string.themes_part_surfaces
        ThemePart.LAYOUT -> R.string.themes_part_layout
    }

private val ThemePart.glyph: SettingGlyph
    get() = when (this) {
        ThemePart.COLORS -> SettingGlyph.Brush
        ThemePart.BACKDROP -> SettingGlyph.Image
        ThemePart.SOUNDS -> SettingGlyph.Sound
        ThemePart.FONTS -> SettingGlyph.Text
        ThemePart.MATERIAL -> SettingGlyph.Shade
        ThemePart.SURFACES -> SettingGlyph.Image
        ThemePart.LAYOUT -> SettingGlyph.Grid
    }

/** What the Appearance line shows: Emufii, one theme's name, or a mix. */
@Composable
internal fun themeMixName(): String {
    val installed by ThemeStore.installed.collectAsStateWithLifecycle()
    val mix by ThemeStore.mix.collectAsStateWithLifecycle()
    val ids = mix.values.toSet()
    return when {
        ids.isEmpty() -> stringResource(R.string.themes_default_name)
        ids.size == 1 -> installed.firstOrNull { it.id == ids.first() }?.name ?: stringResource(R.string.themes_mixed)
        else -> stringResource(R.string.themes_mixed)
    }
}

@Composable
private fun ThemePreview(file: File?) {
    file ?: return
    val key = "${file.path}:${file.lastModified()}"
    val image by produceState(previewCache.get(key), key) {
        if (value != null) return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= PREVIEW_WIDTH) sample *= 2
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = android.graphics.Bitmap.Config.HARDWARE
                }
                BitmapFactory.decodeFile(file.absolutePath, opts)?.asImageBitmap()
            }.getOrNull()
        }?.also { previewCache.put(key, it) }
    }
    image?.let {
        Image(it, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.widthIn(max = 400.dp).fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)))
    }
}

private const val PREVIEW_WIDTH = 640
private val previewCache = android.util.LruCache<String, ImageBitmap>(8)

@Composable
internal fun ThemesFace(host: SettingsHost, back: () -> Unit) {
    val activity = host.context as? Activity
    val moving = rememberAnimationsEnabled()
    val installed by ThemeStore.installed.collectAsStateWithLifecycle()
    val mix by ThemeStore.mix.collectAsStateWithLifecycle()
    val defaultName = stringResource(R.string.themes_default_name)
    val inUse = stringResource(R.string.themes_in_use)
    val inPart = stringResource(R.string.themes_in_part)
    FaceHeader(stringResource(R.string.themes_title), stringResource(R.string.themes_sub), back)
    SettingLine(
        id = "shop",
        label = stringResource(R.string.shop_title),
        glyph = SettingGlyph.Download,
        first = true,
        chevron = true,
        body = stringResource(R.string.shop_line_body),
        onClick = {
            ThemeShopNav.fromSettings = true
            ThemeShopNav.requested = true
        },
    )
    SettingLine(
        id = "theme-${ThemeStore.DEFAULT_ID}",
        label = defaultName,
        glyph = SettingGlyph.Theme,
        chevron = true,
        sub = stringResource(R.string.themes_default_sub),
        value = if (mix.isEmpty()) inUse else null,
        body = stringResource(R.string.themes_default_body),
        onClick = {
            host.themeShown = ThemeStore.DEFAULT_ID
            host.nav.open(SettingsFace.ThemeDetail, "theme-${ThemeStore.DEFAULT_ID}")
        },
    )
    for (t in installed) {
        val used = mix.values.count { it == t.id }
        SettingLine(
            id = "theme-${t.id}",
            label = t.name,
            glyph = SettingGlyph.Brush,
            chevron = true,
            sub = "${t.author} · ${t.version}",
            value = when {
                used == 0 -> null
                used >= t.parts.size -> inUse
                else -> inPart
            },
            body = t.description.ifEmpty { null },
            preview = t.preview?.let { file -> { ThemePreview(file) } },
            onClick = {
                host.themeShown = t.id
                host.nav.open(SettingsFace.ThemeDetail, "theme-${t.id}")
            },
        )
    }
    SettingLine(
        id = "game-assets", label = stringResource(R.string.asset_workshop), glyph = SettingGlyph.Image,
        opens = SettingsFace.AssetGames,
    )
    Caption(stringResource(R.string.themes_group_mix))
    val partBody = stringResource(R.string.themes_part_body)
    for (part in ThemePart.entries) {
        val sources = listOf(ThemeStore.DEFAULT_ID to defaultName) + installed.filter { part in it.parts }.map { it.id to it.name }
        val names = sources.map { it.second }
        val at = sources.indexOfFirst { it.first == (mix[part] ?: ThemeStore.DEFAULT_ID) }.coerceAtLeast(0)
        SettingLine(
            id = "part-${part.key}",
            label = stringResource(part.labelRes),
            glyph = part.glyph,
            blocked = sources.size < 2,
            cycle = CardCycle(names[at], at, sources.size, names) { step ->
                val next = sources[(at + step).mod(sources.size)].first
                if (activity != null) ThemeStore.setPart(activity, moving, part, next)
            },
            options = names,
            body = partBody,
        )
    }
    SettingLine(
        id = "reset",
        label = stringResource(R.string.themes_reset),
        glyph = SettingGlyph.Refresh,
        blocked = mix.isEmpty(),
        body = stringResource(R.string.themes_default_body),
        onClick = { if (activity != null) ThemeStore.reset(activity, moving) },
    )
    Caption(stringResource(R.string.themes_group_files))
    SettingLine(
        id = "import",
        label = stringResource(R.string.themes_import),
        glyph = SettingGlyph.Download,
        body = stringResource(R.string.themes_import_body),
        onClick = host.importTheme,
    )
    SettingLine(
        id = "export",
        label = stringResource(R.string.themes_export),
        glyph = SettingGlyph.Folder,
        body = stringResource(R.string.themes_export_body),
        onClick = host.exportTemplate,
    )
}

@Composable
internal fun ThemeDetailFace(host: SettingsHost, back: () -> Unit) {
    val activity = host.context as? Activity
    val moving = rememberAnimationsEnabled()
    val installed by ThemeStore.installed.collectAsStateWithLifecycle()
    val id = host.themeShown ?: ThemeStore.DEFAULT_ID
    val t = installed.firstOrNull { it.id == id }
    if (t == null) {
        val body = stringResource(R.string.themes_default_body)
        FaceHeader(stringResource(R.string.themes_default_name), stringResource(R.string.themes_default_sub), back)
        PlateNote(body)
        SettingLine(
            id = "apply",
            label = stringResource(R.string.themes_apply),
            glyph = SettingGlyph.Check,
            first = true,
            body = body,
            onClick = {
                if (activity != null) ThemeStore.reset(activity, moving)
                host.back()
            },
        )
        return
    }
    val included = ThemePart.entries.filter { it in t.parts }.map { stringResource(it.labelRes).lowercase() }
    val missing = ThemePart.entries.filter { it !in t.parts }.map { stringResource(it.labelRes).lowercase() }
    val summary = buildList {
        if (t.description.isNotEmpty()) add(t.description)
        if (included.isNotEmpty()) add(stringResource(R.string.themes_includes, included.joinToString(", ")))
        if (missing.isNotEmpty()) add(stringResource(R.string.themes_from_emufii, missing.joinToString(", ")))
        if (t.imported) add(stringResource(R.string.themes_imported_note))
    }.joinToString("\n")
    FaceHeader(t.name, "${t.author} · ${t.version}", back)
    PlateNote(summary)
    if (t.warnings.isNotEmpty()) {
        PlateNote(stringResource(R.string.themes_warnings, t.warnings.take(3).joinToString("; ")), warn = true)
    }
    val preview: (@Composable () -> Unit)? = t.preview?.let { file -> { ThemePreview(file) } }
    SettingLine(
        id = "apply",
        label = stringResource(R.string.themes_apply),
        glyph = SettingGlyph.Check,
        first = true,
        body = stringResource(R.string.themes_apply_body),
        preview = preview,
        onClick = {
            if (activity != null) ThemeStore.applyAll(activity, moving, t.id)
            host.back()
        },
    )
    // A theme that came from the store is its author's to publish, whether it was installed there or brought back as a file.
    val submissions by eu.emufii.app.theme.ThemeShop.mine.collectAsStateWithLifecycle()
    val linked by host.discord.linked.collectAsStateWithLifecycle()
    val author = host.profile.id.takeIf { linked != null }
    val mine = submissions?.takeIf { it.owner == author }?.themes.orEmpty()
    androidx.compose.runtime.LaunchedEffect(t.id, author) {
        if (author != null && t.storeSha == null) eu.emufii.app.theme.ThemeShop.refreshMine(host.context)
    }
    val shelf by eu.emufii.app.theme.ThemeShop.shelf.collectAsStateWithLifecycle()
    val listed = (shelf as? eu.emufii.app.theme.ThemeShop.Shelf.Ready)?.items?.any { it.id == t.id } == true
    if (t.storeSha == null && !t.imported && (!listed || mine.any { it.id == t.id })) {
        val sending by eu.emufii.app.theme.ThemeShop.sending.collectAsStateWithLifecycle()
        val sent = mine.firstOrNull { it.id == t.id }
        val added = t.previews.count { it.name.startsWith("shot-") }
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        SettingLine(
            id = "images",
            label = stringResource(R.string.themes_images),
            glyph = SettingGlyph.Image,
            value = stringResource(R.string.themes_images_count, t.previews.size, ThemeStore.PREVIEWS_MAX),
            blocked = t.previews.size >= ThemeStore.PREVIEWS_MAX,
            body = stringResource(R.string.themes_images_body, ThemeStore.PREVIEWS_MAX),
            preview = preview,
            onClick = host.addThemeImages,
        )
        if (added > 0) SettingLine(
            id = "images-clear",
            label = stringResource(R.string.themes_images_clear),
            glyph = SettingGlyph.Trash,
            body = stringResource(R.string.themes_images_body, ThemeStore.PREVIEWS_MAX),
            onClick = { scope.launch { ThemeStore.clearAddedPreviews(host.context, t.id) } },
        )
        SettingLine(
            id = "publish",
            label = stringResource(if (sent == null || sent.status == "refused") R.string.themes_publish else R.string.themes_publish_again),
            glyph = SettingGlyph.Download,
            blocked = sending != null,
            sub = when {
                sending == t.id -> stringResource(R.string.themes_publish_sending)
                sent == null -> null
                sent.status == "pending" -> stringResource(R.string.themes_publish_pending, sent.version)
                sent.status == "approved" -> stringResource(R.string.themes_publish_live, sent.version, sent.likes, sent.installs)
                sent.status == "refused" -> stringResource(R.string.themes_publish_refused, sent.reason ?: stringResource(R.string.themes_publish_no_reason))
                else -> stringResource(R.string.themes_publish_hidden)
            },
            body = stringResource(if (linked == null) R.string.themes_publish_account else R.string.themes_publish_body),
            onClick = { if (linked == null) host.discordSignIn() else host.nav.open(SettingsFace.ThemePublish, "publish") },
            chevron = false,
        )
    }
    SettingLine(
        id = "delete",
        label = stringResource(R.string.themes_delete),
        glyph = SettingGlyph.Trash,
        tone = RowTone.DANGER,
        opens = SettingsFace.ThemeDelete,
        chevron = false,
    )
}

@Composable
internal fun ThemePublishFace(host: SettingsHost, back: () -> Unit) {
    val installed by ThemeStore.installed.collectAsStateWithLifecycle()
    val t = installed.firstOrNull { it.id == host.themeShown }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val done = stringResource(R.string.themes_publish_done, t?.name.orEmpty())
    val account = stringResource(R.string.themes_publish_account)
    val large = stringResource(R.string.themes_publish_large)
    val failed = stringResource(R.string.themes_publish_failed)
    val refused = stringResource(R.string.themes_refused)
    ConfirmFace(
        title = stringResource(R.string.themes_publish),
        body = stringResource(R.string.themes_publish_confirm, t?.name.orEmpty()),
        confirm = stringResource(R.string.themes_publish_send),
        glyph = SettingGlyph.Download,
        onBack = back,
        danger = false,
    ) {
        if (t != null) scope.launch {
            when (val r = eu.emufii.app.theme.ThemeShop.submit(host.context, t.id)) {
                eu.emufii.app.theme.ThemeShop.Sent.Done -> eu.emufii.app.ui.notify.Notices.success(done)
                eu.emufii.app.theme.ThemeShop.Sent.NeedsAccount -> eu.emufii.app.ui.notify.Notices.error(account)
                eu.emufii.app.theme.ThemeShop.Sent.TooLarge -> eu.emufii.app.ui.notify.Notices.error(large)
                eu.emufii.app.theme.ThemeShop.Sent.Unreachable -> eu.emufii.app.ui.notify.Notices.error(failed)
                is eu.emufii.app.theme.ThemeShop.Sent.Refused -> eu.emufii.app.ui.notify.Notices.error(refused.format(r.reason))
            }
        }
        host.back()
    }
}

@Composable
internal fun ThemeDeleteFace(host: SettingsHost, back: () -> Unit) {
    val activity = host.context as? Activity
    val moving = rememberAnimationsEnabled()
    val installed by ThemeStore.installed.collectAsStateWithLifecycle()
    val t = installed.firstOrNull { it.id == host.themeShown }
    ConfirmFace(
        title = stringResource(R.string.themes_delete),
        body = stringResource(R.string.themes_delete_body, t?.name.orEmpty()),
        confirm = stringResource(R.string.themes_delete),
        glyph = SettingGlyph.Trash,
        onBack = back,
    ) {
        if (activity != null && t != null) ThemeStore.delete(activity, moving, t.id)
        host.back()
        host.back()
    }
}
