package eu.emufii.app.artwork

import android.content.Context
import eu.emufii.app.library.Rom
import eu.emufii.app.notify.AppForeground
import eu.emufii.app.settings.Atmosphere
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal object LibraryJingles {
    private val pass = Mutex()
    private val _progress = MutableStateFlow<ScrapeProgress?>(null)
    val progress = _progress.asStateFlow()

    suspend fun follow(context: Context, library: Flow<List<Rom>?>, browseDelay: () -> Long) {
        val app = context.applicationContext
        val atmosphere = Atmosphere.get(app)
        val scraping = LibraryScrape.progress.map { it?.finished == false }.distinctUntilChanged()
        combine(atmosphere.music, atmosphere.jingleRepo, AppForeground.launcherShown, scraping) { enabled, _, shown, busy ->
            atmosphere.jingleSource.takeIf { enabled && shown && !busy }
        }.distinctUntilChanged().collectLatest { repository ->
            if (repository == null) return@collectLatest
            library.filterNotNull().collectLatest { games ->
                withContext(Dispatchers.IO) { pass.withLock { prepare(app, games, repository, browseDelay) } }
            }
        }
    }

    private suspend fun prepare(app: Context, games: List<Rom>, repository: String, browseDelay: () -> Long) {
        val pause = { _progress.value = null }
        awaitJingleIdle(browseDelay, pause)
        val pending = games.mapNotNull { GameJingles.pending(app, it, repository) }
            .sortedBy { it.native && EmulatedJingle.supports(it.rom.console) }
        if (pending.isEmpty()) return
        var saved = 0
        var errors = 0
        var status = ScrapeProgress(
            done = games.size - pending.size, total = games.size, withHero = 0, finished = false,
            target = ScrapeTarget.JINGLES, withJingles = 0,
        )
        try {
            _progress.value = status
            val needsPack = pending.any { it.community }
            val pack = if (needsPack) GameJingles.load(app, repository) else null
            status = status.copy(jinglePackFailed = needsPack && pack == null)
            for (game in pending) {
                awaitJingleIdle(browseDelay, pause)
                val rom = game.rom
                _progress.value = status.copy(currentGame = rom.displayName)
                val result = try {
                    GameJingles.scrape(app, rom, repository, pack, automatic = true)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    GameJingles.Result.Failed
                }
                if (result.saved) saved++
                if (result.failed) errors++
                status = status.copy(done = status.done + 1, withJingles = saved, jingleErrors = errors)
            }
            _progress.value = status.copy(finished = true)
            delay(2_500)
        } finally {
            _progress.value = null
        }
    }
}

internal suspend fun awaitJingleIdle(browseDelay: () -> Long, onWait: () -> Unit = {}) {
    var remaining = browseDelay()
    if (remaining <= 0L) return
    onWait()
    do {
        delay(remaining)
        remaining = browseDelay()
    } while (remaining > 0L)
}
