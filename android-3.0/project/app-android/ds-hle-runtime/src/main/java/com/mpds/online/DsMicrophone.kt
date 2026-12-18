package com.mpds.online

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer

internal suspend fun recordDsMicrophone(context: Context, frames: MicFrames, ready: () -> Unit): Unit =
    withContext(Dispatchers.IO) {
        val channel = AudioFormat.CHANNEL_IN_MONO
        val format = AudioFormat.ENCODING_PCM_16BIT
        val minimum = AudioRecord.getMinBufferSize(MicFrames.RATE, channel, format)
        check(minimum > 0)
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("Microphone permission denied")
        }
        val recorder = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, MicFrames.RATE,
            channel, format, maxOf(minimum, MicFrames.BYTES * 8))
        try {
            check(recorder.state == AudioRecord.STATE_INITIALIZED)
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            val pcm = ByteBuffer.allocateDirect(MicFrames.BYTES)
            var waiting = true
            var lastSample = System.nanoTime()
            while (true) {
                currentCoroutineContext().ensureActive()
                pcm.clear()
                val bytes = recorder.read(pcm, pcm.capacity(), AudioRecord.READ_NON_BLOCKING)
                check(bytes >= 0 && bytes % 2 == 0)
                if (bytes == 0) {
                    check(System.nanoTime() - lastSample < 2_000_000_000L)
                    delay(5)
                    continue
                }
                pcm.position(0)
                pcm.limit(bytes)
                lastSample = System.nanoTime()
                frames.offer(pcm, lastSample)
                if (waiting) {
                    withContext(Dispatchers.Main.immediate) { ready() }
                    waiting = false
                }
            }
        } finally {
            recorder.release()
            frames.clear()
        }
    }
