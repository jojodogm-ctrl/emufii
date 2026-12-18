package eu.emufii.app.compat

import android.content.Context
import eu.emufii.app.BuildConfig
import eu.emufii.app.CataloguePolicy
import eu.emufii.app.appCatalogue
import eu.emufii.app.network.coordinatorGet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object CompatCheck {

    private const val FILE = "compat.json"

    @Volatile
    private var warm: CompatDb? = null

    /**
     * The cache read and parsed once, off the main thread, as the process starts. Read in the first composition, it
     * held the first frame for a few hundred milliseconds with the splash on screen.
     */
    @Synchronized
    fun warm(context: Context) {
        if (warm == null) warm = cached(context)
    }

    /** What [warm] holds already, empty until it is done. */
    fun warmed(): CompatDb = warm ?: CompatDb.EMPTY

    suspend fun ready(context: Context): CompatDb = warm ?: withContext(Dispatchers.IO) {
        warm(context)
        warmed()
    }

    private fun bundled(context: Context, file: String) =
        context.assets.open(file).bufferedReader().use { it.readText() }

    fun cached(context: Context): CompatDb {
        val catalogue = cached(context.filesDir, appCatalogue) { bundled(context, FILE) }
        return runCatching { catalogue.withMultiplayerCartridges(bundled(context, "retro-multiplayer.json")) }
            .getOrDefault(catalogue)
    }

    internal fun cached(directory: File, policy: CataloguePolicy, bundled: () -> String): CompatDb {
        val file = File(directory, policy.cache(FILE))
        if (file.isFile) {
            val saved = runCatching { CompatDb.parse(file.readText()) }.getOrNull()
            if (saved != null && saved.size > 0) return saved
        }
        return runCatching { CompatDb.parse(bundled()) }.getOrDefault(CompatDb.EMPTY)
    }

    suspend fun refresh(
        context: Context,
        baseUrl: String = BuildConfig.COORDINATOR_BASE_URL
    ): CompatDb = withContext(Dispatchers.IO) {
        if (!eu.emufii.app.settings.EmufiiOnline.enabled.value) return@withContext ready(context)
        val fetched = runCatching {
            val conn = coordinatorGet("$baseUrl/compat").apply {
                requestMethod = "GET"
                connectTimeout = 4000
                readTimeout = 4000
            }
            try {
                // 204 means nothing published yet: keep the cache.
                if (conn.responseCode != 200) return@runCatching null
                if (!appCatalogue.accepts(conn.getHeaderField("X-Emufii-Catalogue"))) return@runCatching null
                conn.inputStream.bufferedReader().use { it.readText() }
            } finally {
                conn.disconnect()
            }
        }.getOrNull() ?: return@withContext ready(context)

        val parsed = CompatDb.parse(fetched)
        // An empty parse must not wipe a working cache.
        if (parsed.size == 0) return@withContext ready(context)
        runCatching { File(context.filesDir, appCatalogue.cache(FILE)).writeText(fetched) }
        val updated = ready(context).updatedBy(parsed)
        warm = updated
        updated
    }
}
