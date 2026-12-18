#include <jni.h>
#include <algorithm>
#include <array>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>

#ifdef _WIN32
#include <windows.h>
#else
#include <unistd.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#if !(defined(__aarch64__) || defined(__x86_64__)) || !defined(__ANDROID__) || __ANDROID_API__ != 31
#error Incorrect Android target
#endif
#endif
#ifdef JIT_ENABLED
#error Interpreter required
#endif

[[noreturn]] static void forbidden(const char* operation) {
    std::fprintf(stderr, "SILVER stopped at %s\n", operation);
    std::_Exit(90);
}

#include "platform.inc"
#include "xxhash/xxhash.h"
#ifdef EMUFII_SILVER_COOPERATIVE
#include "cooperative.hpp"
#else
#include "radio.hpp"
#include "frames.hpp"
#endif
#include "local.inc"
#include "presentation.hpp"
#include "direct.inc"
#include "cartridge.hpp"

#ifndef _WIN32
extern "C" long __wrap_syscall(long number, ...) {
    if (number != __NR_gettid) forbidden("syscall");
    return gettid();
}
extern "C" char* __wrap_getenv(const char*) { return nullptr; }
#define DENY(symbol) extern "C" [[noreturn]] void __wrap_##symbol(...) { forbidden(#symbol); }
#include "deny.inc"
#undef DENY
#endif

const void* silverDisplayGpu = nullptr;

namespace {
constexpr int Invalid = -1;
constexpr int WrongOwner = -2;
constexpr int Stopped = -3;
constexpr int WrongFrame = -4;
constexpr int JniFailure = -6;
constexpr int BadCartridge = -7;
constexpr int EngineFailure = -8;
constexpr int ScreenBytes = 8 + 2 * 256 * 192 * 4;
constexpr int FingerprintLongs = 5;

std::mutex ownerGate;
std::atomic<bool> stopRequested{false};
bool claimed = false;

using Words = std::array<uint64_t, N>;
using Vote = std::array<jlong, FingerprintLongs>;
using Commands = std::array<jlong, N>;

bool valid(uint64_t value) {
    const auto xy = (value >> 12) & 0xffff;
    return (value >> 37) == 0 && ((value & (1ull << 28)) ? (xy >> 8) < 192 : xy == 0);
}

struct Round {
    const std::thread::id owner = std::this_thread::get_id();
    const uint64_t round;
    const uint64_t identity;
    uint32_t frame = 0;
    Words controls{}, air{};
    Vote last{-1};

    Round(uint64_t id, const uint8_t* sha) : round(id), identity(XXH64(sha, 32, id)) {}

    void start(int seat, int players, Cartridge& card) {
        g_nCon = players;
        presentation::owner = seat - 1;
        boot(card.bytes.get(), card.size);
        silverDisplayGpu = &g_con[presentation::owner].nds->GPU;
        card.bytes.reset();
#ifdef EMUFII_SILVER_COOPERATIVE
        NDS::Current = nullptr;
        g_active = nullptr;
        g_threads.emplace_back(frames::manager);
#else
        g_threads.reserve(players);
        for (int k = 0; k < players; ++k) g_threads.emplace_back(consoleThread, k);
#endif
        std::unique_lock<std::mutex> hold(frames::guard);
        if (!frames::owner.wait_for(hold, std::chrono::seconds(6), []{ return frames::ready == frames::all(); }))
            forbidden("startup");
        record({});
    }

    ~Round() {
        {
            std::lock_guard<std::mutex> hold(frames::guard);
            frames::stopping = true;
            frames::next.notify_all();
        }
        for (auto& t : g_threads) t.join();
        g_threads.clear();
        silverDisplayGpu = nullptr;
        radio::frame = 0;
        for (int k = 0; k < g_nCon; ++k) {
            g_active = &g_con[k].ctx;
            NDS::Current = g_con[k].nds;
            delete g_con[k].nds;
            g_con[k].nds = nullptr;
        }
        NDS::Current = nullptr;
        g_active = nullptr;
    }

    void advance(const Commands& in) {
        std::unique_lock<std::mutex> hold(frames::guard);
        for (int k = 0; k < g_nCon; ++k) {
            uint64_t v = in[k];
            frames::controls[k] = ::Input{uint16_t(v & 4095), uint16_t((v >> 12) & 255),
                uint16_t((v >> 20) & 255), uint8_t((v >> 28) & 1), uint8_t(v >> 29)};
        }
        presentation::pairs = 0;
#ifndef EMUFII_SILVER_COOPERATIVE
        radio::start(frame + 1);
#endif
        frames::target = frame + 1;
        frames::done = 0;
        frames::next.notify_all();
        if (!frames::owner.wait_for(hold, std::chrono::seconds(8), []{ return frames::done == frames::all(); }))
            forbidden("frame stall");
        ++frame;
        record(in);
    }

    void record(const Commands& in) {
        for (int k = 0; k < g_nCon; ++k) {
            auto* console = g_con[k].nds;
            const auto& c = frames::controls[k];
            uint64_t applied = c.keys | (uint64_t(c.tx) << 12) | (uint64_t(c.ty) << 20) |
                               (uint64_t(c.td) << 28) | (uint64_t(c.mic) << 29);
            if (applied != uint64_t(in[k]) || g_frames[k] != frame || !console->IsRunning() ||
                console->NumFrames != frame + g_baseFrames[k]) forbidden("frame consistency");
            auto mix = [&](uint64_t& value, uint64_t observed) {
                const uint64_t row[] = {round, uint64_t(g_nCon), uint64_t(k + 1), frame, observed};
                value = XXH64(row, sizeof row, value);
            };
            mix(controls[k], applied);
            mix(air[k], radio::events[k]);
            mix(air[k], console->Wifi.GetMPClientMask() | (uint64_t(console->Wifi.GetIsMPClient()) << 32));
        }
    }

