// SPDX-License-Identifier: GPL-3.0-only
package eu.emufii.app.retro.companion.galaxy;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Original WiiDS planet presentation over an optional read-only Dolphin GLXY packet.
 * Owns no game thread, emulation library, native Activity or upper-screen HUD.
 * The activity routes trackpad events through its normal Wii lockstep input record.
 */
public final class GalaxyCompanion {
    public interface Source {
        byte[] snapshot();
        default void observeCaptureGalaxyForTest(byte[] packet) {}
        default int captureSpaceForTest(ByteBuffer out,int have,int[] mode) { return 0; }
        default boolean captureTestEnabled() { return false; }
        default int presentationLuminance() { return -1; }
        void trackpad(float dx, float dy, int phase);
        int touchMode();
        void setTouchMode(int mode);
    }
    private final FrameLayout root;
    private final Context context;
    private final File art;
    private final Source source;
    private final Runnable credits;
    private final CharSequence creditLabel;
    private final GalaxyTouchHint hint = new GalaxyTouchHint();
    private GalaxyLowerScreen lower;

    public GalaxyCompanion(Context context, File art, Source source, CharSequence creditLabel, Runnable credits) {
        this.context=context; this.art=art; this.source=source; this.creditLabel=creditLabel; this.credits=credits;
        root=new FrameLayout(context);
    }
    public View view() { return root; }
    public void setSettingsShowing(boolean showing) { GalaxyUiState.settingsShowing=showing; }
    public void start() {
        if (lower != null) return;
        lower=new GalaxyLowerScreen(context, art, new PacketSource(source), hint);
        root.addView(lower.layered(), new FrameLayout.LayoutParams(-1,-1));
        if (credits != null) {
            Button button=new Button(context); button.setText(creditLabel);
            button.setOnClickListener(v -> credits.run());
            FrameLayout.LayoutParams layout=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.END);
            layout.setMargins(8,8,8,8); root.addView(button,layout);
        }
        if (source.captureTestEnabled()) {
            android.widget.TextView label=new android.widget.TextView(context);
            label.setText(eu.emufii.app.R.string.wiids_capture_test); label.setTextColor(0xffffffff);
            label.setBackgroundColor(0xb0000000); label.setPadding(16,8,16,8);
            root.addView(label,new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL));
        }
        lower.start();
    }
    public void stop() {
        if (lower != null) lower.stop();
        lower=null; root.removeAllViews();
    }

    // Versioned transport adapter. Reuses the original lower/world readers and
    // their sequence/epoch invalidation. Reject malformed/truncated packets.
    static final class PacketSource implements GalaxyLowerScreen.Source {
        static final int HEADER=96, LOWER=6364, WORLD_HEADER=3088, PIECE=72, MAX_PIECES=4096;
        private final Source source;
        private byte[] latest;
        private long sequence;
        private int lowerSequence, worldSequence;
        PacketSource(Source source) { this.source=source; }
        @Override public int copy(ByteBuffer out) {
            byte[] candidate=source.snapshot();
            if (!valid(candidate)) { source.observeCaptureGalaxyForTest(null); return 0; }
            source.observeCaptureGalaxyForTest(candidate);
            ByteBuffer b=ByteBuffer.wrap(candidate).order(ByteOrder.LITTLE_ENDIAN);
            long next=b.getLong(32);
            if (latest != null && next==sequence) return 0;
            latest=candidate; sequence=next;
            lowerSequence=nextSequence(lowerSequence);
            worldSequence=nextSequence(worldSequence);
            out.position(0);out.put(candidate,HEADER,LOWER);out.position(0);
            return lowerSequence;
        }
        @Override public int world(ByteBuffer out,int have) {
            if (latest==null || have==worldSequence) return 0;
            ByteBuffer b=ByteBuffer.wrap(latest).order(ByteOrder.LITTLE_ENDIAN);
            int size=b.getInt(44);
            out.position(0);out.put(latest,HEADER+LOWER,size);out.position(0);
            return worldSequence;
        }
        // Final presentation luminance is a scalar veil observation, never the background pixels.
        // The separate optional TEST candidate remains explicitly unqualified.
        @Override public int space(ByteBuffer out,int have,int[] mode) {
            if(mode!=null&&mode.length>1)mode[1]=source.presentationLuminance();
            return source.captureSpaceForTest(out,have,mode);
        }
        @Override public void trackpad(float dx,float dy,int phase) { source.trackpad(dx,dy,phase); }
        @Override public int touchMode() { return source.touchMode(); }
        @Override public void setTouchMode(int mode) { source.setTouchMode(mode); }
        static int nextSequence(int previous) { int next=previous+1;return next==0?1:next; }
        static boolean valid(byte[] p) {
            if (p==null || p.length<HEADER+LOWER+WORLD_HEADER || p.length>HEADER+LOWER+WORLD_HEADER+MAX_PIECES*PIECE) return false;
            ByteBuffer b=ByteBuffer.wrap(p).order(ByteOrder.LITTLE_ENDIAN);
            if (b.getInt(0)!=0x59584c47 || b.getInt(4)!=1 || b.getInt(8)!=HEADER || b.getInt(12)!=p.length || b.getInt(40)!=LOWER || b.getInt(72)!=5) return false;
            int world=b.getInt(44), at=HEADER+LOWER, count=b.getInt(at+8), zones=b.getInt(at+12);
            if (count<0 || count>MAX_PIECES || zones<0 || zones>64 || world!=WORLD_HEADER+count*PIECE || HEADER+LOWER+world!=p.length) return false;
            return b.getInt(HEADER)==2 && b.getInt(at)==1 && b.getInt(HEADER+16)==b.getInt(16);
        }
    }
}
