package eu.emufii.app.settings

import android.os.Build

import android.app.LocaleManager
import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.LocaleList
import androidx.core.content.edit
import eu.emufii.app.BuildConfig
import eu.emufii.app.artwork.ArtworkPreload
import eu.emufii.app.artwork.ArtworkStore
import eu.emufii.app.artwork.GameArt
import eu.emufii.app.library.Console
import eu.emufii.app.library.LibraryLayout
import eu.emufii.app.library.LibrarySort
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

enum class AppLanguage(val tag: String?) {
    SYSTEM(null),
    FRENCH("fr"),
    ENGLISH("en");

    companion object {

        fun fromTag(tag: String?): AppLanguage = entries.firstOrNull { it.tag == tag } ?: SYSTEM
    }
}

enum class AppTheme {
    SYSTEM, LIGHT, DARK, OLED;

    fun isDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
        OLED -> true
    }

    val isOled: Boolean get() = this == OLED

    companion object {
        /** Unset reads as the night sky, the desktop's default; SYSTEM only when chosen. */
        fun fromName(name: String?): AppTheme =
            entries.firstOrNull { it.name == name } ?: DARK
    }
}

sealed interface WallpaperSource {
    data object BuiltIn : WallpaperSource
    data class Custom(val file: File) : WallpaperSource
}

