#include <jni.h>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <memory>
#include <mutex>
#include <vector>

#include "at3_decoders.h"

namespace {

uint16_t le16(const uint8_t *p) {
    return p[0] | (p[1] << 8);
}

uint32_t le32(const uint8_t *p) {
    return le16(p) | (static_cast<uint32_t>(le16(p + 2)) << 16);
}

struct Track {
    const uint8_t *format = nullptr;
    const uint8_t *data = nullptr;
    size_t dataSize = 0;
    uint32_t sampleCount = 0;
    uint32_t encoderDelay = 0;
    int rate = 0;
    int channels = 0;
    int blockSize = 0;
    bool plus = false;
};

bool readFormat(const uint8_t *fmt, size_t size, Track &track) {
    if (size < 18 || le16(fmt + 16) > size - 18) return false;
    auto formatTag = le16(fmt);
    track.plus = formatTag == 0xfffe;
    if (track.plus) {
        constexpr uint8_t atrac3PlusGuid[] = {
            0xbf, 0xaa, 0x23, 0xe9, 0x58, 0xcb, 0x71, 0x44, 0xa1, 0x19, 0xff, 0xfa, 0x01, 0xe4, 0xce, 0x62
        };
        if (le16(fmt + 16) < 22 || std::memcmp(fmt + 24, atrac3PlusGuid, 16) != 0) return false;
    } else if (formatTag != 0x0270 || le16(fmt + 16) != 14) {
        return false;
    }

    uint32_t rate = le32(fmt + 4);
    if (rate != 44100) return false;  // Sample rate of PSP ATRAC3 and ATRAC3plus menu sounds.
    track.rate = static_cast<int>(rate);
    track.format = fmt;
    track.channels = le16(fmt + 2);
    track.blockSize = le16(fmt + 12);
    return track.channels >= 1 && track.channels <= 2 && track.blockSize > 0 && track.blockSize <= 8192;
}

bool readTrack(const uint8_t *file, size_t size, Track &track) {
    if (size < 12 || std::memcmp(file, "RIFF", 4) || std::memcmp(file + 8, "WAVE", 4)) return false;
    const size_t riffSize = le32(file + 4);
    if (riffSize < 4 || riffSize > size - 8) return false;
    const size_t end = 8 + riffSize;
    for (size_t pos = 12; pos + 8 <= end; ) {
        const uint8_t *tag = file + pos;
        size_t len = le32(tag + 4);
        pos += 8;
        if (len > end - pos) return false;
        const uint8_t *chunk = file + pos;
        if (!std::memcmp(tag, "fmt ", 4)) {
            if (track.format || !readFormat(chunk, len, track)) return false;
        } else if (!std::memcmp(tag, "data", 4)) {
            if (track.data) return false;
            track.data = chunk;
            track.dataSize = len;
        } else if (!std::memcmp(tag, "fact", 4) && len >= 4) {
            track.sampleCount = le32(chunk);
            if (len >= 8) track.encoderDelay = le32(chunk + 4);
        }
        pos += len + (len & 1);
    }
    return track.format && track.data && track.dataSize >= static_cast<size_t>(track.blockSize);
}

void put16(uint8_t *out, uint16_t value) {
    out[0] = static_cast<uint8_t>(value);
    out[1] = static_cast<uint8_t>(value >> 8);
}

void put32(uint8_t *out, uint32_t value) {
    put16(out, static_cast<uint16_t>(value));
    put16(out + 2, static_cast<uint16_t>(value >> 16));
}

std::vector<uint8_t> decode(const Track &track) {
    // The codec initializes process-wide FFT and VLC tables lazily.
    static std::mutex codecMutex;
    std::lock_guard<std::mutex> lock(codecMutex);
    int blockSize = track.blockSize;
    int samplesPerBlock = track.plus ? 2048 : 1024;
    if (track.encoderDelay > static_cast<unsigned>(track.rate)) return {};
    int skip = static_cast<int>(track.encoderDelay) + (track.plus ? 368 : 69);
    int64_t available = static_cast<int64_t>(track.dataSize / blockSize) * samplesPerBlock - skip;
    if (track.sampleCount > 0) available = std::min<int64_t>(track.sampleCount, available);
    constexpr int maxPcmBytes = 32 * 1024 * 1024;
    if (available <= 0 || available > maxPcmBytes / (track.channels * 2)) return {};
    int frames = static_cast<int>(available);

    std::unique_ptr<ATRAC3Context, decltype(&atrac3_free)> at3(nullptr, atrac3_free);
    std::unique_ptr<ATRAC3PContext, decltype(&atrac3p_free)> plus(nullptr, atrac3p_free);
    if (track.plus) plus.reset(atrac3p_alloc(track.channels, &blockSize));
    else at3.reset(atrac3_alloc(track.channels, &blockSize, track.format + 18, 14));
    if ((!plus && !at3) || blockSize != track.blockSize) return {};

    size_t bytes = frames * track.channels * 2;
    std::vector<uint8_t> wave(44 + bytes);
    std::memcpy(wave.data(), "RIFF", 4);
    put32(wave.data() + 4, 36 + bytes);
    std::memcpy(wave.data() + 8, "WAVEfmt ", 8);
    put32(wave.data() + 16, 16);
    put16(wave.data() + 20, 1);
    put16(wave.data() + 22, track.channels);
    put32(wave.data() + 24, track.rate);
    put32(wave.data() + 28, track.rate * track.channels * 2);
    put16(wave.data() + 32, track.channels * 2);
    put16(wave.data() + 34, 16);
    std::memcpy(wave.data() + 36, "data", 4);
    put32(wave.data() + 40, bytes);
    uint8_t *output = wave.data() + 44;

    alignas(32) float samples[2][2048]{};
    float *planes[] = {samples[0], samples[1]};
    // The codec bit reader can read ahead into AV_INPUT_BUFFER_PADDING_SIZE zero bytes.
    std::vector<uint8_t> packet(blockSize + 32, 0);
    int written = 0;
    for (size_t pos = 0; written < frames && pos + blockSize <= track.dataSize; pos += blockSize) {
        std::memcpy(packet.data(), track.data + pos, blockSize);
        int count = 0;
        int read = plus ? atrac3p_decode_frame(plus.get(), planes, &count, packet.data(), blockSize)
                        : atrac3_decode_frame(at3.get(), planes, &count, packet.data(), blockSize);
        if (read != blockSize || count != samplesPerBlock) return {};
        int first = std::min(skip, count);
        skip -= first;
        int take = std::min(count - first, frames - written);
        for (int i = first; i < first + take; ++i) {
            for (int ch = 0; ch < track.channels; ++ch) {
                float sample = samples[ch][i];
                if (!std::isfinite(sample)) return {};
                float scaled = std::clamp(sample, -1.f, 1.f) * 32768.f;
                int pcm = std::clamp(static_cast<int>(std::lrint(scaled)), -32768, 32767);
                put16(output, static_cast<uint16_t>(pcm));
                output += 2;
            }
        }
        written += take;
    }
    if (written != frames) return {};
    return wave;
}

}  // namespace

extern "C" JNIEXPORT jbyteArray JNICALL
Java_eu_emufii_app_artwork_AtracJingle_decodeWave(JNIEnv *env, jobject, jbyteArray sound) {
    if (!sound) return nullptr;
    jsize length = env->GetArrayLength(sound);
    if (length < 12 || length > 8 * 1024 * 1024) return nullptr;
    std::vector<uint8_t> file(length);
    env->GetByteArrayRegion(sound, 0, length, reinterpret_cast<jbyte *>(file.data()));
    if (env->ExceptionCheck()) return nullptr;
    Track track;
    if (!readTrack(file.data(), file.size(), track)) return nullptr;
    auto wave = decode(track);
    if (wave.empty()) return nullptr;
    jbyteArray result = env->NewByteArray(static_cast<jsize>(wave.size()));
    if (result) env->SetByteArrayRegion(result, 0, static_cast<jsize>(wave.size()), reinterpret_cast<const jbyte *>(wave.data()));
    return result;
}
