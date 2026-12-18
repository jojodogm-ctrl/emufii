// SPDX-License-Identifier: GPL-3.0-only
package eu.emufii.app.retro.companion.capture;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Read-only original title proof from the versioned guest observer, not a guessed UI phase. */
public final class GalaxyTitleObservation {
    public final long epoch,frame;public final boolean titleEligible;
    private GalaxyTitleObservation(long epoch,long frame,boolean eligible){this.epoch=epoch;this.frame=frame;titleEligible=eligible;}
    public static GalaxyTitleObservation decode(byte[] bytes){
        final int header=96,lower=6364,worldHeader=3088;
        if(bytes==null||bytes.length<header+lower+worldHeader||bytes.length>header+lower+worldHeader+4096*72)return null;
        ByteBuffer b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);int world=b.getInt(44),at=header+lower;
        int pieces=b.getInt(at+8),zones=b.getInt(at+12);long epoch=b.getLong(16),frame=Integer.toUnsignedLong(b.getInt(24));
        if(b.getInt(0)!=0x59584c47||b.getInt(4)!=1||b.getInt(8)!=header||b.getInt(12)!=bytes.length||b.getInt(40)!=lower||b.getInt(72)!=5||
            epoch<0||pieces<0||pieces>4096||zones<0||zones>64||world!=worldHeader+pieces*72||header+lower+world!=bytes.length||
            b.getInt(header)!=2||b.getInt(header+16)!=(int)epoch||b.getInt(header+20)!=b.getInt(24)||b.getInt(at)!=1)return null;
        // Bit2 is intentionally absent at the title: only supported1 + original title32 is relevant.
        boolean eligible=(b.getInt(28)&33)==33&&b.getInt(header+4)==2;
        byte[] stage={'F','i','l','e','S','e','l','e','c','t',0};
        if(eligible)for(int i=0;i<stage.length;++i)if(bytes[header+740+i]!=stage[i])eligible=false;
        return new GalaxyTitleObservation(epoch,frame,eligible);
    }
}
