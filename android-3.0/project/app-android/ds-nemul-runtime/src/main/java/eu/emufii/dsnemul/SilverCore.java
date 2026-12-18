package eu.emufii.dsnemul;

import java.nio.ByteBuffer;

public final class SilverCore {
    public static final int FRAME_BYTES = 8 + 2 * 256 * 192 * Integer.BYTES;
    public static final int SAMPLE_SHORTS = 8192;
    public static final int FINGERPRINT_LONGS = 5;
    public static final int FRAME = 0;
    public static final int DIGEST = 1;
    public static final int INPUTS = 2;
    public static final int RADIO = 3;
    public static final int RAM = 4;
    public static final int INVALID = -1;
    public static final int WRONG_OWNER = -2;
    public static final int STOPPED = -3;
    public static final int WRONG_FRAME = -4;
    public static final int JNI_FAILURE = -6;
    public static final int BAD_CARTRIDGE = -7;
    public static final int ENGINE_FAILURE = -8;

    private SilverCore() {}

    public static long command(int keys, int x, int y, boolean down, int mic) {
        if ((keys & ~0xfff) != 0 || (mic & ~0xff) != 0 || (down && (x < 0 || x >= 256 || y < 0 || y >= 192))) {
            throw new IllegalArgumentException("Invalid console input");
        }
        long touch = down ? (1L << 28) | ((long) x << 12) | ((long) y << 20) : 0;
        return keys | touch | ((long) mic << 29);
    }

    public static native int begin(long borrowedFd, byte[] sha256, int seat, int players, long round);
    public static native int advance(int frame, long[] commands, ByteBuffer screens, short[] samples);
    public static native int fingerprint(int frame, long[] out);
    public static native void requestStop();
    public static native int release();
}
