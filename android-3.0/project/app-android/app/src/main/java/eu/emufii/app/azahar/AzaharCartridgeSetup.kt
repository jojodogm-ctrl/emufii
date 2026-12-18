package eu.emufii.app.azahar

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import eu.emufii.app.netplay.NetplayLabels
import eu.emufii.app.netplay.NetplayUi
import java.text.Normalizer
import java.util.Locale

data class AzaharCartridge(val titleId: String, val filename: String) {
    internal val searchTerms: List<String>
        get() = listOfNotNull(localTitles[titleId], "Mario Kart 7")

    internal fun matchesTitle(text: CharSequence?): Boolean =
        text != null && searchTerms.any { comparableTitle(it) == comparableTitle(text.toString()) }

    internal fun matchesDetails(id: CharSequence?, file: CharSequence?): Boolean =
        id?.endsWith(" $titleId", ignoreCase = true) == true && file?.endsWith(" $filename") == true

    companion object {
        // MK7 initializes Download Play when hosting a local group, even with a copy on each system.
        private val marioKartTitles = setOf(
            "0004000000030600", "0004000000030700", "0004000000030800",
            "0004000000030A00", "000400000008B400", "000400000008B500",
        )
        private val localTitles = mapOf(
            "0004000000030600" to "マリオカート7",
            "0004000000030A00" to "마리오 카트 7",
            "000400000008B400" to "瑪利歐賽車7",
            "000400000008B500" to "马力欧卡丁车7",
        )
        private val cartridgeExtensions = setOf("3ds", "cci")

        internal fun forGame(titleId: String?, filename: String?): AzaharCartridge? {
            val id = titleId?.uppercase(Locale.ROOT) ?: return null
            val file = filename ?: return null
            if (id !in marioKartTitles || file.substringAfterLast('.', "").lowercase(Locale.ROOT) !in cartridgeExtensions) {
                return null
            }
            return AzaharCartridge(id, file)
        }

        private fun comparableTitle(text: String): String =
            Normalizer.normalize(text.replace("™", "").replace("®", ""), Normalizer.Form.NFKC)
                .filter { it.isLetterOrDigit() }
                .lowercase(Locale.ROOT)
    }
}

internal class AzaharCartridgeSetup(private val service: AccessibilityService) {
    private class Search(val plan: NetplayPlan, context: Context) {
        private val pkg = checkNotNull(plan.targetPackage)
        val insertLabels by lazy { NetplayLabels.of(context, pkg, INSERT_LABEL) }
        val ejectLabels by lazy { NetplayLabels.of(context, pkg, EJECT_LABEL) }
        var queryIndex = 0
        var cardIndex = 0
        var detailsRequested = false
        var insertionRequested = false
        var verified = false
        var ready = false
        var nextReadAt = 0L
    }

    private var search: Search? = null

    fun pending(plan: NetplayPlan): Boolean =
        plan.azaharCartridge != null && search?.let { it.plan === plan && it.ready } != true

    private fun searchFor(plan: NetplayPlan): Search =
        search?.takeIf { it.plan === plan } ?: Search(plan, service).also { search = it }

