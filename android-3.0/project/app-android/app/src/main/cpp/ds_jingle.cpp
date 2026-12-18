#include "jingle_capture.h"

#include <jni.h>
#include <array>
#include <cstdint>
#include <new>

extern "C" JNIEXPORT jbyteArray JNICALL
Java_eu_emufii_app_artwork_DsJingle_captureAudio(JNIEnv* env, jobject self) {
    // The pinned melonDS SPU emits ~547 stereo pairs per video frame, with a 4096-pair FIFO.
    constexpr jint maxPairs = 4096;
    constexpr uint32_t sampleRate = 32823;
    constexpr double framesPerSecond = 59.8261;
    jclass type = env->GetObjectClass(self);
    if (!type) return nullptr;
    jmethodID readFrame = env->GetMethodID(type, "readFrame", "([SZ)I");
    if (!readFrame) return nullptr;
    jshortArray block = env->NewShortArray(maxPairs * 2);
    if (!block) return nullptr;

    try {
        emufii::JingleCapture capture(sampleRate);
        std::array<int16_t, maxPairs * 2> samples;
        // Also stop a stalled core that never emits samples and cannot advance the PCM deadline.
        constexpr unsigned frameLimit = 60 * (emufii::JingleCapture::kSearchSeconds + 1);
        for (unsigned frame = 0; frame < frameLimit && !capture.expired(); ++frame) {
            const auto startPressed = static_cast<jboolean>(capture.startPressed(frame / framesPerSecond));
            jint count = env->CallIntMethod(self, readFrame, block, startPressed);
            if (env->ExceptionCheck() || count < 0 || count > maxPairs) return nullptr;
            if (!count) continue;
            env->GetShortArrayRegion(block, 0, count * 2, samples.data());
            if (env->ExceptionCheck()) return nullptr;
            capture.feed(samples.data(), count);
            if (!capture.ready()) continue;
            auto wav = capture.wav();
            auto length = static_cast<jsize>(wav.size());
            jbyteArray result = env->NewByteArray(length);
            if (result)
                env->SetByteArrayRegion(result, 0, length, reinterpret_cast<const jbyte*>(wav.data()));
            return result;
        }
    } catch (const std::bad_alloc&) {
        return nullptr;
    }
    return nullptr;
}
