package eu.emufii.app.ui.screens.library

import eu.emufii.app.library.PlayLog
import eu.emufii.app.library.Rom

/** What stands on the carousel: a game in its case, or the medal of an app opened lately. */
internal sealed interface ShelfEntry {
    val key: String

    /** When it was last played, or opened. */
    val lastAt: Long
    val rom: Rom? get() = null
    val app: LauncherApp? get() = null

    data class Game(override val rom: Rom) : ShelfEntry {
        override val key: String get() = rom.libraryKey
        override val lastAt: Long get() = PlayLog.lastAt(rom)
    }

    data class App(override val app: LauncherApp, override val lastAt: Long) : ShelfEntry {
        override val key: String = "app:${app.key}"
    }
}