    const Vote& fingerprint() {
        if (last[0] == frame) return last;
        Words ram{};
        for (int k = 0; k < g_nCon; ++k) {
            const auto* console = g_con[k].nds;
            ram[k] = XXH64(console->MainRAM, console->MainRAMMask + 1, 0);
        }
        auto digest = [&](const Words& data) { return XXH64(data.data(), g_nCon * sizeof(uint64_t), frame); };
        const uint64_t fields[] = {1, uint64_t(g_nCon), frame, digest(controls), digest(air), digest(ram)};
        last = {frame, jlong(XXH64(fields, sizeof fields, identity)), jlong(fields[3]), jlong(fields[4]), jlong(fields[5])};
        return last;
    }
};

std::unique_ptr<Round> active;

bool ownsRound() {
    return active && active->owner == std::this_thread::get_id();
}

void* screenBuffer(JNIEnv* env, jobject screens) {
    if (env->GetDirectBufferCapacity(screens) < ScreenBytes) return nullptr;
    auto kind = env->GetObjectClass(screens);
    if (!kind) return nullptr;
    auto readOnly = env->GetMethodID(kind, "isReadOnly", "()Z");
    env->DeleteLocalRef(kind);
    if (!readOnly || env->CallBooleanMethod(screens, readOnly) || env->ExceptionCheck()) return nullptr;
    void* memory = env->GetDirectBufferAddress(screens);
    return uintptr_t(memory) % alignof(uint64_t) ? nullptr : memory;
}
}

extern "C" JNIEXPORT jint JNICALL Java_eu_emufii_dsnemul_SilverCore_begin(
        JNIEnv* env, jclass, jlong borrowed, jbyteArray sha, jint seat, jint players, jlong id) {
    std::unique_lock<std::mutex> guard(ownerGate, std::try_to_lock);
    if (!guard.owns_lock() || claimed) return WrongOwner;
    if (stopRequested.load()) return Stopped;
    if (!sha || env->GetArrayLength(sha) != 32 || borrowed < 0 || seat < 1 || players < 2 ||
        players > N || seat > players || !id) return Invalid;
    std::array<uint8_t, 32> expected{};
    env->GetByteArrayRegion(sha, 0, 32, reinterpret_cast<jbyte*>(expected.data()));
    if (env->ExceptionCheck()) return JniFailure;
    try {
        Cartridge card;
        if (!card.read(uintptr_t(borrowed), expected.data())) return BadCartridge;
        if (stopRequested.load()) return Stopped;
        claimed = true;
        auto next = std::make_unique<Round>(id, expected.data());
        next->start(seat, players, card);
        active = std::move(next);
        return 0;
    } catch (...) {
        stopRequested.store(true);
        return EngineFailure;
    }
}

extern "C" JNIEXPORT jint JNICALL Java_eu_emufii_dsnemul_SilverCore_advance(
        JNIEnv* env, jclass, jint frame, jlongArray commands, jobject screens, jshortArray sound) {
    std::unique_lock<std::mutex> guard(ownerGate, std::try_to_lock);
    if (!guard.owns_lock() || !ownsRound()) return WrongOwner;
    if (stopRequested.load()) return Stopped;
    if (frame < 1 || uint32_t(frame) != active->frame + 1) return WrongFrame;
    if (!commands || env->GetArrayLength(commands) != g_nCon ||
        (sound && env->GetArrayLength(sound) < jsize(presentation::samples.size()))) return Invalid;
    void* pixels = screens ? screenBuffer(env, screens) : nullptr;
    if (screens && !pixels) return Invalid;
    Commands values{};
    env->GetLongArrayRegion(commands, 0, g_nCon, values.data());
    if (env->ExceptionCheck()) return JniFailure;
    for (int k = 0; k < g_nCon; ++k) if (!valid(values[k])) return Invalid;
    try {
        active->advance(values);
        if (pixels) presentation::copy(pixels, frame);
        if (sound && presentation::pairs) {
            env->SetShortArrayRegion(sound, 0, presentation::pairs * 2, presentation::samples.data());
            if (env->ExceptionCheck()) {
                stopRequested.store(true);
                return JniFailure;
            }
        }
        return sound ? presentation::pairs : 0;
    } catch (...) {
        stopRequested.store(true);
        return EngineFailure;
    }
}

extern "C" JNIEXPORT jint JNICALL Java_eu_emufii_dsnemul_SilverCore_fingerprint(
        JNIEnv* env, jclass, jint frame, jlongArray out) {
    std::unique_lock<std::mutex> guard(ownerGate, std::try_to_lock);
    if (!guard.owns_lock() || !ownsRound()) return WrongOwner;
    if (stopRequested.load()) return Stopped;
    if (frame < 0 || uint32_t(frame) != active->frame) return WrongFrame;
    if (!out || env->GetArrayLength(out) != FingerprintLongs) return Invalid;
    env->SetLongArrayRegion(out, 0, FingerprintLongs, active->fingerprint().data());
    return env->ExceptionCheck() ? JniFailure : 0;
}

extern "C" JNIEXPORT void JNICALL Java_eu_emufii_dsnemul_SilverCore_requestStop(JNIEnv*, jclass) {
    stopRequested.store(true);
}

extern "C" JNIEXPORT jint JNICALL Java_eu_emufii_dsnemul_SilverCore_release(JNIEnv*, jclass) {
    std::unique_lock<std::mutex> guard(ownerGate, std::try_to_lock);
    if (!guard.owns_lock() || !ownsRound()) return WrongOwner;
    active.reset();
    return 0;
}
