package eu.emufii.app.music

internal object MusicNative {
    init {
        System.loadLibrary("emufii_music")
    }

    @JvmStatic external fun open(fd: Int, scan: Boolean): Long
    @JvmStatic external fun close(album: Long)
    @JvmStatic external fun tracks(album: Long): String
    @JvmStatic external fun format(album: Long): String
    @JvmStatic external fun setWiiKeys(material: ByteArray): Int
    @JvmStatic external fun validatedWiiKeyOffset(material: ByteArray): Int
    @JvmStatic external fun play(album: Long, file: String, subsong: Int, forever: Boolean): Long
    @JvmStatic external fun rate(voice: Long): Int
    @JvmStatic external fun render(voice: Long, stereo: ShortArray, frames: Int): Int
    @JvmStatic external fun position(voice: Long): Long
    @JvmStatic external fun seek(voice: Long, sample: Long)
    @JvmStatic external fun stop(voice: Long)
}
