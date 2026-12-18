package com.mpds.online

import java.io.Closeable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** Owns the real directory invitation -> authenticated gateway -> persistent
 * lobby chain. Call open/close on RoomGuestSession's round worker, not UI.
 * The UI may use closeAsync; the session worker must await cleanup before rejoin.
 */
internal class RoomGuestConnection private constructor(
    private val admissionOwner: RoomInvitation,
    val lobby: RoomGuestLobby
) : Closeable {
    internal fun requestLocalStop():Boolean=lobby.requestLocalStop()
    internal fun retainsLocalStop():Boolean=lobby.retainsLocalStop()
    fun closeAsync():CompletableFuture<Unit> {
        val local=requestLocalStop()
        val retain=local||retainsLocalStop()
        var earlyFailure:Exception?=null
        if(!retain)try { admissionOwner.close() } catch(e:Exception) { earlyFailure=e }
        // A revoke failure must not prevent the owned native
        // close from being attempted and joined. Native/save failure stays primary.
        return lobby.closeAsync().handle { _,error ->
            var failure:Throwable?=error?:earlyFailure
            if(error!=null&&earlyFailure!=null&&error!==earlyFailure)error.addSuppressed(earlyFailure!!)
            if(!retainsLocalStop())try { admissionOwner.close() } catch(e:Exception) {
                if(failure==null)failure=e else if(failure!==e)failure!!.addSuppressed(e)
            }
            failure?.let { throw java.util.concurrent.CompletionException(it) }
            Unit
        }
    }
    override fun close() { closeAsync().get(30,TimeUnit.SECONDS) }

    companion object {
        fun open(round:RoomGuestSession.Round, name:String,
                 startGame:(RoomGuestLobby.GameRequest)->RoomGuestLobby.GameHandle,
                 validateSave:(String,ByteArray)->Unit,
                 onChange:(RoomGuestLobby.Status)->Unit,
                 onDisconnected:(RoomDirectory.Player)->Unit,
                 onError:(String)->Unit,authorityCheckpoints:Boolean=false):RoomGuestConnection {
            round.checkCurrent()
            val owner=RoomInvitation({ if(round.isCancelled)null else round.snapshot })
            var channel:RoomLobbyChannel?=null
            var lobby:RoomGuestLobby?=null
            try {
                val admitted=owner.admit(round.launch.invitation,round.snapshot)
                round.checkCurrent()
                // Attach both sides before starting any network callbacks.
                val lane=RoomLobbyChannel.open(round,admitted,
                    onMessage={ lobby!!.receive(it) },
                    onClosed={ reason ->
                        // A lobby channel ending is not proof that the separate
                        // native control CLOSE finished. Keep its capability live.
                        val local=lobby?.requestLocalStop()==true
                        if(!local&&lobby?.retainsLocalStop()!=true)owner.close()
                        lobby?.transportClosed(reason)
                    },startImmediately=false)
                channel=lane
                val session=RoomGuestLobby(admitted,round.snapshot,lane,name,startGame,onChange,onError,
                    onDisconnected,validateSave,
                    authorityCheckpoints=round.launch.canOfferAuthorityCheckpoints(authorityCheckpoints,round.snapshot.settings.game),
                    checkpointFactory={binding,checkpointOwner,current,onClosed->
                        RoomCheckpointLane.open(round,admitted,binding,checkpointOwner,current,onClosed)
                    })
                lobby=session
                session.open();round.checkCurrent();lane.start()
                return RoomGuestConnection(owner,session)
            } catch(e:Exception) {
                // Startup still has one serial owner. Join the same lobby close;
                // a partially published native owner must not lose its routes first.
                try {
                    val local=lobby?.requestLocalStop()==true
                    if(!local&&lobby?.retainsLocalStop()!=true)owner.close()
                    lobby?.closeAsync()?.get(30,TimeUnit.SECONDS)
                } catch(cleanup:Exception) { if(cleanup!==e)e.addSuppressed(cleanup) }
                if(lobby?.retainsLocalStop()!=true) {
                    try { owner.close() } catch(cleanup:Exception) { if(cleanup!==e)e.addSuppressed(cleanup) }
                    try { channel?.close() } catch(cleanup:Exception) { if(cleanup!==e)e.addSuppressed(cleanup) }
                }
                throw e
            }
        }
    }
}
