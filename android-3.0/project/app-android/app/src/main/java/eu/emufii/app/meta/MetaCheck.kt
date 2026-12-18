package eu.emufii.app.meta

import android.content.Context
import eu.emufii.app.BuildConfig
import eu.emufii.app.appCatalogue
import eu.emufii.app.network.coordinatorGet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object MetaCheck {

    private val fileName = appCatalogue.cache("meta.json")

    @Volatile
    private var warm: GameMetaDb? = null

    /**
     * The cache read and parsed once, off the main thread, as the process starts. Read in the first composition, it
     * held the first frame for a few hundred milliseconds with the splash on screen.
     */
    fun warm(context: Context) {
        if (warm == null) warm = cached(context)
    }

    /** What [warm] holds already, empty until it is done. */
    fun warmed(): GameMetaDb = warm ?: GameMetaDb.EMPTY

    suspend fun ready(context: Context): GameMetaDb = warm ?: withContext(Dispatchers.IO) { cached(context).also { warm = it } }

    fun cached(context: Context): GameMetaDb = runCatching {
        val file = File(context.filesDir, fileName)
        if (!file.exists()) GameMetaDb.EMPTY else GameMetaDb.parse(file.readText())
    }.getOrDefault(GameMetaDb.EMPTY)

    suspend fun refresh(
        context: Context,
        baseUrl: String = BuildConfig.COORDINATOR_BASE_URL
    ): GameMetaDb = withContext(Dispatchers.IO) {
        val fetched = runCatching {
            val conn = coordinatorGet("$baseUrl/meta").apply {
                requestMethod = "GET"
                connectTimeout = 4000
                readTimeout = 6000
            }
            try {
                // 204 means nothing published yet: keep the cache.
                if (conn.responseCode != 200) return@runCatching null
                if (!appCatalogue.accepts(conn.getHeaderField("X-Emufii-Catalogue"))) return@runCatching null
                conn.inputStream.bufferedReader().use { it.readText() }
            } finally {
                conn.disconnect()
            }
        }.getOrNull() ?: return@withContext cached(context)

        val parsed = GameMetaDb.parse(fetched)
        if (parsed.size > 0) {
            runCatching { File(context.filesDir, fileName).writeText(fetched) }
        }
        (parsed.takeIf { it.size > 0 } ?: cached(context)).also { warm = it }
    }
}
