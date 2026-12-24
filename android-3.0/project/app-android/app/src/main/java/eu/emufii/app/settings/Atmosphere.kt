package eu.emufii.app.settings

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.core.content.edit
import eu.emufii.app.appCatalogue
import eu.emufii.app.artwork.GameJingles
import eu.emufii.app.artwork.jingleSourceFor
import eu.emufii.app.artwork.jingleRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How dark the art turns under the logo and toward the carousel. */
enum class HeroShade(val strength: Float) { NONE(0f), SOFT(0.6f), NORMAL(1f), DEEP(1.35f) }

enum class HeroVignette(val alpha: Float) { OFF(0f), LIGHT(0.35f), STRONG(0.6f) }

enum class LogoSize(val scale: Float) { SMALL(0.75f), NORMAL(1f), LARGE(1.25f) }

/** How a game's logo arrives on the hero when the selection changes. */
enum class LogoMotion { FADE, RISE, ZOOM, NONE }

/** The interface's sounds: the shipped set, the same set retuned, the player's own folder, or none. */
enum class SoundPack(val rate: Float) { CLASSIC(1f), SOFT(0.82f), BRIGHT(1.2f), CUSTOM(1f), OFF(1f) }

/** The library's look and sound beyond the theme: the hero's shade and logo, the menu sounds, game music. */
class Atmosphere private constructor(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private inline fun <reified E : Enum<E>> read(key: String, default: E): E =
        enumValues<E>().firstOrNull { it.name == prefs.getString(key, null) } ?: default

    private val _shade = MutableStateFlow(read(KEY_SHADE, HeroShade.NORMAL))
    val shade: StateFlow<HeroShade> = _shade.asStateFlow()

    fun setShade(value: HeroShade) {
        prefs.edit { putString(KEY_SHADE, value.name) }
        _shade.value = value
    }

    private val _vignette = MutableStateFlow(read(KEY_VIGNETTE, HeroVignette.OFF))
    val vignette: StateFlow<HeroVignette> = _vignette.asStateFlow()

    fun setVignette(value: HeroVignette) {
        prefs.edit { putString(KEY_VIGNETTE, value.name) }
        _vignette.value = value
    }

    private val _logoSize = MutableStateFlow(read(KEY_LOGO_SIZE, LogoSize.NORMAL))
    val logoSize: StateFlow<LogoSize> = _logoSize.asStateFlow()

    fun setLogoSize(value: LogoSize) {
        prefs.edit { putString(KEY_LOGO_SIZE, value.name) }
        _logoSize.value = value
    }

    private val _logoMotion = MutableStateFlow(read(KEY_LOGO_MOTION, LogoMotion.FADE))
    val logoMotion: StateFlow<LogoMotion> = _logoMotion.asStateFlow()

    fun setLogoMotion(value: LogoMotion) {
        prefs.edit { putString(KEY_LOGO_MOTION, value.name) }
        _logoMotion.value = value
    }

    private val _soundPack = MutableStateFlow(read(KEY_SOUND_PACK, SoundPack.CLASSIC))
    val soundPack: StateFlow<SoundPack> = _soundPack.asStateFlow()

    fun setSoundPack(value: SoundPack) {
        prefs.edit { putString(KEY_SOUND_PACK, value.name) }
        _soundPack.value = value
    }

    /** A folder the player picked, holding `hover`, `click`, `confirm`, `pop`, `notify`, `toggle`, `tick`. */
    private val _soundFolder = MutableStateFlow(prefs.getString(KEY_SOUND_FOLDER, null)?.let(Uri::parse))
    val soundFolder: StateFlow<Uri?> = _soundFolder.asStateFlow()

    fun setSoundFolder(value: Uri?) {
        prefs.edit { if (value == null) remove(KEY_SOUND_FOLDER) else putString(KEY_SOUND_FOLDER, value.toString()) }
        _soundFolder.value = value
    }

    private val _music = MutableStateFlow(prefs.getBoolean(KEY_MUSIC, true))
    val music: StateFlow<Boolean> = _music.asStateFlow()

    fun setMusic(value: Boolean) {
        prefs.edit { putBoolean(KEY_MUSIC, value) }
        _music.value = value
    }

    private val _jukebox = MutableStateFlow(prefs.getBoolean(KEY_JUKEBOX, true))
    val jukebox: StateFlow<Boolean> = _jukebox.asStateFlow()

    fun setJukebox(value: Boolean) {
        prefs.edit { putBoolean(KEY_JUKEBOX, value) }
        _jukebox.value = value
    }

    private val _soundtrack = MutableStateFlow(prefs.getBoolean(KEY_SOUNDTRACK, true))
    val soundtrack: StateFlow<Boolean> = _soundtrack.asStateFlow()

    fun setSoundtrack(value: Boolean) {
        prefs.edit { putBoolean(KEY_SOUNDTRACK, value) }
        _soundtrack.value = value
    }

    private val _trackTitles = MutableStateFlow(prefs.getBoolean(KEY_TRACK_TITLES, true))
    val trackTitles: StateFlow<Boolean> = _trackTitles.asStateFlow()

    fun setTrackTitles(value: Boolean) {
        prefs.edit { putBoolean(KEY_TRACK_TITLES, value) }
        _trackTitles.value = value
    }

    private val _musicVolume = MutableStateFlow(prefs.getInt(KEY_MUSIC_VOLUME, 65).coerceIn(0, 100))
    val musicVolume: StateFlow<Int> = _musicVolume.asStateFlow()

    fun setMusicVolume(value: Int) {
        val percent = value.coerceIn(0, 100)
        prefs.edit { putInt(KEY_MUSIC_VOLUME, percent) }
        _musicVolume.value = percent
    }

    private val repoKey = appCatalogue.cache(KEY_JINGLE_REPO)
    private val _jingleRepo = MutableStateFlow(jingleRepository(prefs.getString(repoKey, null).orEmpty()).orEmpty())
    val jingleRepo: StateFlow<String> = _jingleRepo.asStateFlow()
    val jingleSource: String get() = jingleSourceFor(_jingleRepo.value)

    @Synchronized
    fun setJingleRepo(repository: String) {
        val selected = jingleRepository(repository).orEmpty()
        if (_jingleRepo.value == selected) return
        prefs.edit { putString(repoKey, selected) }
        _jingleRepo.value = selected
        GameJingles.sourceChanged()
    }

    @Synchronized
    internal fun publishJingle(repository: String, publish: () -> Unit): Boolean {
        if (jingleSource != repository) return false
        publish()
        return true
    }

    companion object {
        @Volatile
        private var instance: Atmosphere? = null

        fun get(context: Context): Atmosphere =
            instance ?: synchronized(this) {
                instance ?: Atmosphere(context.applicationContext).also { instance = it }
            }

        private const val PREFS = "atmosphere"
        private const val KEY_SHADE = "hero_shade"
        private const val KEY_VIGNETTE = "hero_vignette"
        private const val KEY_LOGO_SIZE = "logo_size"
        private const val KEY_LOGO_MOTION = "logo_motion"
        private const val KEY_SOUND_PACK = "sound_pack"
        private const val KEY_SOUND_FOLDER = "sound_folder"
        private const val KEY_MUSIC = "music"
        private const val KEY_MUSIC_VOLUME = "music_volume"
        private const val KEY_JUKEBOX = "jukebox"
        private const val KEY_SOUNDTRACK = "soundtrack"
        private const val KEY_TRACK_TITLES = "track_titles"
        private const val KEY_JINGLE_REPO = "jingle_repo"
    }
}
