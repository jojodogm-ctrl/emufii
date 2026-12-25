package eu.emufii.app.azahar

import eu.emufii.app.netplay.NetplayNames
import eu.emufii.app.R
import eu.emufii.app.dolphin.DolphinNetplayDriver
import eu.emufii.app.ps2.Ps2NetplayDriver
import eu.emufii.app.ps2.Ps2MemoryCardProvisioningDriver
import eu.emufii.app.ps2.Ps2ProvisioningAutomation
import eu.emufii.app.ps2.Ps2ProvisioningProgress
import eu.emufii.app.ps2.Ps2ProvisioningStore
import eu.emufii.app.ps2.Ps2Target
import eu.emufii.app.dolphin.DolphinTarget
import eu.emufii.app.netplay.NetplayLabels
import eu.emufii.app.netplay.NetplayTarget
import eu.emufii.app.netplay.NetplayUi
import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.KeyEvent
import eu.emufii.app.handoff.LaunchMaskBridge
import eu.emufii.app.handoff.LaunchMaskController

/** Drives Azahar and Eden netplay dialogs. Do not rename: Android stores the ComponentName of an enabled service. */
class AzaharNetplayService : AccessibilityService() {

    private var launchMask: LaunchMaskController? = null

    private var lastStepAt = 0L

    private var navClicks = 0
    private var navPlan: NetplayPlan? = null
    private var azaharLobbyOpened = false
    private var azaharFormOpened = false

    private val handler = Handler(Looper.getMainLooper())

    /** The pending re-read, so a new burst of events replaces it instead of piling on. */
    private var pendingLook: Runnable? = null
    private var refusedPlan: NetplayPlan? = null
    private var refusedClicks = 0

    private val store by lazy { PlanStore(this) }
    private val cartridgeSetup by lazy { AzaharCartridgeSetup(this) }
    private val ps2ProvisioningStore by lazy { Ps2ProvisioningStore(this) }

    private val ps2ProvisioningDriver by lazy {
        Ps2MemoryCardProvisioningDriver(
            this,
            { performGlobalAction(GLOBAL_ACTION_BACK) },
        ) { success, reason ->
            val plan = Ps2ProvisioningAutomation.plan.value
            if (success && plan != null) {
                Ps2ProvisioningAutomation.complete(this, plan, ps2ProvisioningStore)
            } else {
                Ps2ProvisioningAutomation.fail(
                    reason ?: "The global ARMSX2 configuration could not be verified.",
                    ps2ProvisioningStore,
                )
            }
            comeBackToEmufii()
        }
    }

    private val dolphinDriver by lazy {
        DolphinNetplayDriver(this) { success ->
            if (success) comeBackToEmufii()
        }
    }

    private val ps2Driver by lazy {
        Ps2NetplayDriver(
            this,
            { rootInActiveWindow },
            { performGlobalAction(GLOBAL_ACTION_BACK) }
        ) { success ->
            store.clear()
            if (success) comeBackToEmufii()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        eu.emufii.app.party.PartyGameStopper.service = this
        launchMask?.destroy()
        launchMask = LaunchMaskController(this).also { LaunchMaskBridge.controller = it }
        NetplayAutomation.restore(store)
        Ps2ProvisioningAutomation.restore(ps2ProvisioningStore)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        launchMask?.onWindowsChanged()
        val pkg = event?.packageName?.toString() ?: return
        if (DolphinTarget.owns(pkg)) {
            val plan = NetplayAutomation.plan.value ?: return
            val attempt = plan.dolphinAttempt ?: return
            val activity = if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                event.className?.toString()
            } else null
            if (plan.targetPackage != pkg || !attempt.event(event.eventTime, event.windowId, activity)) return
            if (attempt.stopped) {
                dolphinDriver.unsupportedScreen(plan)
                return
            }
        }
        if (System.currentTimeMillis() - lastStepAt < STEP_DEBOUNCE_MS) return
        stepNow(pkg)
    }

