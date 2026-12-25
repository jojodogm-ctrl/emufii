package eu.emufii.app.ui.screens.library

import eu.emufii.app.library.PlayLog
import eu.emufii.app.library.Rom

internal sealed interface ShelfEntry {
    val key: String

    val lastAt: Long

    val place: String get() = key
    val rom: Rom? get() = null
    val app: LauncherApp? get() = null

    data class Game(override val rom: Rom) : ShelfEntry {
        override val key: String get() = rom.libraryKey
        override val lastAt: Long get() = PlayLog.lastAt(rom)
        override val place: String get() = rom.preferenceKey
    }

    data class App(override val app: LauncherApp, override val lastAt: Long) : ShelfEntry {
        override val key: String = "app:${app.key}"
    }
}
