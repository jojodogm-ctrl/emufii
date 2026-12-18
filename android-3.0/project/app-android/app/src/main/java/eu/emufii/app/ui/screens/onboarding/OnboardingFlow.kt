package eu.emufii.app.ui.screens.onboarding

import eu.emufii.app.library.Backend
import eu.emufii.app.library.Console

enum class OnbChapter { YOU, GAMES, ONLINE, DEVICE, END }

/** In walking order; [skippable] pages offer X "Later", which writes nothing and opens nothing. */
enum class OnbPage(val chapter: OnbChapter, val skippable: Boolean = true, val optional: Boolean = false) {
    WELCOME(OnbChapter.YOU, skippable = false),
    MODE(OnbChapter.YOU, skippable = false),
    SECOND(OnbChapter.YOU, optional = true),
    ACCOUNT(OnbChapter.YOU, skippable = false),
    NAME(OnbChapter.YOU, skippable = false),
    FOLDER(OnbChapter.GAMES),
    CONSOLES(OnbChapter.GAMES),
    ARTWORK(OnbChapter.GAMES, optional = true),
    LAUNCH(OnbChapter.GAMES),
    PSP(OnbChapter.ONLINE),
    PS2(OnbChapter.ONLINE),
    VPN(OnbChapter.ONLINE),
    BATTERY(OnbChapter.ONLINE, optional = true),
    FRIENDS(OnbChapter.ONLINE, optional = true),
    MIC(OnbChapter.ONLINE, optional = true),
    OVERLAY(OnbChapter.ONLINE, optional = true),
    HOME(OnbChapter.DEVICE, optional = true),
    LISTENER(OnbChapter.DEVICE, optional = true),
    BRIGHTNESS(OnbChapter.DEVICE, optional = true),
    LOOK(OnbChapter.DEVICE, optional = true),
    RA(OnbChapter.END, optional = true),
    DONE(OnbChapter.END, skippable = false),
}

/** [online] null: the player has not chosen yet. [onlineOnly]: Settings turning Emufii Online on for the first time. */
data class OnbInputs(
    val online: Boolean?,
    val hidden: Set<Console>,
    val voice: Boolean,
    val secondDisplay: Boolean,
    val onlineOnly: Boolean = false,
    val artworkOnly: Boolean = false,
)

object OnboardingFlow {
    private val ONLINE_ONLY = setOf(OnbPage.ACCOUNT, OnbPage.NAME, OnbPage.PSP, OnbPage.PS2, OnbPage.VPN, OnbPage.BATTERY, OnbPage.FRIENDS, OnbPage.MIC, OnbPage.OVERLAY, OnbPage.DONE)

    fun shown(i: OnbInputs): List<Console> = Console.entries.filter { it !in i.hidden }

    /** The launch mask covers every external emulator; the embedded consoles need no service. */
    fun launchPage(i: OnbInputs): Boolean = shown(i).any { it.backend != Backend.EMUFII && it.backend != Backend.NONE }

    /** The emulators whose multiplayer form the service fills, derived from the backend, never listed by hand. */
    fun driven(i: OnbInputs): List<Backend> = shown(i).map { it.backend }.filter { it.hasNetplay && it != Backend.EMUFII }.distinct()

    fun pages(i: OnbInputs): List<OnbPage> {
        if (i.artworkOnly) return listOf(OnbPage.ARTWORK)
        val online = i.online == true || i.onlineOnly
        return OnbPage.entries.filter { page ->
            if (i.onlineOnly && page !in ONLINE_ONLY) return@filter false
            if (!i.onlineOnly && i.online == null && page.ordinal > OnbPage.MODE.ordinal) return@filter false
            when (page) {
                OnbPage.WELCOME, OnbPage.MODE -> true
                OnbPage.ACCOUNT, OnbPage.NAME, OnbPage.VPN, OnbPage.BATTERY, OnbPage.FRIENDS -> online
                OnbPage.PSP -> online && Console.PSP !in i.hidden
                OnbPage.PS2 -> online && Console.PS2 !in i.hidden
                OnbPage.MIC, OnbPage.OVERLAY -> online && i.voice
                OnbPage.LAUNCH -> launchPage(i)
                OnbPage.SECOND -> i.secondDisplay
                else -> true
            }
        }
    }

    fun next(i: OnbInputs, at: OnbPage): OnbPage? = pages(i).firstOrNull { it.ordinal > at.ordinal }

    fun previous(i: OnbInputs, at: OnbPage): OnbPage? = pages(i).lastOrNull { it.ordinal < at.ordinal }

    /** A stored page that no longer applies gives the next one after its slot; past the end, the last one shown. */
    fun resume(i: OnbInputs, stored: OnbPage?): OnbPage {
        val list = pages(i)
        if (stored == null) return list.first()
        if (stored in list) return stored
        return list.firstOrNull { it.ordinal > stored.ordinal } ?: list.last()
    }

    fun parse(name: String?): OnbPage? = name?.let { n -> OnbPage.entries.firstOrNull { it.name == n } }
}
