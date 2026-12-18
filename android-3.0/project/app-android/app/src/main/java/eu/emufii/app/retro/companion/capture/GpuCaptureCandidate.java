// SPDX-License-Identifier: GPL-3.0-only
package eu.emufii.app.retro.companion.capture;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/** EGC1 diagnostic pixels. Fingerprinted original pass does not establish pre-HUD fidelity. */
public final class GpuCaptureCandidate {
    public static final int HEADER=128, MAX_DIMENSION=2048, MAX_PACKET=HEADER+MAX_DIMENSION*MAX_DIMENSION*4;
    public final long token,sequence,xfbInterval;
    public final int profile,width,height,stride,sourceOrigin,samples;
    public final int contentLeft,contentTop,contentWidth,contentHeight;
    public final boolean verifiedPreHud=false;
    private final byte[] rgba;
    private GpuCaptureCandidate(ByteBuffer b,byte[] pixels){
        token=b.getLong(16);sequence=b.getLong(24);xfbInterval=b.getLong(32);width=b.getInt(48);height=b.getInt(52);
        stride=b.getInt(56);sourceOrigin=b.getInt(64);samples=b.getInt(112);profile=b.getInt(124);rgba=pixels;
        int left=0,top=0,right=width,bottom=height;
        // EGC1 carries the original GX viewport, including its342-coordinate bias.
        // Actual 1x EFB observations use640x528 with448/456 active rows.
        if(width==640&&height==528){
            double x=b.getFloat(72),y=b.getFloat(76),halfW=Math.abs((double)b.getFloat(80)),halfH=Math.abs((double)b.getFloat(84));
            double l=x-halfW-342,t=y-halfH-342,r=x+halfW-342,d=y+halfH-342;
            if(l>=0&&t>=0&&r<=width&&d<=height&&r>l&&d>t&&
                Math.abs(l-Math.rint(l))<.01&&Math.abs(t-Math.rint(t))<.01&&
                Math.abs(r-Math.rint(r))<.01&&Math.abs(d-Math.rint(d))<.01&&
                Math.rint(r)>Math.rint(l)&&Math.rint(d)>Math.rint(t)){
                left=(int)Math.round(l);top=(int)Math.round(t);right=(int)Math.round(r);bottom=(int)Math.round(d);
            }
        }
        contentLeft=left;contentTop=top;contentWidth=right-left;contentHeight=bottom-top;
    }
    public static int status(byte[] packet,long token,int profile){
        if(packet==null||packet.length<HEADER||packet.length>MAX_PACKET||token<=0||(profile<1||profile>3))return -1;
        ByteBuffer b=ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN);
        int status=b.getInt(8),payload=b.getInt(60);
        if(b.getInt(0)!=0x31434745||b.getInt(4)!=1||b.getInt(120)!=HEADER||b.getLong(16)!=token||b.getInt(124)!=profile||
            b.getInt(12)!=2||b.getInt(68)!=0||status<0||status>7||payload<0||HEADER+(long)payload!=packet.length)return -1;
        return status;
    }
    public static GpuCaptureCandidate decode(byte[] packet,long token,int profile,GpuCaptureCandidate previous){
        if(status(packet,token,profile)!=2)return null;
        ByteBuffer b=ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN);
        int w=b.getInt(48),h=b.getInt(52),stride=b.getInt(56),payload=b.getInt(60),origin=b.getInt(64),samples=b.getInt(112);
        long sequence=b.getLong(24),bytes=(long)w*h*4;
        if(sequence<=0||b.getLong(32)<0||w<1||h<1||w>MAX_DIMENSION||h>MAX_DIMENSION||stride!=(long)w*4||
            (origin!=0&&origin!=1)||samples<1||samples>64||b.getInt(116)!=1||bytes>MAX_PACKET-HEADER)return null;
        for(int at=72;at<112;at+=4)if(!Float.isFinite(b.getFloat(at)))return null;
        if(payload==0)return previous!=null&&previous.token==token&&previous.profile==profile&&previous.sequence==sequence&&
            previous.width==w&&previous.height==h&&previous.stride==stride?previous:null;
        if(payload!=bytes)return null;
        return new GpuCaptureCandidate(b,Arrays.copyOfRange(packet,HEADER,packet.length));
    }
    public byte[] copyRgba(){return rgba.clone();}
    /** Display conversion only; raw pixels stay unchanged and display alpha is opaque. */
    public byte[] galaxySpaceRgba(){
        final int targetW=620,targetH=540;byte[] out=new byte[targetW*targetH*4];
        for(int y=0;y<targetH;++y){int sy=contentTop+(int)((long)y*contentHeight/targetH);for(int x=0;x<targetW;++x){
            int sx=contentLeft+(int)((long)x*contentWidth/targetW),src=sy*stride+sx*4,dst=(y*targetW+x)*4;
            System.arraycopy(rgba,src,out,dst,3);out[dst+3]=(byte)255;
        }}return out;
    }
}
