// SPDX-License-Identifier: GPL-3.0-only
package eu.emufii.app.retro.companion.sunshine;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Immutable optional SUNW v1 publication. Mesh arrays are shared read-only across headers. */
public final class SunshineWorld {
    public static final int HEADER = 96, STRIDE = 11, MAX_TRIANGLES = 40000;
    public static final int MAX_PACKET = HEADER + MAX_TRIANGLES * STRIDE * 4;
    public final long epoch, frame, meshSequence;
    public final int flags, stage, scenario, selectedEpisode, shineArea, displayArea, ownedMask;
    public final int language, fade, triangleCount, eligible, poolUsed, appState, cardScreen;
    public final float[] mesh;

    private SunshineWorld(ByteBuffer b, float[] mesh) {
        epoch = b.getLong(16); frame = Integer.toUnsignedLong(b.getInt(24)); flags = b.getInt(28);
        stage = b.getInt(32); scenario = b.getInt(36); selectedEpisode = b.getInt(40);
        shineArea = b.getInt(44); displayArea = b.getInt(48); ownedMask = b.getInt(52);
        language = b.getInt(56); fade = b.getInt(60); meshSequence = b.getLong(64);
        triangleCount = b.getInt(72); eligible = b.getInt(76); poolUsed = b.getInt(80);
        appState = b.getInt(88); cardScreen = b.getInt(92); this.mesh = mesh;
    }
    public boolean active() { return (flags & 1) != 0; }
    /** Native VI gate, never inferred from the Android poll count. */
    public boolean photoEligible() { return (flags & 32) != 0; }
    public boolean titleEligible() { return stage == 15 && appState == 5 && (cardScreen == 3 || cardScreen == 9 || cardScreen == 10); }
    public boolean presentationVisible() { return (appState == 5 || appState == 8 || appState == 9) && fade > 0; }
    public boolean truncated() { return (flags & 4) != 0; }
    public long knownMesh() { return mesh == null ? 0 : meshSequence; }
    private static boolean range(int value, int low, int high) { return value >= low && value <= high; }

    public static SunshineWorld decode(byte[] packet, SunshineWorld previous) {
        if (packet == null || packet.length < HEADER || packet.length > MAX_PACKET) return null;
        ByteBuffer b = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN);
        if (b.get(0) != 'S' || b.get(1) != 'U' || b.get(2) != 'N' || b.get(3) != 'W' ||
                b.getInt(4) != 1 || b.getInt(8) != HEADER || b.getInt(12) != packet.length || b.getInt(84) != STRIDE) return null;
        long epoch = b.getLong(16), sequence = b.getLong(64);
        int flags = b.getInt(28), count = b.getInt(72), eligible = b.getInt(76), used = b.getInt(80);
        if (epoch < 0 || sequence < 0 || (flags & ~63) != 0 || !range(count, 0, MAX_TRIANGLES) ||
                !range(eligible, count, 0x1800000 / 0x48) || !range(used, eligible, 0x1800000 / 0x48) ||
                !range(b.getInt(32), -1, 60) || !range(b.getInt(36), -1, 255) ||
                !range(b.getInt(40), -1, 7) || !range(b.getInt(44), -1, 9) || !range(b.getInt(48), -1, 9) ||
                !range(b.getInt(52), -1, 2047) || !range(b.getInt(56), -1, 4) || !range(b.getInt(60), -1, 255) ||
                !range(b.getInt(88), -1, 9) || !range(b.getInt(92), -1, 32)) return null;
        if ((flags & 32) != 0 && ((flags & 1) == 0 || b.getInt(88) != 5 || b.getInt(32) < 0 || b.getInt(32) == 15 || b.getInt(60) != 255)) return null;
        final boolean ready = (flags & 2) != 0, payload = (flags & 8) != 0;
        if ((ready && ((flags & 1) == 0 || count == 0)) || (payload && !ready) ||
                (!ready && count != 0) || packet.length != HEADER + (payload ? count * STRIDE * 4 : 0)) return null;
        float[] mesh = null;
        if (payload) {
            mesh = new float[count * STRIDE]; b.position(HEADER); b.asFloatBuffer().get(mesh);
            for (int i = 0; i < mesh.length; ++i) {
                if (!Float.isFinite(mesh[i]) || Math.abs(mesh[i]) > 10000000f) return null;
                if (i % STRIDE == 10 && mesh[i] != 0f && mesh[i] != 1f) return null;
            }
        } else if (ready && previous != null && previous.epoch == epoch && previous.meshSequence == sequence &&
                previous.triangleCount == count) mesh = previous.mesh;
        return new SunshineWorld(b, mesh);
    }
}