    private fun stepNow(pkg: String, looksLeft: Int = RECHECKS) {
        if (Ps2Target.owns(pkg) && Ps2ProvisioningAutomation.plan.value != null) {
            stepProvisioningNow(pkg, looksLeft)
            return
        }
        val plan = NetplayAutomation.plan.value ?: return
        if (plan.targetPackage != null && plan.targetPackage != pkg) return
        // The form is just sent: looked at too soon, the emulator has not had the time to get into the room.
        joining?.let { sent ->
            if (sent.plan !== plan) {
                handler.removeCallbacks(sent.expired)
                joining = null
            } else if (SystemClock.uptimeMillis() - sent.sentAt < JOIN_FIRST_LOOK_MS) {
                return
            }
        }
        val dolphin = DolphinTarget.owns(pkg)
        val ps2 = Ps2Target.owns(pkg)
        val target = if (dolphin || ps2) null else NetplayTarget.forPackage(pkg) ?: return
        val preparingCartridge = cartridgeSetup.pending(plan)
        if (preparingCartridge && NetplayAutomation.cartridgeSetupExpired()) {
            failCartridgeSetup(checkNotNull(plan.azaharCartridge))
            return
        }
        val root = if (target == NetplayTarget.AZAHAR) azaharWindow(pkg) else rootInActiveWindow ?: return
        val advanced = if (root == null) false else try {
            when {
                preparingCartridge -> {
                    NetplayAutomation.report(NetplayProgress.PreparingCartridge)
                    dismissUpdatePrompt(root, pkg) || cartridgeSetup.step(root, pkg, plan)
                }
                dolphin -> dolphinDriver.step(root, pkg, plan)
                ps2 -> ps2Driver.step(root, pkg, plan)
                else -> step(root, pkg, target!!, plan)
            }
        } catch (t: Throwable) {
            // A crash here would disable the accessibility service until the user re-enables it.
            Log.w(TAG, "netplay step failed", t)
            val cartridge = plan.azaharCartridge
            if (preparingCartridge && cartridge != null) {
                failCartridgeSetup(cartridge)
            } else if (dolphin) {
                dolphinDriver.unsupportedScreen(plan)
            } else {
                NetplayAutomation.report(
                    NetplayProgress.Failed(getString(R.string.azahar_automation_stopped, "${plan.ip}:${plan.port}"))
                )
            }
            false
        } finally {
            root.recycle()
        }
        if (advanced) lastStepAt = System.currentTimeMillis()
        pendingLook?.let { handler.removeCallbacks(it) }
        pendingLook = null
        // Progress refunds the budget, or long routes (PS2) stop halfway.
        val looksNext = if (advanced) RECHECKS else looksLeft - 1
        if ((looksNext > 0 || preparingCartridge) && NetplayAutomation.plan.value === plan) {
            val again = Runnable { if (NetplayAutomation.plan.value === plan) stepNow(pkg, looksNext) }
            pendingLook = again
            handler.postDelayed(again, RECHECK_MS)
        }
    }

    private fun azaharWindow(pkg: String): AccessibilityNodeInfo? {
        val active = rootInActiveWindow
        if (active?.packageName?.toString() == pkg) return active
        active?.recycle()
        val displays = windowsOnAllDisplays
        for (index in 0 until displays.size()) {
            for (window in displays.valueAt(index)) {
                if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
                val root = window.root ?: continue
                if (root.packageName?.toString() == pkg) return root
                root.recycle()
            }
        }
        return null
    }

    private fun failCartridgeSetup(cartridge: AzaharCartridge) {
        Log.w(TAG, "could not verify the Azahar cartridge for ${cartridge.titleId}")
        store.clear()
        NetplayAutomation.report(NetplayProgress.Failed(getString(R.string.azahar_cartridge_failed, cartridge.filename)))
        comeBackToEmufii()
    }

    private fun stepProvisioningNow(pkg: String, looksLeft: Int) {
        if (Ps2ProvisioningAutomation.expireIfNeeded(ps2ProvisioningStore)) {
            comeBackToEmufii()
            return
        }
        val plan = Ps2ProvisioningAutomation.plan.value ?: return
        if (!Ps2Target.owns(pkg)) return
        val root = rootInActiveWindow
        if (root == null) {
            if (looksLeft > 1) {
                val again = Runnable { stepProvisioningNow(pkg, looksLeft - 1) }
                pendingLook = again
                handler.postDelayed(again, RECHECK_MS)
            }
            return
        }
        val advanced = try {
            ps2ProvisioningDriver.step(root, plan)
        } catch (t: Throwable) {
            Log.w(TAG, "PS2 provisioning step failed", t)
            Ps2ProvisioningAutomation.fail(
                t.message ?: "The ARMSX2 screen could not be read.",
                ps2ProvisioningStore,
            )
            comeBackToEmufii()
            false
        } finally {
            root.recycle()
        }
        if (advanced) lastStepAt = System.currentTimeMillis()
        pendingLook?.let(handler::removeCallbacks)
        pendingLook = null
        val looksNext = if (advanced) RECHECKS else looksLeft - 1
        if (looksNext > 0 && Ps2ProvisioningAutomation.plan.value != null) {
            val again = Runnable { stepProvisioningNow(pkg, looksNext) }
            pendingLook = again
            handler.postDelayed(again, RECHECK_MS)
        }
    }

