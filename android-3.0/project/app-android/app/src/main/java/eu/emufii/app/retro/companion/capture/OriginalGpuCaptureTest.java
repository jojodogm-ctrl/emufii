// SPDX-License-Identifier: GPL-3.0-only
package eu.emufii.app.retro.companion.capture;

import java.nio.ByteBuffer;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/** Opt-in TEST reader. No GPU/native call or resize runs in copyGalaxySpace/onDraw. */
public final class OriginalGpuCaptureTest implements AutoCloseable {
    public interface Backend {
        boolean request(long token,int profile,int ttlXfb);
        byte[] copy(long knownSequence);
        byte[] galaxySnapshot();
        void off();
    }
    private static final AtomicLong TOKENS=new AtomicLong();private static final int W=620,H=540;
    private static final class Scene {
        final long epoch,frame,gate;final boolean title;
        Scene(long epoch,long frame,long gate,boolean title){this.epoch=epoch;this.frame=frame;this.gate=gate;this.title=title;}
    }
    private static final class Picture {final int version;final byte[] rgba;Picture(int version,byte[] rgba){this.version=version;this.rgba=rgba;}}
    private final Backend backend;private final Executor executor,publication;private final ExecutorService owned;private final LongSupplier clock;
    private final AtomicBoolean busy=new AtomicBoolean(),closed=new AtomicBoolean(),publicationPending=new AtomicBoolean(),offPending=new AtomicBoolean();private final AtomicInteger versions=new AtomicInteger();
    private volatile boolean enabled;private volatile Scene scene=new Scene(-1,-1,0,false);private volatile Picture picture;
    private volatile long lastPoll=Long.MIN_VALUE;private volatile int status=-1;
    // Worker-owned fields; publication executor must be the same UI executor that calls observeGalaxy.
    private long lastRequest=Long.MIN_VALUE,requestedToken,knownSequence,afterGpuFrame;
    private Scene requestedScene;private boolean captureOn;private GpuCaptureCandidate original,pending;
    public OriginalGpuCaptureTest(Backend backend,boolean enabled,Executor publication){
        this.backend=backend;this.enabled=enabled;this.publication=publication;clock=System::nanoTime;
        owned=Executors.newSingleThreadExecutor(task->{Thread t=new Thread(task,"OriginalCaptureTEST");t.setDaemon(true);return t;});executor=owned;
    }
    OriginalGpuCaptureTest(Backend backend,boolean enabled,Executor executor,Executor publication,LongSupplier clock){
        this.backend=backend;this.enabled=enabled;this.executor=executor;this.publication=publication;this.clock=clock;owned=null;
    }
    public boolean enabled(){return enabled&&!closed.get();}
    public int status(){return status;}
    /** Called with a validated GLXY observation; invalid/stale sources close the acquisition gate. */
    public void observeGalaxy(byte[] packet){
        GalaxyTitleObservation next=GalaxyTitleObservation.decode(packet);Scene before=scene;
        long epoch=next==null?-1:next.epoch,frame=next==null?-1:next.frame;boolean title=next!=null&&next.titleEligible;
        if(next!=null&&before.epoch==epoch&&frame<before.frame)return;
        long gate=before.gate+(before.epoch!=epoch||before.title!=title?1:0);
        scene=new Scene(epoch,frame,gate,title);
    }
    public void setEnabled(boolean value){
        if(closed.get())return;enabled=value;
        if(!value&&picture!=null)picture=new Picture(nextVersion(),black());
        lastPoll=Long.MIN_VALUE;tick();
    }
    private int nextVersion(){int next=versions.incrementAndGet();if(next==0)next=versions.incrementAndGet();return next;}
    private static boolean sameTitle(Scene a,Scene b){return a!=null&&b.title&&a.epoch==b.epoch&&a.gate==b.gate;}
    public void tick(){
        if(closed.get())return;long now=clock.getAsLong();
        if(lastPoll!=Long.MIN_VALUE&&now-lastPoll<50_000_000L)return;
        if(!busy.compareAndSet(false,true))return;lastPoll=now;
        try{executor.execute(()->{try{work();}catch(RuntimeException failure){status=-1;}finally{busy.set(false);}});}
        catch(RuntimeException stopped){busy.set(false);}
    }
    private void work(){
        Scene current=scene;
        if(!enabled()||!current.title){stopWorker();return;}
        if(!sameTitle(requestedScene,current)){stopWorker();requestedScene=current;}
        if(publicationPending.get())return; // One bounded UI publication, even if a test executor is stalled.
        if(pending!=null){
            // Native GLXY was sampled after receipt of EGC1. Require a strictly later GLXY frame,
            // not merely a frame later than the request: GPU may precede the latest VI publication.
            if(current.frame<=afterGpuFrame)return;
            byte[] rgba=pending.galaxySpaceRgba();Scene proof=current;
            if(!publicationPending.compareAndSet(false,true))return;
            pending=null;
            try { publication.execute(()->{
                try {
                    Scene latest=scene;
                    if(enabled()&&sameTitle(proof,latest)&&latest.frame>=proof.frame)
                        picture=new Picture(nextVersion(),rgba);
                } finally { publicationPending.set(false); }
            }); } catch(RuntimeException rejected) { publicationPending.set(false); throw rejected; }
            return;
        }
        long now=clock.getAsLong();
        if(requestedToken==0){
            if(lastRequest!=Long.MIN_VALUE&&now-lastRequest<100_000_000L)return;
            long token=TOKENS.incrementAndGet();if(token<=0){status=-1;return;}
            lastRequest=now;
            if(!backend.request(token,2,6)){status=4;return;}
            requestedToken=token;captureOn=true;status=1;
        }
        byte[] bytes=backend.copy(knownSequence); // return0/null is retry-later, never a spin loop
        int next=GpuCaptureCandidate.status(bytes,requestedToken,2);
        if(next<0)return;status=next;
        if(next==2){
            GpuCaptureCandidate frame=GpuCaptureCandidate.decode(bytes,requestedToken,2,original);
            if(frame==null)return;
            GalaxyTitleObservation afterCopy=GalaxyTitleObservation.decode(backend.galaxySnapshot());
            if(afterCopy==null||!afterCopy.titleEligible||afterCopy.epoch!=requestedScene.epoch||!sameTitle(requestedScene,scene)){
                stopWorker();return;
            }
            if(frame.sequence!=knownSequence){
                knownSequence=frame.sequence;original=frame;pending=frame;afterGpuFrame=afterCopy.frame;
            }
            requestedToken=0;
        }else if(next!=1)requestedToken=0;
    }
    private void stopWorker(){if(captureOn)backend.off();captureOn=false;requestedToken=0;requestedScene=null;original=null;pending=null;}
    /** Cached pixels only. Last accepted title is retained during gameplay; no new publication there. */
    public int copyGalaxySpace(ByteBuffer out,int have,int[] mode){
        tick();Picture current=picture;
        if(current==null||current.version==have||out==null||out.isReadOnly()||out.capacity()<W*H*4||mode==null||mode.length==0)return 0;
        out.position(0);out.put(current.rgba);out.position(0);mode[0]=-1;return current.version;
    }
    private static byte[] black(){byte[] out=new byte[W*H*4];for(int i=3;i<out.length;i+=4)out[i]=(byte)255;return out;}
    /** Disarm while UI is paused, retaining the last accepted title for resume. No native call on UI. */
    public void suspendCapture(){
        if(closed.get())return;
        Scene before=scene;scene=new Scene(-1,-1,before.gate+1,false);
        if(offPending.compareAndSet(false,true))executor.execute(()->{
            try{stopWorker();}finally{offPending.set(false);}
        });
    }
    @Override public void close(){
        if(!closed.compareAndSet(false,true))return;enabled=false;scene=new Scene(-1,-1,scene.gate+1,false);picture=null;
        executor.execute(()->{try{stopWorker();}finally{if(owned!=null)owned.shutdown();}});
    }
}