class SettingsStore private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _language = MutableStateFlow(readLanguage())
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    private val _theme = MutableStateFlow(AppTheme.fromName(prefs.getString(KEY_THEME, null)))
    val theme: StateFlow<AppTheme> = _theme.asStateFlow()

    private val wallpaperLock = Mutex()
    private val _libraryWallpaper = MutableStateFlow<WallpaperSource?>(when (val name = prefs.getString(KEY_LIBRARY_WALLPAPER, null)) {
        null -> WallpaperSource.BuiltIn
        "" -> null
        else -> File(appContext.filesDir, name).takeIf(File::isFile)?.let(WallpaperSource::Custom) ?: WallpaperSource.BuiltIn
    })
    val libraryWallpaper: StateFlow<WallpaperSource?> = _libraryWallpaper.asStateFlow()

    suspend fun importLibraryWallpaper(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        wallpaperLock.withLock {
            try {
                val video = appContext.contentResolver.getType(uri)?.startsWith("video/") == true
                // The extension is what LibraryWallpaper reads to pick the video player over the image decoder.
                val file = File.createTempFile("library-wallpaper-", if (video) ".mp4" else ".img", appContext.filesDir)
                try {
                    val source = appContext.contentResolver.openInputStream(uri) ?: return@withLock false
                    source.use { input -> file.outputStream().use { input.copyTo(it) } }
                    if (video) {
                        if (!decodableVideo(file)) return@withLock false
                    } else {
                        val image = ImageDecoder.decodeDrawable(ImageDecoder.createSource(file)) { decoder, _, _ ->
                            decoder.setTargetSize(1, 1)
                        }
                        if (image !is AnimatedImageDrawable) return@withLock false
                    }
                    saveLibraryWallpaper(WallpaperSource.Custom(file))
                } finally {
                    if ((_libraryWallpaper.value as? WallpaperSource.Custom)?.file != file) file.delete()
                }
            } catch (_: IOException) {
                false
            } catch (_: SecurityException) {
                false
            } catch (_: IllegalArgumentException) {
                false
            }
        }
    }

    /** An MP4 this device has no decoder for (HEVC 10-bit, 8K, Dolby Vision) would sit there as a blank wallpaper. */
    private fun decodableVideo(file: File): Boolean {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.path)
            val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            return (0 until extractor.trackCount).any { track ->
                val format = extractor.getTrackFormat(track)
                format.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true && codecs.findDecoderForFormat(format) != null
            }
        } finally {
            extractor.release()
        }
    }

    suspend fun useBuiltInLibraryWallpaper(enabled: Boolean) = withContext(Dispatchers.IO) {
        wallpaperLock.withLock { saveLibraryWallpaper(if (enabled) WallpaperSource.BuiltIn else null) }
    }

    private fun saveLibraryWallpaper(source: WallpaperSource?): Boolean {
        val name = when (source) {
            WallpaperSource.BuiltIn -> null
            is WallpaperSource.Custom -> source.file.name
            null -> ""
        }
        if (!prefs.edit().putString(KEY_LIBRARY_WALLPAPER, name).commit()) return false
        val previous = _libraryWallpaper.value as? WallpaperSource.Custom
        _libraryWallpaper.value = source
        previous?.file?.delete()
        return true
    }

    private val _steamGridDbKey = MutableStateFlow(prefs.getString(KEY_SGDB, "").orEmpty())
    val steamGridDbKey: StateFlow<String> = _steamGridDbKey.asStateFlow()
    private var steamGridDbVersion = 0L


    // The carousel is the only library for now: a stored grid or list is kept for when they come back, not shown.
    private val _libraryLayout = MutableStateFlow(LibraryLayout.CAROUSEL)
    val libraryLayout: StateFlow<LibraryLayout> = _libraryLayout.asStateFlow()

    fun setLibraryLayout(layout: LibraryLayout) {
        prefs.edit { putString(KEY_LAYOUT, layout.name) }
        _libraryLayout.value = layout
    }

    private val _librarySort = MutableStateFlow(
        LibrarySort.entries.firstOrNull { it.name == prefs.getString(KEY_SORT, null) }
            ?: LibrarySort.CONSOLE
    )
    val librarySort: StateFlow<LibrarySort> = _librarySort.asStateFlow()

    fun setLibrarySort(sort: LibrarySort) {
        prefs.edit {
            putString(KEY_SORT, sort.name)
            putInt(KEY_RECENT_FIRST, _recentFirst.value)
        }
        _librarySort.value = sort
    }

    /**
     * How many of the games played last open the home row, ahead of the chosen order. None for a row the player had put in
     * their own order before the two could stand together.
     */
    private val _recentFirst = MutableStateFlow(
        prefs.getInt(KEY_RECENT_FIRST, if (_librarySort.value == LibrarySort.MANUAL) 0 else RECENT_FIRST_DEFAULT).coerceIn(0, RECENT_FIRST_MAX)
    )
    val recentFirst: StateFlow<Int> = _recentFirst.asStateFlow()

    fun setRecentFirst(count: Int) {
        val next = count.coerceIn(0, RECENT_FIRST_MAX)
        prefs.edit { putInt(KEY_RECENT_FIRST, next) }
        _recentFirst.value = next
    }

    private val _recentApps = MutableStateFlow(prefs.getBoolean(KEY_RECENT_APPS, true))
    val recentApps: StateFlow<Boolean> = _recentApps.asStateFlow()

    fun setRecentApps(among: Boolean) {
        prefs.edit { putBoolean(KEY_RECENT_APPS, among) }
        _recentApps.value = among
    }

    private val _rowRest = MutableStateFlow(prefs.getString(KEY_ROW_REST, null).orEmpty())
    val rowRest: StateFlow<String> = _rowRest.asStateFlow()

    fun setRowRest(shown: String) {
        prefs.edit { putString(KEY_ROW_REST, shown) }
        _rowRest.value = shown
    }

    /** The home row's cases, in percent of the size the screen gives them. */
    private val _rowSize = MutableStateFlow(prefs.getInt(KEY_ROW_SIZE, ROW_SIZE_DEFAULT).takeIf { it in ROW_SIZES } ?: ROW_SIZE_DEFAULT)
    val rowSize: StateFlow<Int> = _rowSize.asStateFlow()

    fun setRowSize(percent: Int) {
        prefs.edit { putInt(KEY_ROW_SIZE, percent) }
        _rowSize.value = percent
    }

    /** What stands between two of them, in percent of a case. */
    private val _rowGap = MutableStateFlow(prefs.getInt(KEY_ROW_GAP, ROW_GAP_DEFAULT).takeIf { it in ROW_GAPS } ?: ROW_GAP_DEFAULT)
    val rowGap: StateFlow<Int> = _rowGap.asStateFlow()

    fun setRowGap(percent: Int) {
        prefs.edit { putInt(KEY_ROW_GAP, percent) }
        _rowGap.value = percent
    }

    /** Stored as hidden, not shown: the only default that cannot lose a game. */
    private val _hiddenConsoles = MutableStateFlow(readHiddenConsoles())
    val hiddenConsoles: StateFlow<Set<Console>> = _hiddenConsoles.asStateFlow()

    private fun readHiddenConsoles(): Set<Console> =
        prefs.getStringSet(KEY_HIDDEN_CONSOLES, null)
            .orEmpty()
            .mapNotNull { name -> Console.entries.firstOrNull { it.name == name } }
            .toSet()

    fun setConsoleVisible(console: Console, visible: Boolean) =
        setHiddenConsoles(if (visible) _hiddenConsoles.value - console else _hiddenConsoles.value + console)

    fun setAllConsolesVisible(visible: Boolean) = setHiddenConsoles(if (visible) emptySet() else Console.entries.toSet())

    private fun setHiddenConsoles(next: Set<Console>) {
        // SharedPreferences returns its own set and mutating it is undefined; copy.
        prefs.edit { putStringSet(KEY_HIDDEN_CONSOLES, next.map { it.name }.toSet()) }
        _hiddenConsoles.value = next
    }

    /**
     * The player's order of the library's tabs, first to last: console names, and [TAB_ALL] and [TAB_FAVORITES] for
     * the two that are not consoles. A tab never placed keeps its own rank: the two in front, a console after them.
     */
    private val _tabOrder = MutableStateFlow(readTabOrder())
    val tabOrder: StateFlow<List<String>> = _tabOrder.asStateFlow()

    /** The consoles alone, in that order: the groups of the console sort. */
    private val _consoleOrder = MutableStateFlow(consolesIn(_tabOrder.value))
    val consoleOrder: StateFlow<List<Console>> = _consoleOrder.asStateFlow()

    private fun readTabOrder(): List<String> =
        prefs.getString(KEY_CONSOLE_ORDER, null).orEmpty().split(',').filter { it.isNotEmpty() }.distinct()

    private fun consolesIn(tabs: List<String>): List<Console> =
        tabs.mapNotNull { name -> Console.entries.firstOrNull { it.name == name } }

    /** [shown] in their new order; tabs placed before but not shown now keep their place behind them. */
    fun setTabOrder(shown: List<String>) {
        val next = shown + _tabOrder.value.filter { it !in shown }
        prefs.edit { putString(KEY_CONSOLE_ORDER, next.joinToString(",")) }
        _tabOrder.value = next
        _consoleOrder.value = consolesIn(next)
    }

    fun resetTabOrder() {
        prefs.edit { remove(KEY_CONSOLE_ORDER) }
        _tabOrder.value = emptyList()
        _consoleOrder.value = emptyList()
    }

    /** Off by default: everything outside the verified lists is rated broken, often most of a library. */
    private val _hideIncompatible = MutableStateFlow(prefs.getBoolean(KEY_HIDE_INCOMPATIBLE, false))
    val hideIncompatible: StateFlow<Boolean> = _hideIncompatible.asStateFlow()

    fun setHideIncompatible(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_HIDE_INCOMPATIBLE, enabled) }
        _hideIncompatible.value = enabled
    }

    private val _secondScreen = MutableStateFlow(storedSecondScreen())

    /** Written once: a new install starts with the panel off, an install from before keeps what it showed. */
    private fun storedSecondScreen(): Boolean {
        if (prefs.contains(KEY_SECOND_SCREEN)) return prefs.getBoolean(KEY_SECOND_SCREEN, false)
        val value = OnboardingMigration.secondScreen(prefs.getBoolean(KEY_ONBOARDING_DONE, false))
        prefs.edit { putBoolean(KEY_SECOND_SCREEN, value) }
        return value
    }
    val secondScreen: StateFlow<Boolean> = _secondScreen.asStateFlow()

    fun setSecondScreen(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_SECOND_SCREEN, enabled) }
        _secondScreen.value = enabled
    }

    private val _panelDimming = MutableStateFlow(prefs.getFloat(KEY_PANEL_DIMMING, 0f))
    internal val panelDimming = _panelDimming.asStateFlow()

    internal fun setPanelDimming(amount: Float) {
        if (_panelDimming.value == amount) return
        prefs.edit { putFloat(KEY_PANEL_DIMMING, amount) }
        _panelDimming.value = amount
    }

    private val _nowPlaying = MutableStateFlow(prefs.getBoolean(KEY_NOW_PLAYING, true))
    val nowPlaying: StateFlow<Boolean> = _nowPlaying.asStateFlow()

    fun setNowPlaying(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_NOW_PLAYING, enabled) }
        _nowPlaying.value = enabled
    }

    private val _discreetBubbles = MutableStateFlow(prefs.getBoolean(KEY_DISCREET_BUBBLES, false))
    val discreetBubbles: StateFlow<Boolean> = _discreetBubbles.asStateFlow()

    fun setDiscreetBubbles(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_DISCREET_BUBBLES, enabled) }
        _discreetBubbles.value = enabled
    }

    private val _boxOpening = MutableStateFlow(prefs.getBoolean(KEY_BOX_OPENING, true))
    val boxOpening: StateFlow<Boolean> = _boxOpening.asStateFlow()

    fun setBoxOpening(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_BOX_OPENING, enabled) }
        _boxOpening.value = enabled
    }

    var normalLaunchChosen: Boolean
        get() = prefs.getBoolean(KEY_NORMAL_LAUNCH_CHOSEN, false)
        set(value) = prefs.edit { putBoolean(KEY_NORMAL_LAUNCH_CHOSEN, value) }

    private val _notifyFriends = MutableStateFlow(prefs.getBoolean(KEY_NOTIFY_FRIENDS, true))
    val notifyFriends: StateFlow<Boolean> = _notifyFriends.asStateFlow()

    fun setNotifyFriends(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_NOTIFY_FRIENDS, enabled) }
        _notifyFriends.value = enabled
    }

    private val _shareLastGame = MutableStateFlow(prefs.getBoolean(KEY_SHARE_LAST_GAME, true))
    val shareLastGame: StateFlow<Boolean> = _shareLastGame.asStateFlow()

    fun setShareLastGame(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_SHARE_LAST_GAME, enabled) }
        _shareLastGame.value = enabled
    }

    private val _artSources = MutableStateFlow(
        ArtSourceOrder.entries.firstOrNull { it.name == prefs.getString(KEY_ART_SOURCES, null) } ?: ArtSourceOrder.SGDB_THEN_LAUNCHBOX
    )
    val artSources: StateFlow<ArtSourceOrder> = _artSources.asStateFlow()

    @Synchronized
    fun setArtSources(order: ArtSourceOrder) {
        if (_artSources.value == order) return
        prefs.edit { putString(KEY_ART_SOURCES, order.name) }
        steamGridDbVersion++
        _artSources.value = order
        clearArtworkLookups()
    }

    private val _scrapeMode = MutableStateFlow(
        ScrapeMode.entries.firstOrNull { it.name == prefs.getString(KEY_SCRAPE_MODE, null) } ?: ScrapeMode.MISSING
    )
    val scrapeMode: StateFlow<ScrapeMode> = _scrapeMode.asStateFlow()

    fun setScrapeMode(mode: ScrapeMode) {
        prefs.edit { putString(KEY_SCRAPE_MODE, mode.name) }
        _scrapeMode.value = mode
    }

    private val _scrapeFields = MutableStateFlow(
        prefs.getStringSet(KEY_SCRAPE_FIELDS, null)?.mapNotNull { n -> ScrapeField.entries.firstOrNull { it.name == n } }?.toSet()
            ?: ScrapeField.entries.toSet()
    )
    val scrapeFields: StateFlow<Set<ScrapeField>> = _scrapeFields.asStateFlow()

    fun setScrapeFields(fields: Set<ScrapeField>) {
        prefs.edit { putStringSet(KEY_SCRAPE_FIELDS, fields.map { it.name }.toSet()) }
        _scrapeFields.value = fields
    }

    private val _showPlaytime = MutableStateFlow(prefs.getBoolean(KEY_SHOW_PLAYTIME, true))
    val showPlaytime: StateFlow<Boolean> = _showPlaytime.asStateFlow()

    fun setShowPlaytime(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_SHOW_PLAYTIME, enabled) }
        _showPlaytime.value = enabled
    }

    @Synchronized
    fun setSteamGridDbKey(key: String) {
        val cleaned = key.trim()
        if (_steamGridDbKey.value == cleaned) return
        prefs.edit { putString(KEY_SGDB, cleaned) }
        steamGridDbVersion++
        _steamGridDbKey.value = cleaned
        clearArtworkLookups()
    }

    private fun clearArtworkLookups() {
        ArtworkStore(appContext).forget()
        ArtworkPreload.clearTileCache(appContext)
        GameArt.forgetResolved(appContext)
    }

    internal fun steamGridDbLookupVersion(key: String): Long? = synchronized(this) {
        steamGridDbVersion.takeIf { _steamGridDbKey.value == key }
    }

    internal fun <T> withCurrentSteamGridDbVersion(version: Long, action: () -> T): T? = synchronized(this) {
        if (steamGridDbVersion == version) action() else null
    }

    fun setTheme(theme: AppTheme) {
        prefs.edit { putString(KEY_THEME, theme.name) }
        _theme.value = theme
    }

    private fun readLanguage(): AppLanguage {
        val fromSystem = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            localeManager()?.applicationLocales
                ?.takeIf { !it.isEmpty }
                ?.get(0)
                ?.language
        } else null
        return AppLanguage.fromTag(fromSystem ?: prefs.getString(KEY_LANGUAGE, null))
    }

    /** Here and not in the library store: clearing a ROM folder must not replay onboarding. */
    var onboardingDone: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING_DONE, false)
        set(value) = prefs.edit {
            putBoolean(KEY_ONBOARDING_DONE, value)
            if (value) putBoolean(KEY_ARTWORK_UPGRADE_SEEN, true)
        }

    val showArtworkUpgrade: Boolean
        get() = OnboardingMigration.showArtworkUpgrade(
            onboardingDone, prefs.getBoolean(KEY_ARTWORK_UPGRADE_SEEN, false),
            BuildConfig.APPLICATION_ID, BuildConfig.VERSION_CODE,
        )

    fun markArtworkUpgradeSeen() = prefs.edit { putBoolean(KEY_ARTWORK_UPGRADE_SEEN, true) }

    var shelfPrintSeen: Boolean
        get() = prefs.getBoolean(KEY_SHELF_PRINT_SEEN, false)
        set(value) = prefs.edit { putBoolean(KEY_SHELF_PRINT_SEEN, value) }

    init {
        // Installs that finished the first onboarding were online all along, guests included.
        val stored = if (prefs.contains(KEY_ONLINE)) prefs.getBoolean(KEY_ONLINE, false) else null
        val migrated = OnboardingMigration.online(prefs.getBoolean(KEY_ONBOARDING_DONE, false), stored)
        // The account screen and the online steps of that onboarding stand for the online pages.
        if (stored == null && migrated != null) prefs.edit {
            putBoolean(KEY_ONLINE, migrated)
            putBoolean(KEY_ONBOARDING_ONLINE_DONE, true)
        }
    }

    /** Null until the player has chosen; read by [EmufiiOnline], which holds the live value. */
    val onlineChoice: Boolean?
        get() = if (prefs.contains(KEY_ONLINE)) prefs.getBoolean(KEY_ONLINE, false) else null

    internal fun storeOnline(on: Boolean) = prefs.edit { putBoolean(KEY_ONLINE, on) }

    val onboardingPage: String? get() = prefs.getString(KEY_ONBOARDING_PAGE, null)

    fun setOnboardingPage(page: String?) =
        prefs.edit { if (page == null) remove(KEY_ONBOARDING_PAGE) else putString(KEY_ONBOARDING_PAGE, page) }

    /** 1 for every install that finished the first onboarding, which wrote no version. */
    val onboardingVersion: Int
        get() = prefs.getInt(KEY_ONBOARDING_VERSION, if (onboardingDone) 1 else 0)

    fun setOnboardingVersion(version: Int) = prefs.edit { putInt(KEY_ONBOARDING_VERSION, version) }

    val onboardingOnlineDone: Boolean get() = prefs.getBoolean(KEY_ONBOARDING_ONLINE_DONE, false)

    fun setOnboardingOnlineDone() = prefs.edit { putBoolean(KEY_ONBOARDING_ONLINE_DONE, true) }

    /** Settings → Emufii Online asks for the online pages; not stored, a restart drops the request. */
    private val _onboardingOnlineOnlyRequested = MutableStateFlow(false)
    val onboardingOnlineOnlyRequested: StateFlow<Boolean> = _onboardingOnlineOnlyRequested.asStateFlow()

    fun setOnboardingOnlineOnlyRequested(requested: Boolean) {
        _onboardingOnlineOnlyRequested.value = requested
    }

    fun setLanguage(language: AppLanguage) {
        prefs.edit { putString(KEY_LANGUAGE, language.tag) }
        _language.value = language
        // Android 12 has no per-app language: the activities apply the stored tag instead
        // (see legacyLocaleContext) and the settings screen recreates them.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            localeManager()?.applicationLocales = language.tag
                ?.let { LocaleList.forLanguageTags(it) }
                ?: LocaleList.getEmptyLocaleList()
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun localeManager(): LocaleManager? =
        appContext.getSystemService(LocaleManager::class.java)

    companion object {
        /** Android 12: [base] with the language chosen in Emufii, which the system cannot store. */
        fun legacyLocaleContext(base: Context): Context {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
            val tag = base.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LANGUAGE, null)
                ?: return base
            val config = android.content.res.Configuration(base.resources.configuration)
                .apply { setLocales(LocaleList.forLanguageTags(tag)) }
            return base.createConfigurationContext(config)
        }

        /** One shared store: a store per screen made onboarding choices silently revert. */
        @Volatile
        private var instance: SettingsStore? = null

        fun get(context: Context): SettingsStore =
            instance ?: synchronized(this) {
                instance ?: SettingsStore(context).also { instance = it }
            }

        private const val PREFS = "emufii_settings"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_THEME = "theme"
        private const val KEY_ONBOARDING_DONE = "onboarding_done"
        private const val KEY_ARTWORK_UPGRADE_SEEN = "artwork_upgrade_169_seen"
        private const val KEY_SHELF_PRINT_SEEN = "shelf_print_seen"
        private const val KEY_ONLINE = "emufii_online"
        private const val KEY_ONBOARDING_PAGE = "onboarding_page"
        private const val KEY_ONBOARDING_VERSION = "onboarding_version"
        private const val KEY_ONBOARDING_ONLINE_DONE = "onboarding_online_done"
        private const val KEY_SGDB = "steamgriddb_key"
        /** Kept under its old name: a folder linked before ES-DE existed here must survive. */
        private const val KEY_LAYOUT = "library_layout"
        private const val KEY_SORT = "library_sort"
        private const val KEY_RECENT_FIRST = "library_recent_first"
        private const val RECENT_FIRST_DEFAULT = 4
        const val RECENT_FIRST_MAX = 20
        private const val KEY_RECENT_APPS = "library_recent_apps"
        private const val KEY_ROW_REST = "library_row_rest"
        private const val KEY_ROW_SIZE = "library_row_size"
        private const val ROW_SIZE_DEFAULT = 100
        val ROW_SIZES = (70..130 step 10).toList()
        private const val KEY_ROW_GAP = "library_row_gap"
        private const val ROW_GAP_DEFAULT = 20
        val ROW_GAPS = (10..60 step 5).toList()
        private const val KEY_HIDDEN_CONSOLES = "hidden_consoles"
        private const val KEY_CONSOLE_ORDER = "console_order"
        const val TAB_ALL = "*all"
        const val TAB_FAVORITES = "*favorites"
        private const val KEY_SECOND_SCREEN = "second_screen"
        private const val KEY_PANEL_DIMMING = "panel_dimming"
        private const val KEY_NOW_PLAYING = "now_playing"
        private const val KEY_DISCREET_BUBBLES = "discreet_bubbles"
        private const val KEY_BOX_OPENING = "box_opening"
        private const val KEY_NORMAL_LAUNCH_CHOSEN = "normal_launch_chosen"
        private const val KEY_LIBRARY_WALLPAPER = "library_wallpaper"
        private const val KEY_HIDE_INCOMPATIBLE = "hide_incompatible"
        private const val KEY_NOTIFY_FRIENDS = "notify_friends"
        private const val KEY_SHARE_LAST_GAME = "share_last_game"
        private const val KEY_SHOW_PLAYTIME = "show_playtime"
        private const val KEY_ART_SOURCES = "art_sources"
        private const val KEY_SCRAPE_MODE = "scrape_mode"
        private const val KEY_SCRAPE_FIELDS = "scrape_fields"
    }
}

internal object OnboardingMigration {
    fun online(onboardingDone: Boolean, stored: Boolean?): Boolean? = stored ?: if (onboardingDone) true else null

    fun showOnboarding(onboardingDone: Boolean): Boolean = !onboardingDone

    fun showArtworkUpgrade(onboardingDone: Boolean, seen: Boolean, packageName: String, build: Int): Boolean =
        onboardingDone && !seen && packageName == "eu.emufii.app" && build == 169

    fun secondScreen(onboardingDone: Boolean): Boolean = onboardingDone
}

/** Where artwork is looked for, first to last. */
enum class ArtSourceOrder { SGDB_THEN_LAUNCHBOX, LAUNCHBOX_THEN_SGDB, SGDB_ONLY, LAUNCHBOX_ONLY }

/** What a library pass does with what is already there; the player's own edits are kept in every mode. */
enum class ScrapeMode { MISSING, SELECTED, ALL }

/** What a library pass fetches. */
enum class ScrapeField { ICON, HERO, LOGO, DESCRIPTION, GENRE, RELEASED, DEVELOPER, PUBLISHER, SCREENSHOTS, VIDEO, JINGLE }
