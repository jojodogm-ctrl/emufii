package eu.emufii.app.ui.screens.library

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.view.Display
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import eu.emufii.app.R
import eu.emufii.app.ui.nav.navItem
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.nav.rememberGridNavOwner
import eu.emufii.app.ui.sky.SkyPlate
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.CardShape
import eu.emufii.app.ui.theme.Lift
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme
import eu.emufii.app.ui.theme.Night
import eu.emufii.app.ui.theme.Oled
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class LauncherApp(val label: String, val component: android.content.ComponentName, val icon: ImageBitmap) {
    val key: String = component.flattenToString()

    /** The icon out of the GPU's memory, for the stage to blur. */
    val pixels: android.graphics.Bitmap by lazy { icon.asAndroidBitmap().copy(android.graphics.Bitmap.Config.ARGB_8888, false) }
}

/** The apps opened from Emufii, most recent first: the row's first places, and the medals among the games played last. */
internal object AppRecents {
    private const val PREFS = "app_shelf"
    private const val KEY = "recents"
    private const val AT = "opened:"
    private const val MEDALS = 2
    private val stood = kotlinx.coroutines.flow.MutableStateFlow<List<ShelfEntry.App>>(emptyList())

    /** The last [MEDALS] as they were when Emufii last came to the front: a medal would move under the app it opens. */
    val last: kotlinx.coroutines.flow.StateFlow<List<ShelfEntry.App>> = stood

    fun read(context: Context): List<String> =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)?.split('|')?.filter { it.isNotBlank() }.orEmpty()

    fun opened(context: Context, app: LauncherApp) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY, recorded(read(context), app.key).joinToString("|")).putLong(AT + app.key, System.currentTimeMillis()).apply()
    }

    suspend fun refresh(context: Context, iconPx: Int) = withContext(Dispatchers.IO) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val fresh = read(context).map { it to prefs.getLong(AT + it, 0L) }.filter { it.second > 0L }.sortedByDescending { it.second }
            .take(MEDALS).mapNotNull { (key, at) -> LauncherApps.find(context, key, iconPx)?.let { ShelfEntry.App(it, at) } }
        if (fresh.map { it.key to it.lastAt } != stood.value.map { it.key to it.lastAt }) stood.value = fresh
    }

    /** Off the home row until it is opened again; the apps' row keeps it. */
    fun leave(context: Context, app: LauncherApp) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(AT + app.key).apply()
        stood.value = stood.value.filter { it.app.key != app.key }
    }
}

/** The apps the player starred: a set of their own, the games' favourites know nothing of them. */
internal object AppFavorites {
    private const val PREFS = "app_shelf"
    private const val KEY = "favorites"
    private val stored = kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(emptySet())
    val keys: kotlinx.coroutines.flow.StateFlow<Set<String>> = stored
    private var read = false

    fun load(context: Context) {
        if (read) return
        read = true
        stored.value = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY, null).orEmpty().toSet()
    }

    fun toggle(context: Context, app: LauncherApp) {
        load(context)
        val next = toggled(stored.value, app.key)
        stored.value = next
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet(KEY, next).apply()
    }
}

/** Read ahead while the shelf shows, so the apps' row opens on a list already decoded; refreshed on each opening. */
internal object LauncherApps {
    private val loaded = kotlinx.coroutines.flow.MutableStateFlow<List<LauncherApp>?>(null)
    val apps: kotlinx.coroutines.flow.StateFlow<List<LauncherApp>?> = loaded
    private val lock = kotlinx.coroutines.sync.Mutex()
    @Volatile private var known = emptyMap<String, LauncherApp>()

    suspend fun refresh(context: Context, iconPx: Int) = lock.withLock {
        val (fresh, kept) = launcherApps(context.applicationContext, iconPx, known)
        known = kept
        if (fresh.map { it.component } != loaded.value?.map { it.component }) loaded.value = fresh
    }

    /** One app alone, without waiting for the others; null once it is gone. */
    suspend fun find(context: Context, key: String, iconPx: Int): LauncherApp? {
        val component = android.content.ComponentName.unflattenFromString(key) ?: return null
        return launcherApps(context.applicationContext, iconPx, known, component).first.firstOrNull()
    }
}

/**
 * What a home screen would list, Emufii itself left out, by name. An app already read is kept while its install
 * and the locale are the same: read again on each opening, every label and icon was loaded and decoded while the
 * folder unfolded.
 */
private suspend fun launcherApps(
    context: Context, iconPx: Int, known: Map<String, LauncherApp>, only: android.content.ComponentName? = null,
): Pair<List<LauncherApp>, Map<String, LauncherApp>> = withContext(Dispatchers.IO) {
    val pm = context.packageManager
    val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(only)
    val locale = context.resources.configuration.locales[0].toLanguageTag()
    val kept = HashMap<String, LauncherApp>()
    val list = pm.queryIntentActivities(main, 0)
        .filter { it.activityInfo.packageName != context.packageName }
        .mapNotNull { info ->
            val key = "${info.activityInfo.packageName}/${info.activityInfo.name}|${info.activityInfo.applicationInfo.sourceDir}|$locale|$iconPx"
            (known[key] ?: runCatching {
                LauncherApp(
                    label = info.loadLabel(pm).toString(),
                    component = android.content.ComponentName(info.activityInfo.packageName, info.activityInfo.name),
                    icon = gpuIcon(info.loadIcon(pm).toBitmap(iconPx, iconPx)).asImageBitmap(),
                )
            }.getOrNull())?.also { kept[key] = it }
        }
        .sortedBy { it.label.lowercase() }
    list to kept
}

// Uploaded here, off the main thread: a plain bitmap goes to the GPU on its first draw, every icon of the folder
// in the frame that first shows it.
private fun gpuIcon(bitmap: android.graphics.Bitmap): android.graphics.Bitmap =
    bitmap.copy(android.graphics.Bitmap.Config.HARDWARE, false) ?: bitmap

/** On the main screen by default; [display] puts it on another, the rear panel. */
internal fun Context.openApp(app: LauncherApp, display: Int): Boolean {
    if (display != Display.DEFAULT_DISPLAY && !packageManager.hasSystemFeature(PackageManager.FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS)) return false
    val intent = appLaunchIntent(app.component)
    val options = ActivityOptions.makeBasic().setLaunchDisplayId(display).toBundle()
    if (runCatching { startActivity(intent, options) }.isFailure) return false
    AppRecents.opened(this, app)
    return true
}

internal fun appLaunchIntent(component: android.content.ComponentName): Intent = Intent(Intent.ACTION_MAIN)
    .addCategory(Intent.CATEGORY_LAUNCHER)
    .setComponent(component)
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

/** Android's own page for the app: its storage, its permissions, its uninstall. */
internal fun Context.openAppInfo(app: LauncherApp) {
    val intent = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", app.component.packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { startActivity(intent, ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle()) }
}

@Composable
internal fun rememberAppIconPx(): Int = with(androidx.compose.ui.platform.LocalDensity.current) { APP_ICON.roundToPx() }

/** Decode at the largest selected icon size. */
internal val APP_ICON = 124.dp