    private fun step(
        root: AccessibilityNodeInfo,
        pkg: String,
        target: NetplayTarget,
        plan: NetplayPlan
    ): Boolean {
        if (navPlan !== plan) {
            navPlan = plan
            navClicks = 0
            azaharLobbyOpened = false
            azaharFormOpened = false
        }
        val azahar = target == NetplayTarget.AZAHAR
        if (azahar && !azaharFormOpened && root.findAnywhere(pkg, NetplayUi.BTN_CONFIRM) != null) {
            return dismissAzaharLobby(root, pkg)
        }

        // 3. Room form is up.
        val ipField = root.findById(pkg, NetplayUi.IP_ADDRESS)
        // Eden leaves the form up when the room did not answer: filled and sent again, it failed again, for ever.
        if (ipField != null && joining != null) return notJoined(pkg)
        if (ipField != null) {
            Log.d(TAG, "filling room form as ${plan.role}")
            NetplayAutomation.report(NetplayProgress.FillingForm)
            val wrote = ipField.fillText(plan.ip)
            val port = plan.port.toString()
            val portSet = root.findAnywhere(pkg, NetplayUi.IP_PORT)?.let { it.text?.toString() == port || it.fillText(port) } == true
            // Both roles. On Azahar only over its default: a nickname the player chose stays.
            plan.username?.let { name ->
                root.findAnywhere(pkg, NetplayUi.USERNAME)?.let { field ->
                    val current = if (field.isShowingHintText) null else field.text?.toString()
                    if (!plan.usernameOverDefaultOnly || NetplayNames.isDefaultUsername(current)) {
                        field.fillText(name)
                    }
                }
            }
            plan.password?.let { root.findAnywhere(pkg, NetplayUi.PASSWORD)?.fillText(it) }
            if (plan.role == NetplayPlan.Role.Host) {
                plan.roomName?.let { root.findAnywhere(pkg, NetplayUi.ROOM_NAME)?.fillText(it) }
                plan.preferredGame?.let { game ->
                    NetplayUi.PREFERRED_GAME_IDS
                        .firstNotNullOfOrNull { root.findAnywhere(pkg, it) }
                        ?.fillText(game)
                }
            }

            // ACTION_SET_TEXT returns false on a node that won't take it.
            if (!wrote || (azahar && !portSet)) {
                Log.w(TAG, "could not fill the room endpoint (role=${plan.role})")
                NetplayAutomation.report(
                    NetplayProgress.Failed(getString(R.string.azahar_automation_stopped, "${plan.ip}:${plan.port}"))
                )
                store.clear()
                return true
            }

            // Not findById: OK is often below the fold and the visible-only lookup misses it.
            val confirm = root.findAnywhere(pkg, NetplayUi.BTN_CONFIRM)
            confirm?.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
            if (confirm == null) {
                NetplayAutomation.report(
                    NetplayProgress.Failed(getString(R.string.azahar_fields_filled))
                )
                store.clear()
                return true
            }
            NetplayAutomation.report(NetplayProgress.Confirming)
            // Eden's OK reports enabled and clickable and still ignores the action.
            if (!confirm.performClick()) {
                NetplayAutomation.report(
                    NetplayProgress.Failed(getString(R.string.azahar_fields_filled))
                )
                store.clear()
                return true
            }
            store.clear()
            awaitJoin(pkg, target, plan)
            return true
        }

        // Azahar's update prompt sits over every screen until answered.
        if (dismissUpdatePrompt(root, pkg)) return true

        // The emulator kept running and still sits in a room, this session's or the last one's: its panel offers
        // neither Join nor Create, and the setup waited on it for ever.
        val azaharLobby = if (azahar) root.findById(pkg, NetplayUi.AZAHAR_ROOM_LIST) else null
        val leave = if (azahar) root.findAnywhere(pkg, NetplayUi.BTN_LEAVE) else root.findById(pkg, NetplayUi.BTN_LEAVE)
        if (azaharLobby != null || leave != null) {
            val here = if (azahar) {
                val roomName = azaharLobby?.findAnywhere(pkg, NetplayUi.AZAHAR_ROOM_ROW)?.text?.toString()
                when (plan.azaharRoomAction(roomName, azaharLobbyOpened, joining != null)) {
                    AzaharRoomAction.Refresh -> return dismissAzaharLobby(root, pkg)
                    AzaharRoomAction.Ready -> true
                    AzaharRoomAction.Wait -> return notJoined(pkg, canRetry = false)
                    AzaharRoomAction.Leave -> false
                }
            } else {
                plan.password?.takeIf { it.isNotBlank() }
                    ?.let { code -> root.findAccessibilityNodeInfosByText("Emufii $code").isNotEmpty() } == true
            }
            // Only a panel seen after this setup sent the form is trusted: Eden keeps showing a room it lost.
            if (here && (azahar || joining != null)) {
                Log.d(TAG, "$pkg is in this session's room")
                store.clear()
                joinSettled(null, plan.azaharLaunch)
                return true
            }
            if (leave == null) return false
            Log.d(TAG, "leaving the room $pkg is still in")
            leave.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
            return leave.performClick()
        }

        val sheetUp = SHEET_BUTTONS.any { root.findById(pkg, it) != null }
        // Join and Create again after the form was sent: Eden is not in the room.
        if (sheetUp && joining != null) return notJoined(pkg)
        if (sheetUp) {
            val modeId =
                if (plan.role == NetplayPlan.Role.Host) NetplayUi.BTN_CREATE else NetplayUi.BTN_JOIN
            val modeNode = root.findAnywhere(pkg, modeId)
            if (modeNode != null) {
                Log.d(TAG, "role=${plan.role} → clicking $modeId")
                NetplayAutomation.report(NetplayProgress.ChoosingMode)
                modeNode.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
                if (modeNode.performClick()) {
                    if (azahar) azaharFormOpened = true
                    return true
                }
                // A sheet still sliding up refuses the click; retry rather than give up.
                if (refusedPlan !== plan) {
                    refusedPlan = plan
                    refusedClicks = 0
                }
                if (++refusedClicks < MAX_REFUSED_CLICKS) {
                    Log.d(TAG, "$modeId refused the click, looking again ($refusedClicks)")
                    return false
                }
                Log.w(TAG, "$modeId refused the click (role=${plan.role})")
            } else {
                Log.w(TAG, "multiplayer sheet up but $modeId absent (role=${plan.role})")
            }
            NetplayAutomation.report(
                NetplayProgress.Failed(
                    getString(R.string.azahar_automation_stopped, "${plan.ip}:${plan.port}")
                )
            )
            store.clear()
            return true
        }

        if (navClicks >= MAX_NAV_CLICKS) return false

        target.inGameMenuId?.let { menuId ->
            root.findById(pkg, menuId)?.let {
                NetplayAutomation.report(NetplayProgress.OpeningMenu)
                navClicks++
                if (it.performClick() && azahar) azaharLobbyOpened = true
                return true
            }
        }

        val listId = (listOfNotNull(target.homeListId) + target.extraListIds)
            .firstOrNull { root.findById(pkg, it) != null }
        if (listId != null) {
            val labels = NetplayLabels.MULTIPLAYER_STRINGS
                .flatMap { NetplayLabels.of(this, pkg, it) }
                .map { it.trim().lowercase() }
            if (labels.isEmpty()) {
                Log.w(TAG, "no multiplayer label in $pkg's resources to match a card on")
                return false
            }
            val titles = NetplayUi.ROW_TITLE_IDS.flatMap { id ->
                root.findAccessibilityNodeInfosByViewId(NetplayUi.id(pkg, id)).orEmpty()
            }
            val card = titles.firstOrNull { node ->
                node.text?.toString()?.trim()?.lowercase() in labels
            }
            if (card != null) {
                Log.d(TAG, "opening the '${card.text}' card in $pkg")
                NetplayAutomation.report(NetplayProgress.OpeningMenu)
                navClicks++
                card.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
                if (card.performClick() && azahar) azaharLobbyOpened = true
                return true
            }
            val list = root.findById(pkg, listId)
            if (list != null && list.isScrollable) {
                navClicks++
                if (list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                    Log.d(TAG, "multiplayer card not in view, scrolling the settings list")
                    return true
                }
            }
            Log.w(
                TAG,
                "no card matching $labels; saw " + titles.map { it.text }
            )
            return false
        }

        val settingsEntries = listOfNotNull(target.homeNavId) + target.homeSettingsButtonIds
        for (entryId in settingsEntries) {
            root.findById(pkg, entryId)?.let {
                Log.d(TAG, "opening $pkg's settings via $entryId")
                NetplayAutomation.report(NetplayProgress.OpeningMenu)
                navClicks++
                it.performClick()
                return true
            }
        }

        return false
    }

