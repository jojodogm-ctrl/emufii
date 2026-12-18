package com.mpds.online

import java.io.Closeable
import android.content.Context
import java.io.File
import java.io.InputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** Owns a fresh native service process while the lobby remains in the UI process.
 * onReady attaches rendering/audio; on attachment failure it must call the
 * provided abort function before draining any partially started renderer.
 * Its returned close must drain rendering/audio before returning. That contract
 * keeps native teardown from racing the frame owner.
 * MainActivity/process dispatch is responsible for providing that adapter.
 */
internal class RoomNativeGame private constructor(
    private val round:RoomGuestSession.Round,
    private val request:RoomGuestLobby.GameRequest
) : RoomGuestLobby.GameHandle {
    override val done=CompletableFuture<Unit>()
    @Volatile override var checkpointOwner:RoomCheckpointOwner?=null;private set
    private val closed=AtomicBoolean(false)
    private val localStopSupported = RoomHlePolicy.localStopSupported(request.admitted.room)
    // Private facts of this game owner, guarded by stopTransition. There is no
    // standalone stop helper whose instance could be attached to another owner.
    private enum class LocalAdmission { UNTRIED, FOREIGN, ADMITTED, BLOCKED }
    private var localOwnerTicket=0L
    private var localAdmission=LocalAdmission.UNTRIED
    private var localRoutesHeld=false
    private var localRoutesRetired=false
    private var localPhaseError:String?=null
    private var localGameError:String?=null
    private var retirementCompleted=false // this owner only; set after real close phases return
    private val stopTransition=Any()
    @Volatile private var localCloseRequested=false
    private val failure=AtomicReference<String?>(null)
    private val stopIntentFailure=AtomicReference<Exception?>(null)
    private val localStatusFailure=AtomicReference<Exception?>(null)
    private var localObservationArmed=false
    private var localObservationHandled=false
    private var handlePublished=false
    private val watcher=Executors.newSingleThreadScheduledExecutor { Thread(it,"emufii-round-watch").apply { isDaemon=true } }
    @Volatile private var ticket=0L
    private var assets:RoomAssetReceiver.Assets?=null
    private var files:RoomLaunchFiles?=null
    @Volatile private var network:RoomNativeNetwork?=null
    private var rendering:Closeable?=null
    @Volatile private var engine:Closeable?=null
    @Volatile private var booted=false
    private var startStage=RoomStartFailure.Stage.ENGINE

    private fun rememberLocalOwner(owner:Long) {
        check(owner>0&&!localRoutesRetired&&(localOwnerTicket==0L||localOwnerTicket==owner)) { "game-local-stop-owner" }
        localOwnerTicket=owner
    }
    private fun beginLocalIntent(owner:Long,signal:(Long)->Int):Boolean = synchronized(stopTransition) {
        check(localOwnerTicket==0L||localOwnerTicket==owner) { "game-local-stop-owner" }
        // A configured ticket can precede NDS ownership. Startup still uses the hard wake.
        if(!localStopSupported||!booted||owner<=0)return@synchronized false
        when(localAdmission) {
            LocalAdmission.ADMITTED -> return@synchronized !localRoutesRetired
            LocalAdmission.FOREIGN,LocalAdmission.BLOCKED -> return@synchronized false
            LocalAdmission.UNTRIED -> Unit
        }
        rememberLocalOwner(owner)
        // A throwing/refused invocation cannot become admission or permission
        // to revoke. Only its real result1 changes this fact to ADMITTED.
        localAdmission=LocalAdmission.BLOCKED
        val result=signal(owner)
        check(result<=1) { "game-local-stop-result" }
        if(result==1)localAdmission=LocalAdmission.ADMITTED
        else if(result==0)localAdmission=LocalAdmission.FOREIGN
        else retainLocalRefusal(owner,"game-local-stop-intent-refused")
        result==1
    }
    private fun retainsLocalRoutes(owner:Long):Boolean = synchronized(stopTransition) {
        owner>0&&owner==localOwnerTicket&&!localRoutesRetired&&
            (localRoutesHeld||localAdmission==LocalAdmission.ADMITTED)
    }
    private fun admittedLocalIntent(owner:Long):Boolean = synchronized(stopTransition) {
        owner>0&&owner==localOwnerTicket&&!localRoutesRetired&&localAdmission==LocalAdmission.ADMITTED
    }
    private fun heldWithoutLocalIntent(owner:Long):Boolean = synchronized(stopTransition) {
        owner>0&&owner==localOwnerTicket&&!localRoutesRetired&&localRoutesHeld&&localAdmission!=LocalAdmission.ADMITTED
    }
    private fun observeLocalNativeFailure(owner:Long,activeBinding:Boolean,reason:String) = synchronized(stopTransition) {
        rememberLocalOwner(owner);localRoutesHeld=true
        if(activeBinding) { if(localGameError==null)localGameError=reason }
        else { localAdmission=LocalAdmission.BLOCKED;if(localPhaseError==null)localPhaseError=reason }
    }
    private fun retainLocalRefusal(owner:Long,reason:String) = synchronized(stopTransition) {
        rememberLocalOwner(owner);localRoutesHeld=true
        if(localAdmission!=LocalAdmission.ADMITTED)localAdmission=LocalAdmission.BLOCKED
        if(localPhaseError==null)localPhaseError=reason
    }
    private fun requireLocalIntent(owner:Long) {
        check(owner>0&&owner==localOwnerTicket&&!localRoutesRetired&&localAdmission==LocalAdmission.ADMITTED) { "game-local-stop-owner" }
    }
    private fun recordLocalPhase(owner:Long,result:Int,proven:Boolean) = synchronized(stopTransition) {
        requireLocalIntent(owner)
        if(result== -2&&localGameError==null)localGameError="game-local-native-failed"
        if((!proven||(result!=1&&result!= -2))&&localPhaseError==null)localPhaseError="game-local-stop-native-failed"
    }
    private fun recordLocalDiagnostic(owner:Long,reason:String) = synchronized(stopTransition) {
        requireLocalIntent(owner);if(localGameError==null)localGameError=reason
    }
    private fun retireLocalRoutes(owner:Long) = synchronized(stopTransition) {
        requireLocalIntent(owner);localRoutesRetired=true
    }
    private fun localRetirementFailure():String? = synchronized(stopTransition) { localPhaseError }
    private fun localGameplayDiagnostic():String? = synchronized(stopTransition) { localGameError }
    private fun closeLocalNetwork() {
        // Main's generic RoomNativeNetwork has only close(). A local drain must
        // use an actual runtime implementation which preserves native control.
        when(val closing=network) {
            is RoomGameNetwork -> closing.closeAfterLocalStop()
            is RoomHostGameNetwork -> closing.closeAfterLocalStop()
            else -> error("game-local-network-owner-missing")
        }
    }
    companion object {
        /** Blocking startup on the round worker, not Android's UI/event thread. */
        fun start(context:Context,round:RoomGuestSession.Round,request:RoomGuestLobby.GameRequest,
                  privateRoot:File,localRom:(()->InputStream)?=null,
                  progress:(String)->Unit={},
                  onReady:(Int,()->Unit)->Closeable,
                  hostAssets:(()->RoomAssetReceiver.Assets)?=null,
                  hostNetwork:((Closeable,Long,(String)->Unit)->RoomNativeNetwork)?=null):RoomNativeGame {
            val owner=RoomNativeGame(round,request)
            try {
                request.bindNativeOwner(owner)
                round.bindNativeOwner(owner)
                owner.engine=RoomEngine.open(context.applicationContext) { owner.engine=it }
                owner.start(privateRoot,localRom,progress,onReady,hostAssets,hostNetwork)
                return owner
            } catch(error:Throwable) {
                // Code locations/types only: exception messages may contain
                // invitation material or private paths. Preserve the origin
                // before teardown replaces the native process.
                android.util.Log.w("Emufii-room", "Startup ${owner.startStage.code}: " +
                    error.javaClass.simpleName + " " + error.stackTrace.take(3).joinToString(" "))
                try { owner.close() } catch(cleanup:Throwable) { if(error!==cleanup)error.addSuppressed(cleanup) }
                throw RoomStartFailure(owner.startStage,error)
            }
        }
    }
    private fun current() {
        check(!closed.get()&&!localCloseRequested) { "game-closed" };round.checkCurrent();request.checkCurrent()
        check(failure.get()==null) { failure.get() ?: "game-failed" }
    }
    private fun fail(reason:String) {
        if(failure.compareAndSet(null,reason)) {
            // Only locally selected error codes, never throwable messages or
            // peer payloads: retain the first cause before carrier teardown.
            android.util.Log.w("Emufii-room", "Round stopped: $reason")
            checkpointOwner?.close()
            val active=ticket;val owner=engine;if(active>0&&owner!=null)runCatching { RoomEngine.nativeCloseRoomCarrier(active,owner) }
            done.completeExceptionally(IllegalStateException(reason))
        }
    }
    private fun await(future:CompletableFuture<Unit>,seconds:Long) {
        val end=System.nanoTime()+TimeUnit.SECONDS.toNanos(seconds)
        while(true) {
            current()
            if(System.nanoTime()>=end) {
                if(startStage==RoomStartFailure.Stage.NETWORK)
                    android.util.Log.w("Emufii-room","Network admission timeout: ${network?.readiness()}")
                error("game-start-timeout")
            }
            try { future.get(100,TimeUnit.MILLISECONDS);current();return }
            catch(_:TimeoutException) { /* recheck generation/cancellation */ }
        }
    }
    private fun start(root:File,localRom:(()->InputStream)?,progress:(String)->Unit,onReady:(Int,()->Unit)->Closeable,
        hostAssets:(()->RoomAssetReceiver.Assets)?,hostNetwork:((Closeable,Long,(String)->Unit)->RoomNativeNetwork)?) {
        current()
        watcher.scheduleWithFixedDelay({
            // Check and error dispatch share the short owner transition lock.
            // A stale pre-check cannot manufacture game-retired after local close.
            var notice:Pair<Boolean,String>?=null
            synchronized(stopTransition) {
                if(!closed.get()&&!localCloseRequested&&!retainsLocalRoutes(ticket)) {
                    try { current() } catch(_:Exception) { fail("game-retired");return@synchronized }
                    if(localObservationArmed&&!localObservationHandled)notice=observeLocalFailure()
                }
            }
            notice?.let { observed ->
                // All callbacks run outside the owner transition monitor. The
                // intent is already admitted before gameplay done can initiate Quit.
                retireObservedOwner(if(observed.first)observed.second else null)
            }
        },0,50,TimeUnit.MILLISECONDS)
        val admission=request.admitted;val room=admission.room
        startStage=RoomStartFailure.Stage.CARTRIDGE
        if(hostAssets==null)progress("cartridge")
        assets=hostAssets?.invoke() ?: RoomAssetReceiver.receive(round,admission,root,localRom)
        current();progress("preparation")
        startStage=RoomStartFailure.Stage.FILES
        files=RoomLaunchFiles.stage(admission,assets!!,request.names,request.emblems,
            request.personalSave,root,::current)
        current();progress("waiting-for-host")
        startStage=RoomStartFailure.Stage.BARRIER
        // The host releases after every guest committed its own cartridge, not elapsed time.
        await(request.startBarrier,300)
        startStage=RoomStartFailure.Stage.CONFIGURE
        val game=room["game"] as? String ?: "mpds"
        val gameId=listOf("nsmb","mkds","mpds","dkr","experimental").indexOf(game)
        require(gameId>=0)
        val boot=if(room["guestBoot"]=="download-play")2 else 0
        val seat=RoomInvitation.number(room["seat"]).toInt()
        val directory=files!!.directory
        val players=RoomInvitation.number(room["players"]).toInt()
        val ticks=RoomInvitation.number(room["bufferTicks"]).toInt()
        val rofRoom = RoomHlePolicy.controlTransport(room) == RoomHlePolicy.ControlTransport.ROF_TWO
        require(rofRoom == request.rofSourceLifecycle)
        val cartridge = requireNotNull(assets).manifest.single { it.kind == "rom" }
        ticket=if(rofRoom) {
            require(!request.dq9SourceLifecycle && !request.authorityCheckpoints && request.rowJournalLead == 0)
            RoomEngine.nativeConfigureRofSourceLifecycleRoom(players,seat,ticks,1,room["epoch"] as String,
                request.names[seat-1],room["romSha256"] as String,RoomInvitation.number(room["romBytes"]),request.personalSave!=null)
        } else if(request.dq9SourceLifecycle) {
            require(RoomHlePolicy.controlTransport(room)==RoomHlePolicy.ControlTransport.DQ9_TWO &&
                !request.authorityCheckpoints && request.rowJournalLead==0)
            RoomEngine.nativeConfigureDq9SourceLifecycleRoom(players,seat,ticks,1,room["epoch"] as String,
                request.names[seat-1],room["romSha256"] as String,RoomInvitation.number(room["romBytes"]),request.personalSave!=null)
        } else RoomEngine.nativeConfigureHleRoom(gameId,boot,players,seat,ticks,1,room["epoch"] as String,
            request.names[seat-1],if(game=="experimental")cartridge.sha256 else "",
            if(game=="experimental")cartridge.bytes else 0L,
            request.personalSave!=null,game in listOf("nsmb","mkds","mpds"),"","",
            RoomHlePolicy.adapterId(room["sdkAdapter"] as? String ?: "auto"), request.rowJournalLead,
            abmpDownloadDigest = RoomHlePolicy.abmpDownloadDigest(room))
        check(ticket>0) { "game-native-configuration" };current()
        startStage=RoomStartFailure.Stage.NETWORK
        require(!request.authorityCheckpoints||game in listOf("mkds","nsmb"))
        network=hostNetwork?.invoke(checkNotNull(engine),ticket,::fail) ?: RoomGameNetwork.open(round,admission,ticket,checkNotNull(engine),{reason->
            if(checkpointOwner?.retiring!=true)fail(reason)
        },if(request.authorityCheckpoints)RoomGameNetwork.CheckpointConfig("1")else null)
        await(network!!.ready,30);progress("starting")
        startStage=RoomStartFailure.Stage.BOOT
        check(RoomEngine.nativeBootRoom(ticket,directory.absolutePath)==1) { "game-native-boot" }
        booted=true
        if(request.authorityCheckpoints){
            val owner=RoomCheckpointOwner(admission.config,room,ticket,network as RoomGameNetwork,
                openReplacement={id,route,config->RoomGameNetwork.openRestoredSdk(round,admission,id,checkNotNull(engine),route,config,{reason->
                    // On a later restore this replacement becomes the source.
                    // Ignore only its intentional retirement, never a failure
                    // of the new connection that has not yet been promoted.
                    if(!(checkpointOwner?.retiring==true&&ticket==id))fail(reason)
                })},
                promote={id,replacement->ticket=id;network=replacement as RoomGameNetwork},
                current=::current,onFailure={fail("game-checkpoint-failed")},
                onNotice={state->current();GameLink.notices.checkpoint(state)})
            checkpointOwner=owner
            if(closed.get()){owner.close();current()}
        }
        startStage=RoomStartFailure.Stage.DISPLAY
        // A failed renderer attachment must wake a frame waiting on WM before
        // the UI adapter attempts to drain it. Normal retirement uses the same order.
        current();rendering=onReady(seat,::closeCarrier);current();progress("playing")
    }
    override fun armLocalFailureObservation() = synchronized(stopTransition) {
        check(round.hasLocalFailureOwner()) { "round-local-failure-owner" }
        handlePublished=true
        if(localStopSupported&&!closed.get()&&!localCloseRequested&&!localObservationHandled)localObservationArmed=true
    }
    // Called under stopTransition only after the active handle and done observer
    // were published. The pure query never enters the emulator/frame monitor.
    private fun observeLocalFailure():Pair<Boolean,String>? {
        val owner=engine?:return null
        val active=ticket;if(active<=0)return null
        val status=try { RoomEngine.nativeQueryLocalStopStatus(owner,active) }
            catch(e:Exception) {
                if(ticket!=active||engine!==owner||closed.get()||localCloseRequested)return null
                localStatusFailure.compareAndSet(null,e)
                return holdLocalFailure(active,false,"game-local-status-unavailable")
            } catch(e:LinkageError) {
                if(ticket!=active||engine!==owner||closed.get()||localCloseRequested)return null
                localStatusFailure.compareAndSet(null,IllegalStateException("game-local-status-unavailable",e))
                return holdLocalFailure(active,false,"game-local-status-unavailable")
            }
        // Checkpoint promotion can replace the volatile ticket without using this
        // monitor. Its obsolete status must never target that replacement owner.
        if(ticket!=active||engine!==owner||closed.get()||localCloseRequested)return null
        when(status and RoomWire.LOCAL_STATUS_SCOPE) {
            RoomWire.LOCAL_STATUS_NOT_LOCAL -> { localObservationArmed=false;return null }
            RoomWire.LOCAL_STATUS_STALE -> return holdLocalFailure(active,false,"game-local-status-stale")
        }
        val activeBinding=(status and RoomWire.LOCAL_STATUS_BINDING)==RoomWire.LOCAL_STATUS_ACTIVE&&
            (status and RoomWire.LOCAL_STATUS_RETAINED_REPORT)==0
        if(!activeBinding)return holdLocalFailure(active,false,"game-local-binding-unproven")
        if((status and (RoomWire.LOCAL_STATUS_FAILED or RoomWire.LOCAL_STATUS_CHANNEL_CLOSED))==0)return null
        return holdLocalFailure(active,true,"game-local-failure-observed")
    }
    private fun holdLocalFailure(active:Long,activeBinding:Boolean,reason:String):Pair<Boolean,String> {
        localObservationArmed=false;localObservationHandled=true
        observeLocalNativeFailure(active,activeBinding,reason)
        val admitted=activeBinding&&requestLocalStop()
        if(admitted)failure.compareAndSet(null,reason) // Observation, not the primary native cause.
        return Pair(admitted,reason)
    }
    // No frame/emulator monitor: only the existing ticket-scoped JNI intent.
    internal fun requestLocalStop():Boolean = synchronized(stopTransition) {
        if(closed.get())return@synchronized admittedLocalIntent(ticket)
        if(ticket<=0||engine==null)return@synchronized false // no JNI/intent before real configuration
        val owner=engine
        val admitted=try { beginLocalIntent(ticket) { if(owner==null)-1 else RoomEngine.nativeRequestSingleOwnerStop(owner,it) } }
            catch(e:Exception) {
                retainLocalRefusal(ticket,"game-local-stop-intent-failed")
                stopIntentFailure.compareAndSet(null,e)
                failure.compareAndSet(null,"game-local-stop-intent-failed");false
            } catch(e:LinkageError) {
                retainLocalRefusal(ticket,"game-local-stop-intent-failed")
                stopIntentFailure.compareAndSet(null,IllegalStateException("game-local-stop-intent-failed",e))
                failure.compareAndSet(null,"game-local-stop-intent-failed");false
            }
        if(admitted)localCloseRequested=true
        admitted&&retainsLocalRoutes(ticket)
    }
    internal fun retainsLocalStop():Boolean=retainsLocalRoutes(ticket)
    internal fun fullyRetired():Boolean=synchronized(stopTransition) { retirementCompleted }
    private fun closeCarrier() {
        var retain=false
        var publishReason:String?=null
        synchronized(stopTransition) {
            if(retainsLocalRoutes(ticket))return // already joining this exact local drain
            if(handlePublished&&!closed.get()) {
                val admitted=requestLocalStop()
                retain=admitted||retainsLocalRoutes(ticket)
                if(admitted) {
                    publishReason="game-renderer-closed"
                    recordLocalDiagnostic(ticket,publishReason!!)
                    failure.compareAndSet(null,publishReason)
                }
            }
        }
        if(retain) { retireObservedOwner(publishReason);return }
        // Before handle publication, startup alone owns serial cleanup and the
        // original renderer wake. A genuine broken/nonlocal carrier remains hard.
        checkpointOwner?.close()
        try { network?.close() }
        finally { val owner=engine;if(ticket>0&&owner!=null)runCatching { RoomEngine.nativeCloseRoomCarrier(ticket,owner) } }
    }
    private fun retireObservedOwner(reason:String?) {
        try { if(reason!=null)done.completeExceptionally(IllegalStateException(reason)) }
        finally {
            try { round.retireLocalFailure().whenComplete { _,error ->
                if(error!=null)android.util.Log.w("Emufii-room","Local retirement retained an error")
            } } catch(_:Exception) {
                android.util.Log.w("Emufii-room","Local retirement owner unavailable")
            }
        }
    }
    override fun close() {
        var drainFailure:Exception?=null
        val local=synchronized(stopTransition) {
            if(!closed.compareAndSet(false,true))return
            localCloseRequested=true
            try { beginLocalIntent(ticket) { val owner=engine;if(owner==null)-1 else RoomEngine.nativeRequestSingleOwnerStop(owner,it) } }
                catch(e:Exception) {
                    if(ticket>0)retainLocalRefusal(ticket,"game-local-stop-intent-failed")
                    drainFailure=e;false
                } catch(e:LinkageError) {
                    if(ticket>0)retainLocalRefusal(ticket,"game-local-stop-intent-failed")
                    drainFailure=IllegalStateException("game-local-stop-intent-failed",e);false
                }
        }
        watcher.shutdownNow()
        // Local-scope uncertainty/refusal must retain its routes and reservation.
        // Boolean false here is not permission for the foreign-scope hard-close.
        if(!local&&heldWithoutLocalIntent(ticket)) {
            stopIntentFailure.get()?.let { throw IllegalStateException("game-local-stop-intent-failed",it) }
            throw IllegalStateException(localRetirementFailure()?:"game-local-stop-intent-refused",drainFailure?:localStatusFailure.get())
        }
        val closingTicket=ticket
        val closingOwner=engine
        if(!local)closeCarrier() // genuine failures and all foreign scopes keep old wake
        try { rendering?.close() } catch(e:Exception) { if(drainFailure==null)drainFailure=e else if(drainFailure!==e)drainFailure!!.addSuppressed(e) }
        rendering=null
        var finalization:RoomEngine.LocalStopObservation?=null
        if(local) {
            val observed=RoomEngine.nativeFinishSingleOwnerStopObserved(checkNotNull(closingOwner),closingTicket)
            val proven=observed.finalizationReturned()
            recordLocalPhase(closingTicket,observed.result,proven)
            preserveLocalDiagnostic(closingTicket,observed)
            check(proven) { "game-local-finalization-unproven" }
            finalization=observed
            // An unsuccessful renderer drain is not authority to export/free.
            drainFailure?.let { throw it }
        }
        // Preserve raw cartridge memory outside cache before destroying its owner.
        // Failed export retains the files and any live native owner.
        if(booted) {
            val lostSave=round.onLostSave
            if(!localStopSupported && drainFailure==null && lostSave!=null)
                RoomEngine.exportGuestRoomSave(checkNotNull(closingOwner),lostSave)
            else RoomEngine.exportRoomSave()
            booted=false
        }
        // Service retirement owns native shutdown and confirms process death.
        // If that fails, keep private files and the reservation intact.
        if(local){
            val invocationId=checkNotNull(finalization).invocationId
            closeLocalNetwork()
            val retirement=RoomEngine.nativeFinishSingleOwnerStopObserved(checkNotNull(closingOwner),closingTicket,true,invocationId)
            val retired=retirement.carrierRetired(invocationId)
            recordLocalPhase(closingTicket,retirement.result,retired)
            preserveLocalDiagnostic(closingTicket,retirement)
            check(retired) { "game-local-carrier-retirement-unproven" }
            RoomEngine.expectObservedDisposal(checkNotNull(closingOwner),closingTicket,retirement)
            val disposal=RoomEngine.nativeDisposeLocalStopOwnerObserved(checkNotNull(closingOwner),closingTicket,invocationId)
            val disposed=disposal.ownerDisposed(invocationId)
            recordLocalPhase(closingTicket,disposal.result,disposed)
            preserveLocalDiagnostic(closingTicket,disposal)
            check(disposed) { "game-local-owner-disposal-unproven" }
            // This exact Lease waits for real Binder death without replaying
            // legacy Stop/Finish. Only its successful return discharges death.
            RoomEngine.closeAfterObservedDisposed(checkNotNull(closingOwner),closingTicket,disposal)
            engine=null
            retireLocalRoutes(closingTicket);closeCarrier()
        }
        else { engine?.close();engine=null }
        files?.close();files=null
        assets?.close();assets=null
        // fail() already preserves a gameplay error in done. A completed
        // teardown must not turn that old error into a retirement failure.
        stopIntentFailure.get()?.let { throw IllegalStateException("game-local-stop-intent-failed",it) }
        localRetirementFailure()?.let { throw IllegalStateException(it) }
        drainFailure?.let { throw it }
        // This is the actual owner worker boundary, after receipts, death, files
        // and every retirement-error guard; engine=null alone authorizes nothing.
        synchronized(stopTransition) { retirementCompleted=true }
        val diagnostic=localGameplayDiagnostic()
        if(diagnostic!=null)done.completeExceptionally(IllegalStateException(diagnostic))
        else done.complete(Unit)
    }
    private fun preserveLocalDiagnostic(owner:Long,observed:RoomEngine.LocalStopObservation) {
        if(observed.result== -2||(observed.status and (RoomWire.LOCAL_STATUS_FAILED or RoomWire.LOCAL_STATUS_CLEANUP_FAILED))!=0) {
            val reason="game-local-native-failed"
            recordLocalDiagnostic(owner,reason)
            failure.compareAndSet(null,reason)
            done.completeExceptionally(IllegalStateException(reason))
        }
    }
}
