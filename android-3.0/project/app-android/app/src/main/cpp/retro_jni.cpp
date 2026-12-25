// JNI bridge for eu.emufii.app.retro.RetroEngine: one libretro core and, in a session, one
// LockstepSession, driven on a thread of their own. Kotlin owns the window, the pad and the
// lifecycle; nothing here decides whether a launch is allowed.

#include <android/log.h>
#include <android/native_window_jni.h>
#include <dlfcn.h>
#include <jni.h>
#include <sys/system_properties.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <iterator>
#include <map>
#include <limits>
#include <memory>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#include "lockstep/libretro_core.h"
#include "lockstep/session.h"
#include "lockstep/transport.h"
#include "lockstep/util.h"
#include "retro_audio.h"
#include "retro_frame_generation.h"
#include "retro_jingle.h"
#include "retro_pacing.h"
#include "retro_video.h"
#if EMUFII_DOLPHIN
#include "dolphin_plugin.h"
#include "companion_prepare_jni.h"
#endif
#if EMUFII_N64
#include <adrenotools/driver.h>
#include "n64_core.h"
#include "n64_options.h"
#endif

#define TAG "EmufiiRetro"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)

namespace {

using Clock = std::chrono::steady_clock;

// Phases read by Kotlin; the numbers are RetroEngine.Phase's.
enum Phase { kLobby = 0, kRunning = 1, kStalled = 2, kFailed = 3, kSolo = 4, kStopped = 5, kConfirmFresh = 6 };

struct Retro {
  // One of the two owns the core; core and sram point into it.
  std::unique_ptr<lockstep::LibretroCore> retro;
  bool classic = false;
  bool gameLink = false;
#if EMUFII_N64
  std::unique_ptr<N64Core> n64;
#endif
#if EMUFII_DOLPHIN
  std::unique_ptr<DolphinPlugin> dolphin;
#endif
  std::mutex padLock;
  uint8_t input[lockstep::kMaxInputSize] = {};
  float pointerX = std::numeric_limits<float>::quiet_NaN();
  float pointerY = std::numeric_limits<float>::quiet_NaN();
  lockstep::Core* core = nullptr;
  lockstep::SaveRam* sram = nullptr;
  lockstep::Identity id;
  double fps = 60.0;
  double rate = 48000.0;
  uint16_t jingleConfirm = 0;
  lockstep::UdpSocket sock;
  std::unique_ptr<lockstep::Transport> net;
  std::unique_ptr<lockstep::RoomProgress> roomProgress;
  std::unique_ptr<lockstep::LockstepSession> session;
  std::thread thread;
  std::atomic<bool> quit{false};

  std::mutex winLock;
  ANativeWindow* window = nullptr;
  int winW = 0, winH = 0, winFmt = -1;
  std::atomic<uint64_t> videoSize{0};
  std::atomic<uint64_t> surfaceGeneration{0};
  std::unique_ptr<RetroFrameGeneration> frameGeneration;
  std::atomic<bool> frameGenerationPaused{true};
  RetroVideo video;
  AudioOut audio;
  AudioPump audioPump;
  bool clockedAudio = false;

  std::mutex errLock;
  std::string error;
  std::atomic<int> phase{kLobby};
  std::atomic<int> freshVote{0};
  std::atomic<uint32_t> frame{0};
  std::atomic<int> delay{0}, waitingOn{0}, maxRtt{0}, active{0};
  std::atomic<double> lead{0};
  std::atomic<uint64_t> stalls{0}, resyncs{0};

  std::string savePath;
  bool persistSave = false;

  bool asyncVideo() const { return retro || frameGeneration || (session && classic); }

