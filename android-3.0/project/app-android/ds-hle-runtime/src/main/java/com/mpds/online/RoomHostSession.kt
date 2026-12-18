package com.mpds.online

import android.content.Context
import eu.emufii.dshle.DsHleRuntime
import java.io.Closeable
import java.io.File
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Port of host-lobby/browser-host: signed outer/inner admissions, true SDK
 * server carriers, each guest's committed own cartridge, then the collective start barrier.
 * This owner never calls frame methods, creates a second NDS or uploads a ROM. */
internal class RoomHostSession(
    private val context:Context,
    private val registration:DsHleRuntime.HostRegistration,
    private val root:File,
    private val onStatus:(String,Boolean,Boolean)->Unit,
    private val onReady:(Int,()->Unit)->Closeable,
    private val onPlayers:(List<eu.emufii.dshle.DsRuntimePlayer>)->Unit = {}
) : Closeable {
    private val request=registration.request
    private val access=registration.access
    private val closed=AtomicBoolean(false)
    private val closeRequested=AtomicBoolean(false)
    private val worker=Executors.newSingleThreadScheduledExecutor {Thread(it,"hle-host-owner").apply {isDaemon=true}}
    private val gameWorker=Executors.newSingleThreadExecutor {Thread(it,"hle-host-game").apply {isDaemon=true}}
    // Every admitted guest opens its receiver immediately. A queued seat would
    // consume its handshake/start deadline before its server carrier existed.
    private val transfers=Executors.newFixedThreadPool(request.players-1) {Thread(it,"hle-host-transfer").apply {isDaemon=true}}
    private val termination=CompletableFuture<Unit>()
    private val pendingInput=java.util.concurrent.atomic.AtomicInteger()
    private val pendingInputBytes=java.util.concurrent.atomic.AtomicInteger()
    private val outerOwners=mutableListOf<RoomInvitation>()
    private val roundOwners=mutableListOf<RoomRoundAdmission>()
    private val outer=mutableListOf<RoomInvitation.Admission>()
    private val seats=mutableListOf<RoomInvitation.Admission>()
    private val channels=java.util.concurrent.ConcurrentHashMap<Int,RoomLobbyChannel>()
    private val names=MutableList(request.players) {if(it==0)request.playerName else ""}
    private val emblems=MutableList<String?>(request.players) {null}
    private val connected=mutableSetOf(1)
    private val hello=mutableMapOf<Int,Map<String,Any?>>()
    private val assets=RoomHostAssets(root,::ensure)
    @Volatile private var hostCartridge:RoomAssetReceiver.Assets?=null
    private var plan:DsHleRuntime.HostPlan?=null
    @Volatile private var round:RoomGuestSession.Round?=null
    @Volatile private var gameRequest:RoomGuestLobby.GameRequest?=null
    @Volatile private var game:RoomNativeGame?=null
    private var started=false
    private var phase="waiting"
    private var generation=0L
    @Volatile private var romSha:String?=null
    fun usesMpdsCartridge() = romSha in RoomHlePolicy.MPDS_CARTRIDGES
    // Non-null only while a personal-save round is collecting or has collected its saves.
    private var saves:RoomHostSaves?=null
    private val savesRequired get()=request.game=="experimental"&&request.guestBoot=="cartridge"
    /** Read by the UI before [start]: this cartridge asks every player, P1 included, for a personal save. */
    fun asksPlayerSaves()=savesRequired
    private val deliveriesOwned=java.util.concurrent.CopyOnWriteArrayList<CompletableFuture<*>>()
    private fun ensure(){check(!closed.get()&&!closeRequested.get()){"host-retired"}}
    private fun status(text:String,ready:Boolean=false,preparing:Boolean=false){
        try{onStatus(text,ready,preparing)}catch(_:Exception){}
    }
    /** Every close path, including an internal failure, reaches this same
     * result only after the native lease and local owners have retired. */
    fun onTermination(observer:(Throwable?)->Unit) {
        termination.whenComplete {_,error->observer(error)}
    }
    fun open() {worker.execute {try{prepare()}catch(error:Throwable){
        if(BuildConfig.DEBUG) {
            // Only fixed protocol error codes enter logcat, never capabilities,
            // paths, request bodies or exception stack traces.
            val code=error.message?.takeIf {it.length<=80&&it.matches(Regex("[a-z]+(?:-[a-z0-9]+)+"))}
            android.util.Log.e("EMUFII-DS-HLE","host-prepare: ${error.javaClass.simpleName}${code?.let {":$it"}.orEmpty()}")
        }
        fail(context.getString(R.string.hle_room_prepare_failed))
    }}}
    private fun prepare() {
        ensure();status(context.getString(R.string.hle_room_checking),preparing=true)
        val digest=MessageDigest.getInstance("SHA-256");var bytes=0L
        requireNotNull(context.contentResolver.openInputStream(request.romUri)).use {input->
            val chunk=ByteArray(65536)
            while(true){ensure();val n=input.read(chunk);if(n<0)break;bytes+=n
                check(bytes<=536870912){"host-rom-size"};digest.update(chunk,0,n)}
        }
        require(bytes>=512)
        val romHash=RoomInvitation.hex(digest.digest())
        romSha=romHash
        val prepared=access.prepare(romHash,bytes);ensure()
        require(prepared.generation in 1..1000000&&prepared.lobbyInvitations.size==request.players&&
            prepared.gameInvitations.size==request.players)
        plan=prepared
        val settings=RoomDirectory.Settings(RoomDirectory.Game.valueOf(request.game.uppercase(java.util.Locale.ROOT)),
            request.players,savesRequired,false,if(request.game=="experimental")romHash else null,
            if(request.game=="experimental")bytes else null,
            if(request.game=="experimental")if(request.guestBoot=="download-play")RoomDirectory.GuestBoot.DOWNLOAD_PLAY else RoomDirectory.GuestBoot.CARTRIDGE else null,
            request.sdkAdapter)
        for(index in 0 until request.players) {
            val snapshot=RoomDirectory.Snapshot(request.roomCode,index+1,1,settings,emptyList(),
                RoomDirectory.Phase.RUNNING,prepared.generation)
            val owner=RoomInvitation({if(!closed.get())snapshot else null})
            outerOwners.add(owner)
            val lobby=owner.admit(prepared.lobbyInvitations[index],snapshot)
            require(lobby.room["lobbyProtocol"] in listOf(1.0,2.0)&&lobby.room["shareAssets"]==true)
            outer.add(lobby)
            val roundOwner=RoomRoundAdmission(lobby,snapshot);roundOwners.add(roundOwner)
            val inner=roundOwner.admit(prepared.generation,files(prepared.gameInvitations[index]))
            seats.add(inner)
            val cartridge=RoomAssetManifest.entries(inner,host=index==0).single()
            require(cartridge.sha256==romHash && cartridge.bytes==bytes)
            if(index==0){status(context.getString(R.string.hle_room_preparing),preparing=true);hostCartridge=assets.stage(context,request.romUri,inner);ensure()}
        }
        val hostSnapshot=RoomDirectory.Snapshot(request.roomCode,1,1,settings,emptyList(),
            RoomDirectory.Phase.RUNNING,prepared.generation)
        val activeRound=RoomGuestSession.Round(hostSnapshot,RoomDirectory.Launch(prepared.generation,
            prepared.lobbyInvitations[0],1,1),null,hostCurrent={!closed.get()},hostTicket={route,seat,role,expiry->
                ensure();access.gatewayTicket(prepared.generation,route,seat,role,expiry).also {ensure()}
            },onLocalFailure=::retireLocalFailure)
        round=activeRound
        for(index in 1 until request.players) {
            val seat=index+1
            channels[seat]=RoomLobbyChannel.openHost(activeRound,outer[index],{message->
                val size=RoomJson.encode(message).toByteArray(Charsets.UTF_8).size
                if(!closed.get()) {
                    val count=pendingInput.incrementAndGet();val retained=pendingInputBytes.addAndGet(size)
                    if(count>64||retained>262144){pendingInput.decrementAndGet();pendingInputBytes.addAndGet(-size);fail("Salon surchargé.")}
                    else try {worker.execute {
                        try{if(!closed.get())receive(seat,message)}catch(_:Exception){fail("Protocole du salon interrompu.")}
                        finally{pendingInput.decrementAndGet();pendingInputBytes.addAndGet(-size)}
                    }}catch(_:Exception){pendingInput.decrementAndGet();pendingInputBytes.addAndGet(-size)}
                }
            },{if(!closed.get())fail("P$seat s’est déconnecté.")})
        }
        ensure();access.publish(prepared.generation);ensure()
        status(context.getString(R.string.hle_room_waiting_players))
        worker.scheduleWithFixedDelay({if(!closed.get()&&outer.any {!it.isCurrent()})fail("Le salon a expiré.")},1,1,TimeUnit.SECONDS)
    }
    private fun receive(seat:Int,message:Map<String,Any?>) {
        ensure()
        when(message["type"]) {
            "hello"->{
                require(phase=="waiting"&&message.keys.all {it in HELLO_FIELDS})
                val name=message["name"] as? String ?: error("host-name");RoomDirectory.name(name)
                require(request.game!="mpds"||name.length<=8)
                require(message["startBarrierProtocol"]==1.0&&message["profileProtocol"]==1.0)
                require(!savesRequired||message["saveProtocol"]==1.0){"host-save-protocol"}
                for(key in HELLO_FIELDS-setOf("type","name","emblem"))
                    require(!message.containsKey(key)||message[key]==1.0)
                val emblem=message["emblem"]
                require(emblem==null||emblem is String&&emblem.length==684&&
                    Base64.getDecoder().decode(emblem).size==512&&Base64.getEncoder().encodeToString(Base64.getDecoder().decode(emblem))==emblem)
                hello[seat]?.let {old->require(old.filterKeys {it!="name"}==message.filterKeys {it!="name"})}
                hello[seat]=message.toMap();names[seat-1]=name;emblems[seat-1]=emblem as? String;connected.add(seat)
                publishRoster()
                val ready = connected.size == request.players
                status(context.getString(if (ready) R.string.hle_room_ready else R.string.hle_room_waiting_players), ready)
            }
            "save-ready"->{
                val round=saves ?: error("host-save-round")
                require(phase=="saves-pending");round.accept(seat,message);publishReadiness()
                if(round.complete)proceed()
            }
            "diagnostic"->Unit
            "failed","ended"->fail("La partie a été interrompue par P$seat.")
            "stopped","stop-ready"->Unit
            else->error("host-lobby-message")
        }
    }
    private fun publishRoster() {
        onPlayers(names.mapIndexedNotNull { index, name ->
            if (index + 1 in connected) eu.emufii.dshle.DsRuntimePlayer(index + 1, name) else null
        })
        val value=mapOf("type" to "roster","generation" to generation,"phase" to phase,
            "roster" to names.mapIndexed {index,name->mapOf("seat" to index+1,"name" to name,"connected" to (index+1 in connected))},
            "askPlayerSaves" to savesRequired)
        channels.filterKeys {it in connected}.values.forEach {it.send(value).get(10,TimeUnit.SECONDS)}
    }
    private fun publishReadiness() {
        val value=saves!!.readiness()
        channels.values.forEach {it.send(value).get(10,TimeUnit.SECONDS)}
    }
    /** [hostSave] is P1's own cartridge save; it is only read when the cartridge asks for personal saves. */
    fun start(hostSave:ByteArray?=null) {
        val copy=hostSave?.copyOf()
        worker.execute {try{launch(copy)}catch(_:Throwable){fail("Démarrage de la partie impossible.")}finally{copy?.fill(0)}}
    }
    private fun launch(hostSave:ByteArray?) {
        ensure();require(!started&&connected.size==request.players&&plan!=null)
        require(request.game!="mpds"||request.playerName.length<=8)
        if (RoomHlePolicy.rowJournalLead(checkNotNull(round).snapshot.settings) != 0 &&
            (2..request.players).any { hello[it]?.get(RoomHlePolicy.ROW_JOURNAL_PROTOCOL) != 1.0 }) {
            fail("Ce salon exige le journal de jeu TEST sur les deux appareils.")
            return
        }
        val offersRofSourceLifecycle = RoomHlePolicy.offersRofSourceLifecycle(checkNotNull(round).snapshot.settings)
        if (offersRofSourceLifecycle &&
            hello[2]?.get(RoomHlePolicy.ROF_SOURCE_LIFECYCLE_PROTOCOL) != 1.0) {
            fail("L’essai Ring of Fates exige la même version TEST sur les deux appareils.")
            return
        }
        require(offersRofSourceLifecycle || hello.values.none { RoomHlePolicy.ROF_SOURCE_LIFECYCLE_PROTOCOL in it })
        started=true;generation=plan!!.generation
        if(!savesRequired) {proceed();return}
        // RoomGuestLobby accepts save-request only once the roster announced this generation as saves-pending.
        val round=RoomHostSaves(request.players,generation,romSha!!).also {saves=it}
        round.selectHost(hostSave)
        phase="saves-pending";status(context.getString(R.string.hle_room_selecting_saves));publishRoster()
        val ask=round.request()
        channels.values.forEach {it.send(ask).get(10,TimeUnit.SECONDS)}
        publishReadiness()
    }
    private fun proceed() {
        phase="starting";status(context.getString(R.string.hle_room_preparing),preparing=true);publishRoster()
        val activeRound=round!!
        val barrier=CompletableFuture<Unit>()
        val rowJournalLead = RoomHlePolicy.rowJournalLead(activeRound.snapshot.settings)
        val dq9SourceLifecycle=RoomHlePolicy.hostDq9SourceLifecycle(
            RoomHlePolicy.controlTransport(seats[0].room)==RoomHlePolicy.ControlTransport.DQ9_TWO,seats.map { it.room })
        val rofSourceLifecycle=RoomHlePolicy.hostRofSourceLifecycle(seats.map { it.room })
        require(rofSourceLifecycle == RoomHlePolicy.offersRofSourceLifecycle(activeRound.snapshot.settings))
        val nativeRequest=RoomGuestLobby.GameRequest(generation,seats[0],names.toList(),emblems.toList(),saves?.hostSave,
            barrier,AtomicBoolean(false),rowJournalLead = rowJournalLead,dq9SourceLifecycle = dq9SourceLifecycle,
            rofSourceLifecycle = rofSourceLifecycle)
        gameRequest=nativeRequest
        for(index in 1 until request.players) {
            val message=mapOf("type" to "prepare","generation" to generation,
                "files" to files(plan!!.gameInvitations[index]),"playerNames" to names.toList(),
                "playerEmblems" to emblems.toList(),"saveBinding" to saves?.binding,"startBarrier" to 1)
            val prepare = when {
                rofSourceLifecycle -> message + (RoomHlePolicy.ROF_SOURCE_LIFECYCLE_PROTOCOL to 1)
                dq9SourceLifecycle -> message + (RoomHlePolicy.DQ9_SOURCE_LIFECYCLE_PROTOCOL to 1)
                rowJournalLead != 0 -> message + (RoomHlePolicy.ROW_JOURNAL_LEAD to rowJournalLead)
                else -> message
            }
            channels.getValue(index+1).send(prepare).get(10,TimeUnit.SECONDS)
        }
        val deliveries=(1 until request.players).map {index->CompletableFuture.runAsync({
            assets.confirmGuestCartridge(activeRound,seats[index])
        },transfers)}
        deliveriesOwned.addAll(deliveries)
        CompletableFuture.allOf(*deliveries.toTypedArray()).whenComplete {_,error->
            if(error!=null){barrier.completeExceptionally(error);fail("Un invité n’a pas pu vérifier son jeu.")}
            else if(!closed.get())worker.execute {
                try {ensure();channels.values.forEach {it.send(mapOf("type" to "game-go","generation" to generation)).get(10,TimeUnit.SECONDS)}
                    barrier.complete(Unit);status(context.getString(R.string.hle_room_starting),preparing=true)
                    startNative(activeRound,nativeRequest)}
                catch(e:Exception){barrier.completeExceptionally(e);fail("Départ collectif interrompu.")}
            }
        }
    }
    private fun startNative(activeRound:RoomGuestSession.Round,nativeRequest:RoomGuestLobby.GameRequest) {
        // Match the production browser host: P1's boot/start-barrier budget
        // begins after all guests committed their own cartridge and received game-go.
        gameWorker.execute {
            try {
                ensure()
                val opened=RoomNativeGame.start(context,activeRound,nativeRequest,root,onReady=onReady,
                    hostAssets={ensure();checkNotNull(hostCartridge)},hostNetwork={engineOwner,ticket,onFailure->
                        RoomHostGameNetwork(activeRound,seats.toList(),ticket,engineOwner,nativeRequest.rowJournalLead != 0,
                            onFailure,enableDq9SourceLifecycle = nativeRequest.dq9SourceLifecycle,
                            enableRofSourceLifecycle = nativeRequest.rofSourceLifecycle).start()
                    })
                game=opened
                if(closed.get()){opened.close();game=null}
                else worker.execute {if(!closed.get()){phase="running";publishRoster();status(context.getString(R.string.hle_room_playing))}}
                opened.done.whenComplete {_,error->if(!closed.get())fail(if(error==null)"Partie terminée." else "Partie interrompue.")}
                if(!closed.get()&&!closeRequested.get())opened.armLocalFailureObservation()
            } catch(_:Throwable){if(!closed.get())fail("Le moteur n’a pas démarré.")}
        }
    }
    private fun fail(text:String){if(!closed.get()){status(text);closeAsync()}}
    private fun retireLocalFailure(owner:RoomGuestSession.Round):CompletableFuture<Unit> {
        if(round!==owner)return CompletableFuture<Unit>().also {
            it.completeExceptionally(IllegalStateException("host-local-failure-owner"))
        }
        status("Partie interrompue.")
        return closeAsync() // Quit, done and the watcher join this exact future.
    }
    fun closeAsync():CompletableFuture<Unit> {
        if(!closeRequested.compareAndSet(false,true))return termination
        val closingRequest=gameRequest
        val local=closingRequest?.requestLocalStop()==true
        val retain=local||closingRequest?.retainsLocalStop()==true
        fun revoke() {
            closed.set(true)
            round?.cancel();closingRequest?.cancel();channels.values.toList().forEach {it.close()}
            saves?.clear();transfers.shutdownNow();deliveriesOwned.forEach {it.cancel(true)}
        }
        // closed itself invalidates signed snapshot/hostCurrent callbacks.
        // Keep those exact routes live until native finish/export/retire returns.
        var earlyFailure:Throwable?=null
        if(!retain)try{revoke()}catch(e:Throwable){earlyFailure=e}
        gameWorker.execute {
            var failure:Throwable?=earlyFailure
            try{game?.close();game=null}catch(e:Throwable){if(failure==null)failure=e else if(failure!==e)failure!!.addSuppressed(e)}
            if(closingRequest?.retainsLocalStop()!=true)try{revoke()}
                catch(e:Throwable){if(failure==null)failure=e else if(failure!==e)failure!!.addSuppressed(e)}
            if(closingRequest?.nativeOwnerHeld()==true&&failure==null)failure=IllegalStateException("host-native-lease-held")
            worker.execute {
                if(closingRequest?.retainsLocalStop()!=true)try{check(transfers.awaitTermination(20,TimeUnit.SECONDS)){"host-transfers-held"}}
                catch(e:Throwable){if(failure==null)failure=e}
                // Preserve private launch files if native teardown is uncertain.
                if(failure==null)try{assets.close()}catch(e:Throwable){failure=e}
                if(closingRequest?.retainsLocalStop()!=true)try{roundOwners.forEach {it.close()};outerOwners.forEach {it.close()}}
                catch(e:Throwable){if(failure==null)failure=e}
                // Native retirement and private file cleanup are local facts.
                // A failed remote revoke expires remotely; it must not retain a
                // successfully released console, just as directory.leave does.
                if(closingRequest?.retainsLocalStop()!=true)runCatching {access.close()}
                worker.shutdownNow()
                if (BuildConfig.DEBUG && BuildConfig.TEST_HLE) {
                    val cause = failure?.let { generateSequence(it) { error -> error.cause }.last() }
                    val at = cause?.stackTrace?.firstOrNull()
                    android.util.Log.i("EmufiiRetire", "host closed=${failure==null} lease=${RoomEngine.hasReservedLease()} " +
                        "cause=${cause?.javaClass?.simpleName} site=${at?.className}.${at?.methodName}:${at?.lineNumber}")
                }
                if(failure==null)termination.complete(Unit) else termination.completeExceptionally(IllegalStateException("host-retirement-failed", failure))
            }
        }
        gameWorker.shutdown();return termination
    }
    override fun close(){closeAsync()}
    companion object {
        private val HELLO_FIELDS=setOf("type","name","emblem","profileProtocol","saveProtocol",
            "checkpointProtocol","authorityCheckpointProtocol","experimentalTrialProtocol",
            "startBarrierProtocol","stopIntentProtocol","assistProtocol",RoomHlePolicy.ROW_JOURNAL_PROTOCOL,
            RoomHlePolicy.ROF_SOURCE_LIFECYCLE_PROTOCOL)
        private fun files(invitation:String):Map<String,Any?> {
            require(invitation.startsWith(RoomInvitation.PREFIX)&&invitation.length<=30000)
            val text=Base64.getUrlDecoder().decode(invitation.substring(RoomInvitation.PREFIX.length)).toString(Charsets.UTF_8)
            require(text.startsWith("NIFI2-INVITE-1\n"))
            val envelope=RoomDirectory.parseStrictJson(text.substring(15)) as? Map<*,*> ?: error("host-invitation")
            require(envelope.keys==setOf("version","files")&&envelope["version"]==1.0)
            val values=envelope["files"] as? Map<*,*> ?: error("host-files")
            require(values.keys==setOf("room.json","client.json","capability.bin"))
            @Suppress("UNCHECKED_CAST")return values as Map<String,Any?>
        }
    }
}