    private fun dismissAzaharLobby(root: AccessibilityNodeInfo, pkg: String): Boolean {
        if (root.findAnywhere(pkg, "design_bottom_sheet")
                ?.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_DISMISS.id) == true
        ) return true
        val active = rootInActiveWindow ?: return false
        val sameWindow = active.windowId == root.windowId && active.packageName?.toString() == pkg
        active.recycle()
        return sameWindow && performGlobalAction(GLOBAL_ACTION_BACK)
    }

    private class Joining(val plan: NetplayPlan, val sentAt: Long, val failure: String, val expired: Runnable)

    private var joining: Joining? = null

    private fun awaitJoin(pkg: String, target: NetplayTarget, plan: NetplayPlan) {
        joining?.let { handler.removeCallbacks(it.expired) }
        joining = null
        val azahar = target == NetplayTarget.AZAHAR
        if (!azahar && (target != NetplayTarget.EDEN || plan.role != NetplayPlan.Role.Guest)) {
            NetplayAutomation.report(NetplayProgress.Done)
            comeBackToEmufii()
            return
        }
        if (azahar) navClicks = 0
        val failure = if (azahar) getString(R.string.azahar_room_unconfirmed, "${plan.ip}:${plan.port}")
        else getString(R.string.netplay_join_no_answer)
        val expired = Runnable {
            if (joining?.plan !== plan) return@Runnable
            if (NetplayAutomation.plan.value !== plan) {
                joining = null
                return@Runnable
            }
            joinSettled(if (azahar) failure else null)
        }
        val sent = Joining(plan, SystemClock.uptimeMillis(), failure, expired)
        joining = sent
        handler.postDelayed(expired, JOIN_GIVE_UP_MS)
        handler.postDelayed({ if (joining === sent && NetplayAutomation.plan.value === plan) stepNow(pkg) }, JOIN_FIRST_LOOK_MS)
    }

    /** The form or the sheet is still there after the form was sent: failed once Eden's 5 s for an answer are up. */
    private fun notJoined(pkg: String, canRetry: Boolean = true): Boolean {
        val sent = joining ?: return false
        val waited = SystemClock.uptimeMillis() - sent.sentAt
        if (waited < JOIN_ANSWER_MS) {
            handler.postDelayed({ if (joining === sent && NetplayAutomation.plan.value === sent.plan) stepNow(pkg) }, JOIN_ANSWER_MS - waited)
            return true
        }
        val game = sent.plan.azaharLaunch
        if (canRetry && game != null && !game.retried && sent.plan.role == NetplayPlan.Role.Guest) {
            // A disconnected player's nickname can still be reserved on the relay for a few seconds.
            game.retried = true
            handler.removeCallbacks(sent.expired)
            joining = null
            return true
        }
        Log.d(TAG, "$pkg did not get into the room")
        joinSettled(sent.failure)
        return true
    }

    private fun joinSettled(reason: String?, game: AzaharLaunch? = null) {
        joining?.let { handler.removeCallbacks(it.expired) }
        joining = null
        if (game != null) {
            val plan = NetplayAutomation.plan.value ?: return
            if (plan.azaharLaunch !== game) return
            try {
                AzaharLauncher(this).launchJoinedGame(requireNotNull(plan.targetPackage), game)
                NetplayAutomation.report(NetplayProgress.Done)
                return
            } catch (error: Exception) {
                Log.w(TAG, "could not start the game after joining", error)
                NetplayAutomation.report(NetplayProgress.Failed(getString(R.string.err_launch)))
            }
        } else NetplayAutomation.report(if (reason == null) NetplayProgress.Done else NetplayProgress.Failed(reason))
        comeBackToEmufii()
    }

    private fun comeBackToEmufii() {
        val home = packageManager.getLaunchIntentForPackage(packageName) ?: return
        home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        handler.postDelayed({
            runCatching { startActivity(home) }
                .onFailure { Log.w(TAG, "could not bring Emufii back", it) }
        }, COME_BACK_MS)
    }

    private fun AccessibilityNodeInfo.findById(pkg: String, id: String): AccessibilityNodeInfo? =
        findAllById(pkg, id).firstOrNull()

    private fun AccessibilityNodeInfo.findAnywhere(pkg: String, id: String): AccessibilityNodeInfo? =
        findAccessibilityNodeInfosByViewId(NetplayUi.id(pkg, id))?.firstOrNull()

    private fun AccessibilityNodeInfo.findAllById(pkg: String, id: String): List<AccessibilityNodeInfo> =
        findAccessibilityNodeInfosByViewId(NetplayUi.id(pkg, id))
            ?.filter { it.isVisibleToUser }
            .orEmpty()

    private val updateTitles = HashMap<String, List<String>>()

    /** The dialog is recognised by Azahar's own title, in every language it ships. */
    private fun dismissUpdatePrompt(root: AccessibilityNodeInfo, pkg: String): Boolean {
        val titles = updateTitles.getOrPut(pkg) {
            NetplayLabels.of(this, pkg, NetplayLabels.UPDATE_AVAILABLE)
        }
        if (titles.none { root.findAccessibilityNodeInfosByText(it).isNotEmpty() } && !rfUpdatePrompt(root, pkg)) return false
        val cancel = root.findAccessibilityNodeInfosByViewId(DIALOG_NEGATIVE).firstOrNull()
            ?: return false
        Log.d(TAG, "dismissing $pkg's update prompt")
        return cancel.performClick()
    }

    /** Azahar RF titles its prompt after the release. While it downloads, the negative button cancels the download. */
    private fun rfUpdatePrompt(root: AccessibilityNodeInfo, pkg: String): Boolean =
        pkg == AzaharPackage.RF && root.findAnywhere(pkg, RF_UPDATE_INSTALLED) != null &&
            root.findAnywhere(pkg, RF_UPDATE_PROGRESS) == null

    private fun AccessibilityNodeInfo.performClick(): Boolean {
        var node: AccessibilityNodeInfo? = this
        var hops = 0
        while (node != null && hops < MAX_ANCESTOR_HOPS) {
            if (node.isClickable) {
                return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            node = node.parent
            hops++
        }
        return false
    }

    /** Not named setText: a platform member of that name would win over the extension. */
    private fun AccessibilityNodeInfo.fillText(value: String): Boolean {
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        return performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    override fun onInterrupt() { launchMask?.interrupt() }

    override fun onKeyEvent(event: KeyEvent): Boolean = launchMask?.onKeyEvent(event) == true

    private fun disconnect() {
        if (NetplayAutomation.plan.value?.azaharLaunch != null) {
            NetplayAutomation.report(NetplayProgress.Failed(getString(R.string.netplay_automation_silent)))
        }
        if (eu.emufii.app.party.PartyGameStopper.service === this) eu.emufii.app.party.PartyGameStopper.service = null
        if (LaunchMaskBridge.controller === launchMask) LaunchMaskBridge.controller = null
        launchMask?.destroy()
        launchMask = null
    }

    override fun onUnbind(intent: Intent): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        // In-memory only: the service dies on process recycle, the stored plan must survive.
        NetplayAutomation.clear()
        Ps2ProvisioningAutomation.clear()
    }

    private companion object {
        const val TAG = "AzaharNetplay"
        const val STEP_DEBOUNCE_MS = 250L
        const val MAX_ANCESTOR_HOPS = 5

        val SHEET_BUTTONS = listOf(
            NetplayUi.BTN_LOBBY_BROWSER,
            NetplayUi.BTN_JOIN,
            NetplayUi.BTN_CREATE
        )

        const val MAX_NAV_CLICKS = 4

        const val RECHECK_MS = 500L

        /** An AlertDialog's negative button, "Cancel" on Azahar's update prompt. */
        const val DIALOG_NEGATIVE = "android:id/button2"

        const val RF_UPDATE_INSTALLED = "text_installed"
        const val RF_UPDATE_PROGRESS = "progress_download"

        /** Six looks at [RECHECK_MS]: three seconds for a sheet to finish rising. */
        const val MAX_REFUSED_CLICKS = 6
        const val RECHECKS = 6

        const val COME_BACK_MS = 1500L

        const val JOIN_FIRST_LOOK_MS = 1500L

        /** Eden gives a room 5 s to answer before it says it could not connect. */
        const val JOIN_ANSWER_MS = 6500L

        const val JOIN_GIVE_UP_MS = 15_000L
    }
}