  void fail(const std::string& why) {
    {
      std::lock_guard<std::mutex> l(errLock);
      error = why;
    }
    phase = kFailed;
    LOGI("failed: %s", why.c_str());
  }
};

std::string str(JNIEnv* env, jstring s) {
  if (!s) return {};
  const char* c = env->GetStringUTFChars(s, nullptr);
  std::string out(c);
  env->ReleaseStringUTFChars(s, c);
  return out;
}

Retro* self(jlong h) { return reinterpret_cast<Retro*>(h); }

void sampleInput(Retro* r, int seat, uint8_t* out, size_t size) {
  float u, v;
  {
    std::lock_guard<std::mutex> lock(r->padLock);
    memcpy(out, r->input, size);
    u = r->pointerX; v = r->pointerY;
  }
#if EMUFII_DOLPHIN
  if (r->dolphin) r->dolphin->pointer(seat, u, v, out);
#endif
}

void draw(Retro* r, const uint8_t* src, int w, int h, int pitch, int fmt, uint64_t surface) {
  std::lock_guard<std::mutex> l(r->winLock);
  if (!r->window || surface != r->surfaceGeneration.load() || !src || w <= 0 || h <= 0) return;
  // RGB565 goes to the window as it is; XRGB8888 and 0RGB1555 are converted row by row.
  int want = fmt == 1 ? WINDOW_FORMAT_RGBX_8888 : WINDOW_FORMAT_RGB_565;
  if (w != r->winW || h != r->winH || want != r->winFmt) {
    ANativeWindow_setBuffersGeometry(r->window, w, h, want);
    r->winW = w;
    r->winH = h;
    r->winFmt = want;
    r->videoSize.store((uint64_t(w) << 32) | uint32_t(h), std::memory_order_relaxed);
  }
  ANativeWindow_Buffer buf;
  if (ANativeWindow_lock(r->window, &buf, nullptr) != 0) return;
  if (buf.width < w || buf.height < h) {
    ANativeWindow_unlockAndPost(r->window);
    return;
  }
  for (int y = 0; y < h; y++) {
    const uint8_t* row = src + size_t(y) * pitch;
    if (fmt == 1) {
      auto* dst = static_cast<uint8_t*>(buf.bits) + size_t(y) * buf.stride * 4;
      for (int x = 0; x < w; x++) {
        uint32_t p = reinterpret_cast<const uint32_t*>(row)[x];
        dst[x * 4] = uint8_t(p >> 16);
        dst[x * 4 + 1] = uint8_t(p >> 8);
        dst[x * 4 + 2] = uint8_t(p);
        dst[x * 4 + 3] = 0xFF;
      }
    } else {
      auto* dst = static_cast<uint16_t*>(buf.bits) + size_t(y) * buf.stride;
      if (fmt == 2) {
        memcpy(dst, row, size_t(w) * 2);
      } else {
        for (int x = 0; x < w; x++) {
          uint16_t p = reinterpret_cast<const uint16_t*>(row)[x];
          dst[x] = uint16_t((p & 0x7FE0) << 1 | (p & 0x0200) >> 4 | (p & 0x1F));
        }
      }
    }
  }
  ANativeWindow_unlockAndPost(r->window);
}

void present(Retro* r) {
  int w = 0, h = 0, pitch = 0, fmt = 0;
  const uint8_t* src = r->core->video(w, h, pitch, fmt);
  if (!r->clockedAudio) {
    const int16_t* samples = nullptr;
    size_t frames = r->core->audio(samples);
    if (frames) r->audio.push(samples, frames);
  }
  const auto surface = r->surfaceGeneration.load();
  if (r->frameGeneration) {
    const auto captured = r->frameGenerationPaused ? Clock::time_point{} : Clock::now();
    r->video.submit(src, w, h, pitch, fmt, surface, r->frame.load(), captured);
  } else if (r->asyncVideo()) r->video.submit(src, w, h, pitch, fmt, surface);
  else draw(r, src, w, h, pitch, fmt, surface);
}

void publish(Retro* r) {
  auto& s = *r->session;
  auto& st = s.stats();
  r->frame = s.frame();
  r->delay = s.productionDelay();
  r->waitingOn = s.waitingOn();
  r->active = s.activeSeats();
  r->stalls = st.stalls;
  r->resyncs = st.resyncs;
  int rtt = 0;
  for (int v : st.rttMs) rtt = std::max(rtt, v);
  r->maxRtt = rtt;
  r->lead = s.lead();
}

// A peer ahead of the others by `lead` frames stretches each frame a little until it is back level:
// 3% per frame of lead past a quarter frame, at most 6%, so a 1.5-frame lead is gone in about a second
// and the picture never visibly slows.
std::chrono::nanoseconds stretch(std::chrono::nanoseconds period, double lead) {
  double k = std::clamp((lead - 0.25) * 0.03, 0.0, 0.06);
  return std::chrono::nanoseconds(int64_t(double(period.count()) * k));
}

void loop(Retro* r) {
  auto period = std::chrono::nanoseconds(int64_t(1e9 / r->fps));
  auto next = Clock::now();
  RetroPacing pacing;
  size_t inSize = r->core->inputSize();
  uint8_t bytes[lockstep::kMaxInputSize] = {};
  auto windowStart = Clock::now();
  auto stalledSince = Clock::time_point{};
  Clock::duration busy{};
  Clock::duration stepping{}, presenting{};
  Clock::duration peakStep{}, peakPresent{}, peakGap{}, peakWait{};
  auto lastPresented = Clock::time_point{};
  int shown = 0;
  bool paced = false;
  bool waited = false;
  double peakLead = 0;

  while (!r->quit) {
    bool ran = false;
    auto began = Clock::now();
    if (r->session) {
      lockstep::StepResult s = r->session->step(2);
      publish(r);
      if (s == lockstep::StepResult::Failed) {
        r->fail(r->session->error());
        return;
      }
      ran = s == lockstep::StepResult::Ran;
      if (ran) {
        if (stalledSince != Clock::time_point{}) peakWait = std::max(peakWait, Clock::now() - stalledSince);
        r->phase = kRunning;
        stalledSince = {};
      } else if (s == lockstep::StepResult::Stalled) {
        waited = true;
        if (stalledSince == Clock::time_point{}) stalledSince = Clock::now();
        if (r->phase == kRunning && Clock::now() - stalledSince >= std::chrono::milliseconds(500))
          r->phase = kStalled;
      } else {
        stalledSince = {};
        if (s == lockstep::StepResult::Lobby || s == lockstep::StepResult::Syncing)
          r->phase = r->session->waitingForFreshStart() ? kConfirmFresh : kLobby;
      }
    } else {
      sampleInput(r, 1, bytes, inSize);
      r->core->setInput(1, bytes);
      r->core->runFrame(false);
      r->frame = r->frame + 1;
      ran = true;
    }
    if (!ran) {
      if (r->phase == kLobby || r->phase == kConfirmFresh) next = Clock::now();
      continue;
    }
#if EMUFII_DOLPHIN
    if (r->dolphin) {
      r->fps = r->dolphin->fps();
      period = std::chrono::nanoseconds(int64_t(1e9 / r->fps));
    }
#endif
    auto stepped = Clock::now();
    present(r);
    auto t = Clock::now();
    peakStep = std::max(peakStep, stepped - began);
    peakPresent = std::max(peakPresent, t - stepped);
    if (lastPresented != Clock::time_point{}) peakGap = std::max(peakGap, t - lastPresented);
    lastPresented = t;
    busy += t - began;
    stepping += stepped - began;
    presenting += t - stepped;
    if (++shown, t - windowStart >= std::chrono::seconds(5)) {
      double secs = std::chrono::duration<double>(t - windowStart).count();
      int width = 0, height = 0, pitch = 0, format = 0;
      const uint8_t* image = r->core->video(width, height, pitch, format);
      unsigned lit = 0;
      if (image && width > 0 && height > 0) {
        for (int y = 0; y < height; y += std::max(1, height / 32)) {
          for (int x = 0; x < width; x += std::max(1, width / 32)) {
            const uint8_t* pixel = image + size_t(y) * pitch + x * (format == 1 ? 4 : 2);
            if (format == 1 ? std::max({pixel[0], pixel[1], pixel[2]}) > 16 :
                (*reinterpret_cast<const uint16_t*>(pixel) & (format == 2 ? 0xf7de : 0x7bde)) != 0) lit++;
          }
        }
      }
      LOGI("fps=%.1f frame=%u busy=%.2f ms/frame delay=%d stalls=%llu resyncs=%llu rtt=%d", shown / secs,
           unsigned(r->frame), std::chrono::duration<double, std::milli>(busy).count() / shown, int(r->delay),
           (unsigned long long)r->stalls, (unsigned long long)r->resyncs, int(r->maxRtt));
      LOGI("video=%dx%d format=%d lit=%u", width, height, format, lit);
      LOGI("audio queued=%.1f ms underruns=%llu dropped=%llu", 1000.0 * r->audio.queuedFrames() / r->rate,
           (unsigned long long)r->audio.underruns(), (unsigned long long)r->audio.droppedFrames());
      LOGI("audio rate_correction=%d ppm hardware_underruns=%d callback_max=%d frames",
           r->audio.rateCorrectionPpm(), r->audio.hardwareUnderruns(), r->audio.maxCallbackFrames());
      if (r->clockedAudio) LOGI("audio source=clocked_dolphin pulls=%llu misses=%llu silent_frames=%llu longest_silence_ms=%.1f",
          (unsigned long long)r->audioPump.pulls(), (unsigned long long)r->audioPump.misses(),
          (unsigned long long)r->audioPump.silentFrames(), 1000.0 * r->audioPump.longestSilence() / r->rate);
      LOGI("step=%.2f present=%.2f ms/frame target=%.4f",
           std::chrono::duration<double, std::milli>(stepping).count() / shown,
           std::chrono::duration<double, std::milli>(presenting).count() / shown, r->fps);
      LOGI("peaks step=%.2f present=%.2f gap=%.2f input_wait=%.2f ms lead=%.2f max_lead=%.2f frames",
           std::chrono::duration<double, std::milli>(peakStep).count(),
           std::chrono::duration<double, std::milli>(peakPresent).count(),
           std::chrono::duration<double, std::milli>(peakGap).count(),
           std::chrono::duration<double, std::milli>(peakWait).count(), double(r->lead), peakLead);
      if (r->session) LOGI("sync checks=%llu mismatches=%llu seats=%x",
          (unsigned long long)r->session->stats().crcChecks,
          (unsigned long long)r->session->stats().crcMismatches, unsigned(r->active));
      shown = 0;
      busy = {};
      stepping = presenting = {};
      peakStep = peakPresent = peakGap = peakWait = {};
      peakLead = 0;
      windowStart = t;
    }
    const double lead = r->session ? r->lead.load() : 0;
    peakLead = std::max(peakLead, lead);
    const auto extra = stretch(period, lead);
    if (r->session && r->classic) {
      next = pacing.deadline(began, t, period, extra, !r->retro);
    } else {
      if (waited) next = t;
      next += period + extra;
      if (!paced || t - next > std::chrono::milliseconds(250)) next = t;
    }
    waited = false;
    paced = true;
    // Keep the network served while waiting: a lost window is resent within 8 ms, not a frame later.
    while (r->session && (t = Clock::now()) < next) {
      int left = int(std::chrono::duration_cast<std::chrono::milliseconds>(next - t).count());
      if (left <= 0) break;
      r->session->service(std::min(left, 2));
    }
    std::this_thread::sleep_until(next);
  }
}

bool readFile(const std::string& path, std::vector<uint8_t>* out) {
  std::ifstream f(path, std::ios::binary);
  if (!f) return false;
  out->assign(std::istreambuf_iterator<char>(f), {});
  return true;
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_eu_emufii_app_retro_RetroEngine_nativeOpen(
    JNIEnv* env, jclass, jstring corePath, jstring system, jstring romPath, jstring systemDir,
    jstring saveDir, jobjectArray options, jint seats, jlong checksum, jobject initialSurface, jbyteArray gbaBios,
    jobjectArray soloOptions, jobjectArray error) {
  auto r = std::make_unique<Retro>();
  std::string sys = str(env, system), err;
  auto refuse = [&](const std::string& why) {
    env->SetObjectArrayElement(error, 0, env->NewStringUTF(why.c_str()));
    return jlong(0);
  };
  if (gbaBios && (sys != "gba" || env->GetArrayLength(gbaBios) != 16384)) return refuse("invalid GBA BIOS");
  auto readOptions = [&](jobjectArray entries) {
    std::map<std::string, std::string> result;
    for (jsize i = 0, n = entries ? env->GetArrayLength(entries) : 0; i < n; i++) {
      auto entry = static_cast<jstring>(env->GetObjectArrayElement(entries, i));
      auto kv = str(env, entry);
      env->DeleteLocalRef(entry);
      auto eq = kv.find('=');
      if (eq != std::string::npos) result[kv.substr(0, eq)] = kv.substr(eq + 1);
    }
    return result;
  };

  if (sys == "gc" || sys == "wii") {
#if EMUFII_DOLPHIN
    ANativeWindow* initialWindow = initialSurface ? ANativeWindow_fromSurface(env, initialSurface) : nullptr;
    if (!initialWindow) return refuse("GameCube/Wii requires a ready game display; reopen the game");
    r->dolphin = std::make_unique<DolphinPlugin>(str(env, romPath), str(env, saveDir),
                                               str(env, systemDir) + "/Sys", sys == "wii", seats, initialWindow);
    if (!r->dolphin->ok()) {
      std::string why = r->dolphin->error();
      r->dolphin.reset();
      ANativeWindow_release(initialWindow);
      return refuse(why);
    }
    r->window = initialWindow;
    r->id.coreId = sys == "wii" ? "EmufiiDolphin-Wii" : "EmufiiDolphin-GC";
    r->id.coreVersion = r->dolphin->version();
    r->id.romCrc = uint32_t(checksum);
    std::string desc = sys + "-seats=" + std::to_string(seats);
    r->id.optionsHash = lockstep::fnv1a64(reinterpret_cast<const uint8_t*>(desc.data()), desc.size());
    r->id.state0Hash = r->dolphin->hash();
    r->fps = r->dolphin->fps();
    r->core = r->dolphin.get();
#else
    return refuse("this build carries no GameCube/Wii core (arm64 only)");
#endif
  } else if (sys == "n64" || sys == "n64-jingle") {
#if EMUFII_N64
    // The file every peer of this build loads; it enters the handshake whole, with the seat count.
    std::string cfgPath = str(env, systemDir) + "/core-options.cfg";
    std::ofstream(cfgPath, std::ios::binary | std::ios::trunc) << kN64Options;
    N64Core::Config cfg;
    cfg.corePath = str(env, corePath);
    cfg.romPath = str(env, romPath);
    cfg.dataDir = str(env, systemDir);
    cfg.optionsPath = cfgPath;
    cfg.seats = seats;
    cfg.supportsEarlyDeinit = true;
    if (sys == "n64") cfg.overrides = readOptions(soloOptions);
    if (sys == "n64-jingle") {
      cfg.overrides["mupen64plus-rsp-plugin"] = "parallel";
      for (const char* filter : {"vi-aa", "vi-bilinear", "divot-filter", "gamma-dither", "dither-filter"})
        cfg.overrides[std::string("mupen64plus-parallel-rdp-") + filter] = "False";
    }
    char platform[PROP_VALUE_MAX] = {};
    __system_property_get("ro.board.platform", platform);
    if (std::string(platform) == "kalama") {
      // A740's stock compiler rejects RDP shaders; Turnip lowers the required 8-bit buffer accesses.
      setenv("FD_DEV_FEATURES", "storage_8bit=1", 1);
      setenv("PARALLEL_RDP_SMALL_TYPES", "0", 1);
      size_t slash = cfg.corePath.find_last_of('/');
      if (slash == std::string::npos) return refuse("N64 Vulkan driver directory is missing");
      std::string driverDir = cfg.corePath.substr(0, slash + 1);
      cfg.vulkanLibrary = adrenotools_open_libvulkan(RTLD_NOW | RTLD_LOCAL, ADRENOTOOLS_DRIVER_CUSTOM,
          nullptr, driverDir.c_str(), driverDir.c_str(), "libemufii_turnip.so", nullptr, nullptr);
      if (!cfg.vulkanLibrary) return refuse("N64 Turnip driver could not be loaded");
      cfg.requiredVulkanDevicePrefix = "Turnip ";
    }
    r->n64 = std::make_unique<N64Core>(cfg);
    if (!r->n64->ok()) return refuse(r->n64->error());
    if (sys == "n64") {
      r->classic = true;
      const auto& rom = r->n64->romImage();
      std::string desc = std::string(kN64Options) + "\nseats=" + std::to_string(seats);
      r->id.coreId = r->n64->libraryName();
      r->id.coreVersion = r->n64->libraryVersion();
      r->id.romCrc = lockstep::crc32(rom.data(), rom.size());
      r->id.optionsHash = lockstep::fnv1a64(reinterpret_cast<const uint8_t*>(desc.data()), desc.size());
      r->id.state0Hash = r->n64->hash();
    }
    r->fps = r->n64->fps();
    r->rate = r->n64->sampleRate();
    r->core = r->n64.get();
    r->sram = r->n64.get();
    LOGI("Vulkan device: %s", r->n64->vulkanDeviceName().c_str());
#else
    return refuse("this build carries no N64 core (arm64 only)");
#endif
  } else {
    lockstep::LibretroOptions opt;
    opt.corePath = str(env, corePath);
    opt.system = sys;
    r->gameLink = lockstep::isGameLink(sys);
    if (r->gameLink && seats != 2) return refuse("Game Link requires two players");
    r->classic = r->gameLink || sys == "nes" || sys == "snes" || sys == "sms" || sys == "md";
    opt.systemDir = str(env, systemDir);
    opt.saveDir = str(env, saveDir);
    opt.options = readOptions(options);
    if (!r->gameLink) opt.soloOptions = readOptions(soloOptions);
    if (sys == "nes" && seats > 2) {
      opt.portDevices[2] = lockstep::kRetroGamepad;
      opt.portDevices[3] = lockstep::kRetroGamepad;
    }
    r->retro = std::make_unique<lockstep::LibretroCore>(opt);
    const auto game = str(env, romPath);
    if (!r->retro->open(&err)) return refuse(err);
    if (seats > r->retro->seats()) return refuse("Too many players for this core");
    std::vector<uint8_t> firmware;
    if (gbaBios) {
      firmware.resize(env->GetArrayLength(gbaBios));
      env->GetByteArrayRegion(gbaBios, 0, firmware.size(), reinterpret_cast<jbyte*>(firmware.data()));
      if (env->ExceptionCheck()) return 0;
    }
    if (!r->retro->loadGame(game, &err, firmware)) return refuse(err);
    if (game.size() >= 4 && game.compare(game.size() - 4, 4, ".gba") == 0) r->jingleConfirm = 1u << 8;
    r->id = r->retro->identity();
    if (r->gameLink && r->id.romCrc != uint32_t(checksum)) return refuse("Game Link cartridge changed");
    r->fps = r->retro->fps();
    r->rate = r->retro->sampleRate();
    r->core = r->retro.get();
    if (!r->gameLink) r->sram = r->retro.get();
  }
  auto& id = r->id;
  LOGI("%s %s rom=%08x options=%016llx state0=%016llx fps=%.4f rate=%.1f", id.coreId.c_str(),
       id.coreVersion.c_str(), id.romCrc, (unsigned long long)id.optionsHash,
       (unsigned long long)id.state0Hash, r->fps, r->rate);
  return reinterpret_cast<jlong>(r.release());
}

JNIEXPORT jobjectArray JNICALL Java_eu_emufii_app_retro_RetroEngine_nativeCoreOptions(
    JNIEnv* env, jclass, jlong h) {
  std::vector<std::string> entries;
  const auto* r = self(h);
  if (r->retro) {
    for (const auto& [key, option] : r->retro->variables()) {
      if (option.choices.size() < 2) continue;
      entries.push_back(key);
      entries.push_back(option.label);
      std::string values;
      for (const auto& choice : option.choices) {
        if (!values.empty()) values += '|';
        values += choice;
      }
      entries.push_back(std::move(values));
    }
  }
  auto type = env->FindClass("java/lang/String");
  if (!type) return nullptr;
  auto result = env->NewObjectArray(static_cast<jsize>(entries.size()), type, nullptr);
  if (!result) return nullptr;
  for (jsize i = 0; i < static_cast<jsize>(entries.size()); i++) {
    auto entry = env->NewStringUTF(entries[i].c_str());
    if (!entry) return nullptr;
    env->SetObjectArrayElement(result, i, entry);
    env->DeleteLocalRef(entry);
  }
  return result;
}

/**
 * hub empty: solo. isHost: binds port and is the hub every guest reaches through the tunnel.
 * Otherwise a guest sending everything to hub ("10.66.1.1:port"). Returns null or the refusal.
 */
JNIEXPORT jstring JNICALL Java_eu_emufii_app_retro_RetroEngine_nativeStart(
    JNIEnv* env, jclass, jlong h, jint sessionId, jint seat, jboolean isHost, jstring hub, jint port,
    jint expectedSeats, jint fixedDelay, jstring savePath, jboolean persistSave, jboolean frameGeneration) {
  Retro* r = self(h);
  std::string err;
  r->savePath = str(env, savePath);
  const std::string hubAddr = str(env, hub);
  const bool inputsOnly = r->classic && (isHost || !hubAddr.empty());
  if (r->gameLink) {
    if (!inputsOnly || expectedSeats != 3 || seat != (isHost ? 1 : 2))
      return env->NewStringUTF("Game Link requires a host and one guest");
    r->retro->setLinkSeat(seat);
  }
  r->persistSave = persistSave && !inputsOnly;
  std::vector<uint8_t> save;
  if (inputsOnly && persistSave && r->sram && r->sram->saveRamSize() && !r->savePath.empty()) {
    const auto core = r->id.coreId + "/" + r->id.coreVersion + "/" + std::to_string(r->id.optionsHash);
    const auto key = lockstep::fnv1a64(reinterpret_cast<const uint8_t*>(core.data()), core.size());
    r->roomProgress = std::make_unique<lockstep::RoomProgress>(*r->sram);
    if (!r->roomProgress->open(r->savePath + ".room2-" + std::to_string(key)))
      return env->NewStringUTF("could not open this room's local save");
  } else if (!inputsOnly && r->sram && !r->savePath.empty() && r->sram->saveRamSize() &&
             readFile(r->savePath, &save)) {
    save.resize(r->sram->saveRamSize(), 0);
    r->sram->writeSaveRam(save.data(), save.size());
  }

  if (hubAddr.empty() && !isHost) {
    r->phase = kSolo;
  } else {
    lockstep::NetAddr addr;
    if (!isHost && !lockstep::UdpSocket::resolve(hubAddr, &addr, &err)) return env->NewStringUTF(err.c_str());
    if (!r->sock.open(isHost ? uint16_t(port) : 0, &err)) return env->NewStringUTF(err.c_str());
    if (isHost) r->net = std::make_unique<lockstep::HubTransport>(r->sock, uint32_t(sessionId), 5000, inputsOnly);
    else r->net = std::make_unique<lockstep::ClientTransport>(r->sock, addr);

    lockstep::SessionConfig cfg;
    cfg.sessionId = uint32_t(sessionId);
    cfg.mySeat = seat;
    cfg.isHost = isHost;
    cfg.hostIsHub = true;
    cfg.expectedSeats = uint8_t(expectedSeats);
    cfg.fixedDelay = fixedDelay;
    cfg.inputsOnly = inputsOnly;
    cfg.roomProgress = r->roomProgress.get();
    cfg.freshStartVote = [r] { return r->freshVote.load(); };
    cfg.adaptiveDelay = r->classic;
    if (cfg.adaptiveDelay) cfg.maxJitterDelay = 4;
    cfg.frameMs = 1000.0 / r->fps;
    cfg.log = [](const std::string& s) { LOGI("%s", s.c_str()); };
    r->session = std::make_unique<lockstep::LockstepSession>(*r->core, *r->net, cfg, r->id,
                                                             r->sram);
    size_t inSize = r->core->inputSize();
    r->session->setInputSource([r, inSize, seat](uint32_t, uint8_t* out) {
      sampleInput(r, seat, out, inSize);
    });
  }
  int maxAudioMs = 120, primeAudioMs = 50;
  bool correctAudioClock = true;
#if EMUFII_DOLPHIN
  bool clockedAudio = false;
  if (r->dolphin) {
    clockedAudio = r->dolphin->hasClockedAudio();
    correctAudioClock = !clockedAudio;
    if (!clockedAudio) { maxAudioMs = 180; primeAudioMs = 100; }
  }
#endif
  const bool audioOpened = r->audio.start(int(r->rate + 0.5), maxAudioMs, primeAudioMs, correctAudioClock);
  if (!audioOpened) LOGI("audio output unavailable");
#if EMUFII_DOLPHIN
  if (audioOpened && clockedAudio) {
    r->clockedAudio = true;
    r->audioPump.start(r->audio, [](void* context, int16_t* out, size_t frames) {
      return static_cast<DolphinPlugin*>(context)->mix(out, frames);
    }, r->dolphin.get());
    LOGI("audio source=clocked_dolphin");
  }
#endif
  const auto display = [r](const RetroVideo::Frame& frame) {
    draw(r, frame.pixels.data(), frame.width, frame.height, frame.pitch, frame.format, frame.surface);
  };
#if EMUFII_N64
  if (frameGeneration && r->n64 && hubAddr.empty() && !isHost && expectedSeats == 1 &&
      r->fps >= 58.0 && r->fps <= 62.0) {
    r->frameGeneration = std::make_unique<RetroFrameGeneration>(display);
  }
#else
  (void)frameGeneration;
#endif
  if (r->frameGeneration) {
    r->video.start([r](RetroVideo::Frame& frame) { r->frameGeneration->present(frame); });
  } else if (r->asyncVideo()) r->video.start(display);
  r->thread = std::thread(loop, r);
  return nullptr;
}

JNIEXPORT void JNICALL Java_eu_emufii_app_retro_RetroEngine_nativeFreshStartVote(JNIEnv*, jclass, jlong h,
                                                                               jboolean accept) {
  self(h)->freshVote = accept ? 1 : -1;
}

JNIEXPORT void JNICALL Java_eu_emufii_app_retro_RetroEngine_nativeSetSurface(JNIEnv* env, jclass, jlong h,
                                                                           jobject surface) {
  Retro* r = self(h);
  std::lock_guard<std::mutex> l(r->winLock);
  ANativeWindow* next = surface ? ANativeWindow_fromSurface(env, surface) : nullptr;
  LOGI("video surface attached=%d", next != nullptr);
#if EMUFII_DOLPHIN
  if (r->dolphin) r->dolphin->surface(next);
#endif
  if (r->window) ANativeWindow_release(r->window);
  r->window = next;
  ++r->surfaceGeneration;
  r->winW = r->winH = 0;
  r->winFmt = -1;
}

JNIEXPORT void JNICALL Java_eu_emufii_app_retro_RetroEngine_nativeSetFrameGenerationPaused(
    JNIEnv*, jclass, jlong h, jboolean paused) {
  Retro* r = self(h);
  if (!r->frameGeneration || r->frameGenerationPaused.exchange(paused) == paused) return;
  ++r->surfaceGeneration;
}

JNIEXPORT void JNICALL Java_eu_emufii_app_retro_RetroEngine_nativeSetPad(JNIEnv*, jclass, jlong h, jint bits) {
  Retro* r = self(h);
  std::lock_guard<std::mutex> lock(r->padLock);
  for (int i = 0; i < 4; i++) r->input[i] = uint8_t(uint32_t(bits) >> (8 * i));
}

JNIEXPORT jlong JNICALL Java_eu_emufii_app_retro_RetroEngine_nativeVideoSize(JNIEnv*, jclass, jlong h) {
  return static_cast<jlong>(self(h)->videoSize.load(std::memory_order_relaxed));
}

JNIEXPORT void JNICALL Java_eu_emufii_app_retro_RetroEngine_nativeViewport(
    JNIEnv* env, jclass, jlong h, jintArray out) {
  jint rectangle[6] = {};
#if EMUFII_DOLPHIN
  Retro* r = self(h);
  if (r->dolphin) r->dolphin->viewport(rectangle);
#endif
  env->SetIntArrayRegion(out, 0, 6, rectangle);
}

#ifndef EMUFII_NO_COMPANION
extern "C" JNIEXPORT jfloatArray JNICALL Java_eu_emufii_app_retro_RetroEngine_nativeCompanion(
    JNIEnv* env, jclass, jlong handle) {
#if EMUFII_DOLPHIN
  auto* r = reinterpret_cast<Retro*>(handle);
  float snapshot[160];
  if (!r || !r->dolphin || !r->dolphin->companion(snapshot, 160)) return nullptr;
  auto output = env->NewFloatArray(160);
  if (output) env->SetFloatArrayRegion(output, 0, 160, snapshot);
  return output;
#else
  return nullptr;
#endif
}

extern "C" JNIEXPORT jbyteArray JNICALL Java_eu_emufii_app_retro_RetroEngine_nativeCompanionWorld(
    JNIEnv* env, jclass, jlong handle, jlong knownMesh) {
#if EMUFII_DOLPHIN
  auto* r = reinterpret_cast<Retro*>(handle);
  if (!r || !r->dolphin || knownMesh < 0) return nullptr;
  try {
    const size_t size = r->dolphin->companionWorld(nullptr, 0, uint64_t(knownMesh));
    if (size < 96 || size > 96 + 40000 * 11 * sizeof(float)) return nullptr;
    std::vector<uint8_t> packet(size);
    if (r->dolphin->companionWorld(packet.data(), packet.size(), uint64_t(knownMesh)) != size) return nullptr;
    auto result = env->NewByteArray(jsize(size));
    if (result) env->SetByteArrayRegion(result, 0, jsize(size), reinterpret_cast<const jbyte*>(packet.data()));
    return result;
  } catch (const std::exception&) { return nullptr; }
#else
  return nullptr;
#endif
}

extern "C" JNIEXPORT jbyteArray JNICALL Java_eu_emufii_app_retro_RetroEngine_nativeCompanionGalaxy(
    JNIEnv* env, jclass, jlong handle) {
#if EMUFII_DOLPHIN
  auto* r = reinterpret_cast<Retro*>(handle);
  if (!r || !r->dolphin) return nullptr;
  try {
    const size_t size = r->dolphin->companionGalaxy(nullptr, 0);
    if (size < 96 + 6364 + 3088 || size > 96 + 6364 + 3088 + 4096 * 72) return nullptr;
    std::vector<uint8_t> packet(size);
    if (r->dolphin->companionGalaxy(packet.data(), packet.size()) != size) return nullptr;
    auto result = env->NewByteArray(jsize(size));
    if (result) env->SetByteArrayRegion(result, 0, jsize(size), reinterpret_cast<const jbyte*>(packet.data()));
    return result;
  } catch (const std::exception&) { return nullptr; }
#else
  return nullptr;
#endif
}
extern "C" JNIEXPORT void JNICALL Java_eu_emufii_app_retro_RetroEngine_nativeCompanionGalaxyAssets(
    JNIEnv* env, jclass, jlong handle, jstring root) {
#if EMUFII_DOLPHIN
  auto* r = reinterpret_cast<Retro*>(handle);
  if (r && r->dolphin) r->dolphin->companionGalaxyAssets(str(env, root));
#endif
}

// Optional TEST diagnostics only. No ABI3/core-option/savestate field is changed.
extern "C" JNIEXPORT jintArray JNICALL Java_eu_emufii_app_retro_RetroEngine_nativeGalaxyStatusForTest(
    JNIEnv* env, jclass, jlong handle) {
#if EMUFII_DOLPHIN && !defined(NDEBUG)
  auto* r = reinterpret_cast<Retro*>(handle);
  uint32_t words[16] = {};
  if (!r || !r->dolphin || !r->dolphin->galaxyTestStatus(words, 16)) return nullptr;
  auto out = env->NewIntArray(16);
  if (out) env->SetIntArrayRegion(out, 0, 16, reinterpret_cast<const jint*>(words));
  return out;
#else
  return nullptr;
#endif
}
extern "C" JNIEXPORT jboolean JNICALL Java_eu_emufii_app_retro_RetroEngine_nativeRequestOriginalCaptureForTest(
    JNIEnv*, jclass, jlong handle, jlong token, jint profile, jint ttlXfb) {
#if EMUFII_DOLPHIN && !defined(NDEBUG)
  auto* r = reinterpret_cast<Retro*>(handle);
  return r && r->dolphin && token > 0 && (profile >= 1 && profile <= 3) && ttlXfb >= 1 && ttlXfb <= 120 &&
      r->dolphin->requestOriginalCapture(uint64_t(token), uint32_t(profile), uint32_t(ttlXfb));
#else
  return false;
#endif
}
extern "C" JNIEXPORT jbyteArray JNICALL Java_eu_emufii_app_retro_RetroEngine_nativeGpuCandidateForTest(
    JNIEnv* env, jclass, jlong handle, jlong knownSequence) {
#if EMUFII_DOLPHIN && !defined(NDEBUG)
  auto* r = reinterpret_cast<Retro*>(handle);
  if (!r || !r->dolphin || knownSequence < 0 || env->ExceptionCheck()) return nullptr;
  try {
    const size_t size = r->dolphin->copyGpuCandidate(nullptr, 0, uint64_t(knownSequence));
    if (size < 128 || size > 128 + 2048 * 2048 * 4) return nullptr;
    std::vector<uint8_t> packet(size);
    // Contention/resize is retry-later. Never loop, wait on a fence, or call a renderer here.
    if (r->dolphin->copyGpuCandidate(packet.data(), packet.size(), uint64_t(knownSequence)) != size) return nullptr;
    auto out = env->NewByteArray(jsize(size));
    if (out && !env->ExceptionCheck()) env->SetByteArrayRegion(out, 0, jsize(size), reinterpret_cast<const jbyte*>(packet.data()));
    return out;
  } catch (const std::exception&) { return nullptr; }
#else
  return nullptr;
#endif
}
extern "C" JNIEXPORT void JNICALL Java_eu_emufii_app_retro_RetroEngine_nativeGpuCaptureOffForTest(
    JNIEnv*, jclass, jlong handle) {
#if EMUFII_DOLPHIN && !defined(NDEBUG)
  auto* r = reinterpret_cast<Retro*>(handle);
  if (r && r->dolphin) r->dolphin->gpuCaptureOff();
#endif
}

extern "C" JNIEXPORT jint JNICALL Java_eu_emufii_app_retro_RetroEngine_nativePrepareCompanion(
    JNIEnv* env, jclass, jstring game, jstring destination, jobjectArray errors, jobject cancelled) {
#if EMUFII_DOLPHIN
  void* library = dlopen("libemufii_dolphin.so", RTLD_NOW | RTLD_LOCAL);
  if (!library) return -1;
  struct CloseLibrary { void* handle; ~CloseLibrary() { dlclose(handle); } } close{library};
  using namespace emufii::companion_prepare;
  const auto oldPrepare = reinterpret_cast<PrepareV1>(dlsym(library, "emufii_dolphin_prepare_companion"));
  const auto newPrepare = reinterpret_cast<PrepareV2>(dlsym(library, "emufii_dolphin_prepare_companion_v2"));
  return prepare(env, game, destination, errors, cancelled, oldPrepare, newPrepare);
#else
  return 0;
#endif
}

#endif

JNIEXPORT void JNICALL Java_eu_emufii_app_retro_RetroEngine_nativeSetPadBytes(
    JNIEnv* env, jclass, jlong h, jbyteArray input, jfloat pointerX, jfloat pointerY) {
  Retro* r = self(h);
  const jsize n = env->GetArrayLength(input);
  if (size_t(n) != r->core->inputSize()) return;
  std::lock_guard<std::mutex> lock(r->padLock);
  env->GetByteArrayRegion(input, 0, n, reinterpret_cast<jbyte*>(r->input));
  r->pointerX = pointerX; r->pointerY = pointerY;
}

/** phase, frame, delay, waitingOn, stalls, resyncs, max RTT ms, active seats. */
JNIEXPORT void JNICALL Java_eu_emufii_app_retro_RetroEngine_nativeStatus(JNIEnv* env, jclass, jlong h,
                                                                       jintArray out) {
  Retro* r = self(h);
  jint v[8] = {r->phase, jint(r->frame), r->delay, r->waitingOn, jint(r->stalls),
               jint(r->resyncs), r->maxRtt, r->active};
  env->SetIntArrayRegion(out, 0, 8, v);
}

JNIEXPORT jstring JNICALL Java_eu_emufii_app_retro_RetroEngine_nativeError(JNIEnv* env, jclass, jlong h) {
  Retro* r = self(h);
  std::lock_guard<std::mutex> l(r->errLock);
  return r->error.empty() ? nullptr : env->NewStringUTF(r->error.c_str());
}

JNIEXPORT jbyteArray JNICALL Java_eu_emufii_app_retro_RetroEngine_nativeCaptureBootJingle(
    JNIEnv* env, jclass, jlong h, jint startMask) {
  Retro* r = self(h);
  if (!r || !r->core || r->thread.joinable() || startMask <= 0 || startMask > 0xffff) return nullptr;
  if (r->retro) r->retro->discardVideo();
  auto wav = captureRetroJingle(*r->core, r->fps, r->rate, static_cast<uint16_t>(startMask), r->jingleConfirm);
  if (wav.empty()) return nullptr;
  auto length = static_cast<jsize>(wav.size());
  jbyteArray out = env->NewByteArray(length);
  if (out) env->SetByteArrayRegion(out, 0, length, reinterpret_cast<const jbyte*>(wav.data()));
  return out;
}

JNIEXPORT void JNICALL Java_eu_emufii_app_retro_RetroEngine_nativeClose(JNIEnv*, jclass, jlong h) {
  Retro* r = self(h);
  r->quit = true;
  if (r->thread.joinable()) r->thread.join();
  if (r->session) {
    r->session->leave();
    if (r->roomProgress && r->session->canKeepProgress() && !r->roomProgress->commit())
      LOGI("Could not save this room's local progress");
  }
  r->video.stop();
  r->audioPump.stop();
  r->audio.stop();
  if (r->sram && r->persistSave && !r->savePath.empty() && r->sram->saveRamSize()) {
    std::vector<uint8_t> save(r->sram->saveRamSize());
    if (r->sram->readSaveRam(save.data())) {
      std::string tmp = r->savePath + ".tmp";
      std::ofstream f(tmp, std::ios::binary | std::ios::trunc);
      f.write(reinterpret_cast<const char*>(save.data()), std::streamsize(save.size()));
      f.close();
      if (f) std::rename(tmp.c_str(), r->savePath.c_str());
    }
  }
#if EMUFII_DOLPHIN
  r->dolphin.reset();
#endif
  {
    std::lock_guard<std::mutex> l(r->winLock);
    if (r->window) ANativeWindow_release(r->window);
    r->window = nullptr;
  }
  r->phase = kStopped;
  r->session.reset();
  r->net.reset();
  r->sock.close();
  r->core = nullptr;
  r->sram = nullptr;
  r->retro.reset();
#if EMUFII_N64
  r->n64.reset();
#endif
  delete r;
}

}  // extern "C"