    fun step(root: AccessibilityNodeInfo, pkg: String, plan: NetplayPlan): Boolean {
        val cartridge = checkNotNull(plan.azaharCartridge)
        val attempt = searchFor(plan)
        if (SystemClock.uptimeMillis() < attempt.nextReadAt) return false

        val details = root.node(pkg, GAME_ID)
        if (details != null) return inspect(root, pkg, cartridge, details, attempt)
        if (attempt.verified) {
            attempt.ready = true
            return true
        }

        val sheet = root.node(pkg, "design_bottom_sheet")
        if (sheet != null && multiplayerControls.any { sheet.node(pkg, it) != null }) {
            return attempt.after(dismissSheet(root, pkg))
        }

        val field = root.node(pkg, SEARCH_TEXT)
        if (field == null) {
            return attempt.after(root.node(pkg, SEARCH_TAB)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
        }

        val query = cartridge.searchTerms[attempt.queryIndex]
        if (field.text?.toString() != query) {
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, query)
            }
            return attempt.after(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args))
        }
        val selectedFilter = root.node(pkg, FILTERS)?.let { chips ->
            (0 until chips.childCount).firstNotNullOfOrNull { chips.getChild(it)?.takeIf { chip -> chip.isChecked } }
        }
        if (selectedFilter != null) {
            return attempt.after(selectedFilter.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        }

        val grid = root.node(pkg, SEARCH_GRID) ?: return false
        val cards = grid.nodes(pkg, GAME_CARD).filter { card ->
            card.isVisibleToUser && cartridge.matchesTitle(card.node(pkg, GAME_TITLE)?.text)
        }
        val card = cards.getOrNull(attempt.cardIndex)
        if (card != null) {
            val opened = card.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
            if (opened) attempt.detailsRequested = true
            return attempt.after(opened)
        }
        if (attempt.insertionRequested) return false
        if (grid.isScrollable && grid.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
            attempt.cardIndex = 0
            return attempt.after(true)
        }
        if (attempt.queryIndex + 1 < cartridge.searchTerms.size) {
            attempt.queryIndex++
            attempt.cardIndex = 0
            return true
        }
        return false
    }

    private fun inspect(
        root: AccessibilityNodeInfo,
        pkg: String,
        cartridge: AzaharCartridge,
        titleId: AccessibilityNodeInfo,
        attempt: Search,
    ): Boolean {
        val file = root.node(pkg, GAME_FILE)?.text ?: return false
        if (!attempt.detailsRequested || !cartridge.matchesDetails(titleId.text, file)) {
            if (!dismissSheet(root, pkg)) return false
            if (attempt.detailsRequested && !attempt.insertionRequested) attempt.cardIndex++
            attempt.detailsRequested = false
            return attempt.after(true)
        }
        val button = root.node(pkg, INSERT_BUTTON) ?: return false
        val label = button.text?.toString()?.trim()
        if (attempt.ejectLabels.any { it.equals(label, ignoreCase = true) }) {
            if (!dismissSheet(root, pkg)) return false
            attempt.verified = true
            return attempt.after(true)
        }
        if (attempt.insertionRequested || attempt.insertLabels.none { it.equals(label, ignoreCase = true) }) return false

        button.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
        val clicked = button.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        if (clicked) attempt.insertionRequested = true
        return attempt.after(clicked)
    }

    private fun dismissSheet(root: AccessibilityNodeInfo, pkg: String): Boolean {
        if (root.node(pkg, "design_bottom_sheet")?.performAction(AccessibilityNodeInfo.ACTION_DISMISS) == true ||
            root.node(pkg, "touch_outside")?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        ) return true

        val active = service.rootInActiveWindow ?: return false
        val sameWindow = active.windowId == root.windowId && active.packageName?.toString() == pkg
        active.recycle()
        return sameWindow && service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
    }

    private fun Search.after(changed: Boolean): Boolean {
        if (changed) nextReadAt = SystemClock.uptimeMillis() + SETTLE_MS
        return changed
    }

    private fun AccessibilityNodeInfo.nodes(pkg: String, id: String): List<AccessibilityNodeInfo> =
        findAccessibilityNodeInfosByViewId(NetplayUi.id(pkg, id)).orEmpty()

    private fun AccessibilityNodeInfo.node(pkg: String, id: String): AccessibilityNodeInfo? =
        nodes(pkg, id).firstOrNull()

    companion object {
        private const val SEARCH_TAB = "searchFragment"
        private const val SEARCH_TEXT = "search_text"
        private const val SEARCH_GRID = "grid_games_search"
        private const val FILTERS = "chip_group"
        private const val GAME_CARD = "card_game"
        private const val GAME_TITLE = "text_game_title"
        private const val GAME_ID = "about_game_id"
        private const val GAME_FILE = "about_game_filename"
        private const val INSERT_BUTTON = "insert_cartridge_button"
        private const val INSERT_LABEL = "game_context_insert"
        private const val EJECT_LABEL = "game_context_eject"
        private const val SETTLE_MS = 500L
        private val multiplayerControls = listOf(NetplayUi.BTN_CONFIRM, NetplayUi.BTN_JOIN, NetplayUi.BTN_LEAVE)

        fun isSupported(context: Context, pkg: String): Boolean {
            val res = runCatching { context.packageManager.getResourcesForApplication(pkg) }.getOrNull() ?: return false
            return listOf(SEARCH_TAB, SEARCH_TEXT, SEARCH_GRID, GAME_CARD, GAME_TITLE, GAME_ID, GAME_FILE, INSERT_BUTTON)
                .all { res.getIdentifier(it, "id", pkg) != 0 } &&
                listOf(INSERT_LABEL, EJECT_LABEL).all { res.getIdentifier(it, "string", pkg) != 0 }
        }
    }
}
