// SPDX-License-Identifier: GPL-3.0-only
// Title, arrival-photo and crop policy: Maddex712/WiiDS c13ad40e4d93d54ec49514223f9fd6347a20df99.
package eu.emufii.app.retro.companion.capture;

import eu.emufii.app.retro.companion.sunshine.SunshineWorld;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/** Opt-in TEST pixels: original-pass fingerprint is not a claim of pre-HUD fidelity. */
public final class SunshineGpuCaptureTest implements AutoCloseable {
    public interface Backend {
        boolean request(long token,int profile,int ttlXfb);
        byte[] copy(long knownSequence);
        byte[] sunshineSnapshot(long knownMesh);
        boolean hasOriginalPostcard(SunshineWorld world);
        void off();
    }
    public static final class Image {
        public final long sequence,epoch;public final int width,height;
        private final int[] argb;
        private Image(long sequence,long epoch,int width,int height,int[] argb){this.sequence=sequence;this.epoch=epoch;this.width=width;this.height=height;this.argb=argb;}
        public int[] copyArgb(){return argb.clone();}
    }
    public static final class Images {
        public final Image sky;private final Map<Integer,Image> photos;
        Images(Image sky,Map<Integer,Image> photos){this.sky=sky;this.photos=Collections.unmodifiableMap(photos);}
        public Image photo(SunshineWorld world){
            Image image=world==null?null:photos.get(key(world));
            return image!=null&&image.epoch==world.epoch?image:null;
        }
        public int photoCount(){return photos.size();}
    }
    public static String originalPostcard(SunshineWorld world){
        if(world==null)return null;
        switch(world.displayArea){
            case 0:return "guide-guide_picture_00.png";
            case 1:return "guide-guide_picture_11.png";
            case 5:return "guide-guide_map_pinna.png";
            default:return world.displayArea>=2&&world.displayArea<=9?"guide-guide_picture_0"+world.displayArea+".png":null;
        }
    }
    private static int key(SunshineWorld world){return world.stage<<8|world.scenario;}
    private static final AtomicLong TOKENS=new AtomicLong();
    private static final int MAX_PHOTOS=16;
    private static final class Scene {
        final SunshineWorld world;final long gate;final int kind;
        Scene(SunshineWorld world,long gate,int kind){this.world=world;this.gate=gate;this.kind=kind;}
    }
    private final Backend backend;private final Executor worker,publication;private final ExecutorService owned;private final LongSupplier clock;
    private final AtomicBoolean busy=new AtomicBoolean(),closed=new AtomicBoolean(),publishing=new AtomicBoolean(),offPending=new AtomicBoolean();
    private volatile Scene scene=new Scene(null,0,0);
    private volatile Images images=new Images(null,new LinkedHashMap<>());
    private volatile long lastPoll=Long.MIN_VALUE;private volatile boolean enabled;
    // Worker-only state. No emulator operation or resizing occurs in images()/draw.
    private long token,knownSequence,lastRequest=Long.MIN_VALUE,afterGpuFrame;private boolean captureOn;
    private Scene requested;private GpuCaptureCandidate previous,pending;
    public SunshineGpuCaptureTest(Backend backend,boolean enabled,Executor publication){
        this.backend=backend;this.enabled=enabled;this.publication=publication;clock=System::nanoTime;
        owned=Executors.newSingleThreadExecutor(task->{Thread t=new Thread(task,"SunshineCaptureTEST");t.setDaemon(true);return t;});worker=owned;
    }
    SunshineGpuCaptureTest(Backend backend,boolean enabled,Executor worker,Executor publication,LongSupplier clock){
        this.backend=backend;this.enabled=enabled;this.worker=worker;this.publication=publication;this.clock=clock;owned=null;
    }
    public boolean enabled(){return enabled&&!closed.get();}
    public Images images(){return enabled()?images:new Images(null,Collections.emptyMap());}
    /** Called on the publication/UI executor. Native flag32 supplies the 120-VI delay. */
    public void observe(SunshineWorld world){
        Scene before=scene;
        if(world!=null&&before.world!=null&&world.epoch==before.world.epoch&&world.frame<before.world.frame)return;
        int kind=world!=null&&world.titleEligible()&&world.fade>0?3:
            world!=null&&world.photoEligible()?1:0;
        boolean changed=world==null||before.world==null||world.epoch!=before.world.epoch||key(world)!=key(before.world)||kind!=before.kind;
        scene=new Scene(world,before.gate+(changed?1:0),kind);
    }
    private static boolean same(Scene a,Scene b){return a!=null&&a.world!=null&&b.world!=null&&a.gate==b.gate&&
        a.kind==b.kind&&a.kind!=0&&a.world.epoch==b.world.epoch&&key(a.world)==key(b.world);}
    public void tick(){
        if(closed.get())return;long now=clock.getAsLong();
        if(lastPoll!=Long.MIN_VALUE&&now-lastPoll<50_000_000L)return;
        if(!busy.compareAndSet(false,true))return;lastPoll=now;
        try{worker.execute(()->{try{work();}catch(RuntimeException invalid){stop();}finally{busy.set(false);}});}
        catch(RuntimeException rejected){busy.set(false);}
    }
    private void work(){
        Scene current=scene;
        if(!enabled()||current.kind==0){stop();return;}
        if(current.kind==1&&(images.photo(current.world)!=null||backend.hasOriginalPostcard(current.world))){stop();return;}
        if(!same(requested,current)){stop();requested=current;}
        if(publishing.get())return;
        if(pending!=null){
            if(current.world.frame<=afterGpuFrame)return;
            final Image image=convert(pending,current.kind==3,current.world.epoch);final Scene proof=current;
            if(!publishing.compareAndSet(false,true))return;
            pending=null;
            try{publication.execute(()->{
                try{
                    Scene latest=scene;
                    if(!enabled()||!same(proof,latest)||latest.world.frame<proof.world.frame)return;
                    Images old=images;
                    if(proof.kind==3)images=new Images(image,new LinkedHashMap<>(old.photos));
                    else if(old.photo(proof.world)==null){
                        LinkedHashMap<Integer,Image> photos=new LinkedHashMap<>(old.photos);
                        photos.put(key(proof.world),image);
                        while(photos.size()>MAX_PHOTOS)photos.remove(photos.keySet().iterator().next());
                        images=new Images(old.sky,photos);
                    }
                }finally{publishing.set(false);}
            });}catch(RuntimeException rejected){publishing.set(false);throw rejected;}
            return;
        }
        long now=clock.getAsLong();
        if(token==0){
            if(lastRequest!=Long.MIN_VALUE&&now-lastRequest<100_000_000L)return;
            long next=TOKENS.incrementAndGet();if(next<=0)return;lastRequest=now;
            if(!backend.request(next,current.kind,6))return;
            token=next;captureOn=true;
        }
        byte[] packet=backend.copy(knownSequence);int status=GpuCaptureCandidate.status(packet,token,current.kind);
        if(status<0)return;
        if(status==2){
            GpuCaptureCandidate candidate=GpuCaptureCandidate.decode(packet,token,current.kind,previous);
            if(candidate==null)return;
            SunshineWorld after=SunshineWorld.decode(backend.sunshineSnapshot(current.world.meshSequence),null);
            if(after==null||after.epoch!=requested.world.epoch||key(after)!=key(requested.world)||
                (current.kind==3?!(after.titleEligible()&&after.fade>0):!after.photoEligible())||!same(requested,scene)){
                stop();return;
            }
            if(candidate.sequence!=knownSequence){knownSequence=candidate.sequence;previous=candidate;pending=candidate;afterGpuFrame=after.frame;}
            token=0;
        }else if(status!=1)token=0;
    }
    private static Image convert(GpuCaptureCandidate source,boolean sky,long epoch){
        int w=sky?320:640,fullH=sky?180:360,h=sky?180:Math.round(360f*448/528);
        // PAL title profile3 has an observed448-row GX viewport in the528-row EFB.
        // Normalize that bounded rectangle once; raw capture and arrival-photo policy stay intact.
        boolean titleSky=sky&&source.profile==3;
        int left=titleSky?source.contentLeft:0,top=titleSky?source.contentTop:0;
        int sourceW=titleSky?source.contentWidth:source.width,sourceH=titleSky?source.contentHeight:source.height;
        byte[] rgba=source.copyRgba();int[] out=new int[w*h];
        for(int y=0;y<h;++y){int sy=top+(int)((long)y*sourceH/fullH);for(int x=0;x<w;++x){
            int at=sy*source.stride+(left+(int)((long)x*sourceW/w))*4;
            out[y*w+x]=0xff000000|(rgba[at]&255)<<16|(rgba[at+1]&255)<<8|(rgba[at+2]&255);
        }}return new Image(source.sequence,epoch,w,h,out);
    }
    private void stop(){if(captureOn)backend.off();captureOn=false;token=0;requested=null;previous=null;pending=null;}
    /** Cache is session-owned and survives destruction of either presentation view. */
    public void suspendCapture(){
        if(closed.get())return;scene=new Scene(null,scene.gate+1,0);
        if(offPending.compareAndSet(false,true))worker.execute(()->{try{stop();}finally{offPending.set(false);}});
    }
    public void setEnabled(boolean value){if(closed.get())return;enabled=value;lastPoll=Long.MIN_VALUE;tick();}
    @Override public void close(){
        if(!closed.compareAndSet(false,true))return;enabled=false;scene=new Scene(null,scene.gate+1,0);images=new Images(null,new LinkedHashMap<>());
        worker.execute(()->{try{stop();}finally{if(owned!=null)owned.shutdown();}});
    }
}
