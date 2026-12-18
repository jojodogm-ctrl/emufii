#include "api.h"
#include "wii_pointer.h"
#include "serial_jobs.h"
#ifndef EMUFII_NO_COMPANION
#include "companion.h"
#include "companion_world.h"
#include "companion_galaxy.h"
#include "companion_galaxy_placement_hooks.h"
#endif
#include "DolphinCore.h"
#include "AudioCommon/SoundStream.h"
#include "Common/FileUtil.h"
#include "Common/MemoryUtil.h"
#include "Common/Config/Config.h"
#include "Common/MsgHandler.h"
#include "Common/WindowSystemInfo.h"
#include "Core/Config/MainSettings.h"
#include "Core/DolphinAnalytics.h"
#include "Core/Core.h"
#include "Core/Host.h"
#include "Core/Config/GraphicsSettings.h"
#include "Core/HW/VideoInterface.h"
#include "Core/HW/Memmap.h"
#include "Core/PowerPC/PowerPC.h"
#include "Core/System.h"
#include "UICommon/UICommon.h"
#include "VideoCommon/Present.h"
#include "VideoCommon/FrameDumper.h"
#ifndef EMUFII_NO_COMPANION
#include "VideoCommon/CompanionCapture.h"
#endif
#include "VideoCommon/VideoConfig.h"

#if defined(ANDROID)
#include <android/log.h>
#endif
#include <array>
#include <atomic>
#include <filesystem>
#include <condition_variable>
#include <cstdio>
#include <cstring>
#include <functional>
#include <mutex>
#include <thread>
#include <utility>

std::vector<std::string> Host_GetPreferredLocales() { return {}; }
void Host_PPCSymbolsChanged() {}
void Host_PPCBreakpointsChanged() {}
bool Host_UIBlocksControllerState() { return false; }
void Host_Message(HostMessageID) {}
void Host_UpdateTitle(const std::string&) {}
void Host_UpdateDisasmDialog() {}
void Host_JitCacheInvalidation() {}
void Host_JitProfileDataWiped() {}
void Host_RequestRenderWindowSize(int, int) {}
bool Host_RendererHasFocus() { return true; }
bool Host_RendererHasFullFocus() { return true; }
bool Host_RendererIsFullscreen() { return true; }
bool Host_TASInputHasFocus() { return false; }
void Host_YieldToUI() {}
void Host_TitleChanged() {}
void Host_UpdateDiscordClientID(const std::string&) {}
bool Host_UpdateDiscordPresenceRaw(const std::string&, const std::string&, const std::string&,
                                  const std::string&, const std::string&, const std::string&,
                                  int64_t, int64_t, int, int) { return false; }
std::unique_ptr<GBAHostInterface> Host_CreateGBAHost(std::weak_ptr<HW::GBA::Core>) { return nullptr; }

namespace {
std::atomic<bool> runtime_active{false};
class Runtime {
 public:
  Runtime(const char* game, const char* user, const char* sys, bool wii, int seats, void* window)
      : wii_(wii), seats_(seats) {
    bool idle = false;
    if (!runtime_active.compare_exchange_strong(idle, true)) { error = "Dolphin is already running"; return; }
    leased_ = true;
#ifndef EMUFII_NO_COMPANION
    galaxy_.setPlacementJournal(&galaxy_placements_.journal());
#endif
    std::string game_path(game), user_path(user), sys_path(sys);
    worker_ = std::thread([this, game_path, user_path, sys_path, wii, seats, window] {
      Common::RegisterMsgAlertHandler([](const char* caption, const char* text, bool, Common::MsgType) {
#if defined(ANDROID)
        __android_log_print(ANDROID_LOG_ERROR, "EmufiiDolphin", "%s: %s", caption, text);
#else
        std::fprintf(stderr, "%s: %s\n", caption, text);
#endif
        return false;
      });
#if defined(ANDROID)
      static std::once_flag system_path;
      std::call_once(system_path, [&] { File::SetSysDirectory(sys_path); });
#elif defined(IPHONEOS)
      // iOS: Sys is a folder of the app bundle (FileUtil's iOS path); the bundle cannot take a symlink.
#else
      auto link = std::filesystem::path(File::GetExeDirectory()) / "Sys";
      if (!std::filesystem::exists(link)) std::filesystem::create_directory_symlink(std::filesystem::absolute(sys_path), link);
#endif
      UICommon::SetUserDirectory(user_path);
#if defined(ANDROID)
      // Graphics caches survive room changes; NAND and memory cards remain under user_path.
      File::SetUserPath(D_CACHE_IDX, (std::filesystem::path(sys_path).parent_path() / "Cache").string());
      UICommon::CreateDirectories();
#endif
      UICommon::Init();
      Config::SetBase(Config::MAIN_AUDIO_BACKEND, std::string(BACKEND_NULLSOUND));
      Config::SetBase(Config::MAIN_ANALYTICS_ENABLED, false);
#if defined(ANDROID)
      // The embedded module has no upstream Java analytics bridge.
      DolphinAnalytics::AndroidSetGetValFunc([](std::string) { return std::string(); });
#endif
      WindowSystemInfo wsi;
#if defined(ANDROID)
      // Android's Vulkan loader dereferences the native window while creating the surface.
      wsi.type = window ? WindowSystemType::Android : WindowSystemType::Headless;
      wsi.render_window = window;
      wsi.render_surface = window;
#elif defined(IPHONEOS)
      // The host's CAMetalLayer; Metal accepts it under the headless type, which skips AppKit.
      wsi.type = WindowSystemType::Headless;
      wsi.render_surface = window;
#endif
      UICommon::InitControllers(wsi, true);
      emufii_dolphin::CoreConfig cfg;
      cfg.game_path = game_path;
      cfg.session_dir = user_path + "/Session";
      cfg.wii = wii;
      cfg.seats = seats;
      cfg.hash_every = 0;
#if defined(IPHONEOS)
      // JitArm64 needs a debugger-attached process (StikDebug); otherwise the cached interpreter,
      // and vertex loaders in C++, since nothing written can be executed.
      if (Common::IsJitAvailable()) {
        cfg.cpu_core = static_cast<int>(PowerPC::CPUCore::JITARM64);
      } else {
        cfg.cpu_core = static_cast<int>(PowerPC::CPUCore::CachedInterpreter);
        Config::SetBase(Config::GFX_VERTEX_LOADER_TYPE, VertexLoaderType::Software);
      }
      cfg.video_backend = "Metal";
#elif defined(__aarch64__)
      cfg.cpu_core = 2;
#else
      cfg.cpu_core = 1;
#endif
#if defined(ANDROID)
      cfg.video_backend = window ? "OGL" : "Null";
      audio_only_ = !window;
      cfg.fast_disc = audio_only_ && !wii;
#endif
      core_ = std::make_unique<emufii_dolphin::DolphinCore>(cfg, wsi);
      error = core_->error();
      if (error.empty()) {
#if defined(ANDROID)
        __android_log_print(ANDROID_LOG_INFO, "EmufiiDolphin", "shader_mode=%d preload=%d cache=%s",
            int(Config::Get(Config::GFX_SHADER_COMPILATION_MODE)),
            Config::Get(Config::GFX_WAIT_FOR_SHADERS_BEFORE_STARTING), File::GetUserPath(D_CACHE_IDX).c_str());
#endif
        refresh_rate = Core::System::GetInstance().GetVideoInterface().GetTargetRefreshRate();
        updateViewport();
      }
      {
        std::lock_guard lock(mutex_);
        ready_ = true;
      }
      changed_.notify_all();
      while (jobs_.dispatch()) {}
#ifndef EMUFII_NO_COMPANION
      galaxy_placements_.detach(Core::System::GetInstance());
#endif
      core_.reset();
      UICommon::ShutdownControllers();
      UICommon::Shutdown();
    });
    std::unique_lock lock(mutex_);
    changed_.wait(lock, [this] { return ready_; });
  }
  ~Runtime() {
    if (worker_.joinable()) {
      jobs_.stop();
      worker_.join();
    }
    if (leased_) runtime_active = false;
  }
  template<class F> void invoke(F work) {
    auto complete = jobs_.submit([work = std::move(work)]() mutable {
      work();
      Core::HostDispatchJobs(Core::System::GetInstance());
    });
    if (complete.valid()) complete.get();
  }
  void runFrame(bool capture_hash) {
    invoke([this, capture_hash] {
      core_->runFrame(capture_hash);
      refresh_rate = Core::System::GetInstance().GetVideoInterface().GetTargetRefreshRate();
      if (audio_only_) return;
      updateViewport();
      updatePointer();
#ifndef EMUFII_NO_COMPANION
      updateCompanion();
#endif
    });
  }
  bool runAudioFields(EmufiiDolphinAudioField consume, void* context) {
    if (!consume || !audio_only_ || core_->seats() != 1 || core_->inputSize() != dolphin_input::GC_SIZE)
      return false;
    invoke([&] {
      uint8_t pad[dolphin_input::GC_SIZE] = {};
      const int16_t* pcm = nullptr;
      size_t frames = 0;
      while (consume(context, pcm, frames, pad)) {
        core_->setInput(1, pad);
        core_->runFrame(false);
        // Mixing inside the VI hook shifts samples. The CPU must be parked first.
        frames = core_->audio(pcm);
        Core::HostDispatchJobs(Core::System::GetInstance());
      }
    });
    return true;
  }
  void copyViewport(int* rectangle) {
    std::lock_guard lock(viewport_mutex_);
    std::memcpy(rectangle, viewport_.data(), viewport_.size() * sizeof(int));
  }
#ifndef EMUFII_NO_COMPANION
  void copyCompanion(float* output) {
    std::lock_guard lock(companion_mutex_);
    std::copy(companion_.begin(), companion_.end(), output);
  }
  size_t copyCompanionWorld(uint8_t* output, size_t capacity, uint64_t knownMesh) {
    std::lock_guard lock(companion_mutex_);
    return sunshine_world_.copy(output, capacity, knownMesh);
  }
  size_t copyCompanionGalaxy(uint8_t* output, size_t capacity) {
    std::lock_guard lock(companion_mutex_);
    return galaxy_.copy(output, capacity);
  }
  void companionGalaxyAssets(const char* root) {
    std::lock_guard lock(companion_mutex_);
    galaxy_.setAssetRoot(root ? root : "");
  }
  bool requestGpuBoundary(uint64_t token, uint32_t profile, uint32_t intervals) {
    bool accepted = false;
    invoke([&] { accepted = CompanionCapture::RequestOriginalBoundary(
        Core::System::GetInstance(), token, profile, intervals); });
    return accepted;
  }
  void disableGpuCapture() {
    invoke([&] { CompanionCapture::Disable(Core::System::GetInstance()); });
  }
#endif
  bool projectPointer(int seat, float u, float v, uint8_t* record) {
    if (!wii_ || seat < 1 || seat > seats_) return false;
    std::lock_guard lock(pointer_mutex_);
    return emufii_dolphin::WiiPointerSdk::project(pointer_projection_[seat - 1], u, v, record);
  }
  size_t mixAudio(int16_t* out, size_t frames) {
    if (!out || frames == 0 || frames > 4096) return 0;
    size_t mixed = 0;
    invoke([&] {
      auto* stream = Core::System::GetInstance().GetSoundStream();
      if (stream && stream->GetMixer()) mixed = stream->GetMixer()->Mix(out, frames);
    });
    return mixed;
  }
  bool testXfbScreenshot(const char* path) {
    if(!path||!*path)return false;
    const std::filesystem::path destination(path);
    std::error_code file_error;
    if(!destination.is_absolute()||destination.extension()!=".png"||
       !std::filesystem::is_directory(destination.parent_path(),file_error)||file_error)return false;
    if(std::filesystem::exists(destination,file_error)||file_error)return false;
    bool queued=false;
    invoke([&] {
      if(g_frame_dumper) {g_frame_dumper->SaveScreenshot(destination.string());queued=true;}
    });
    return queued;
  }
#ifndef EMUFII_NO_COMPANION
  bool testGalaxyPlacementStatus(uint32_t* output,size_t words) {
    bool ok=false;
    invoke([&] {ok=galaxy_placements_.status(Core::System::GetInstance(),output,words);});
    return ok;
  }
  void testGalaxyPlacement(bool enabled) {
    invoke([&] {
      galaxy_placements_.setEnabled(Core::System::GetInstance(),enabled);
      std::lock_guard lock(companion_mutex_);
      galaxy_.invalidate();
    });
  }
  void resetCompanionPlacement() {
    galaxy_placements_.clear();
    std::lock_guard lock(companion_mutex_);
    galaxy_.invalidate();
  }
#endif
  void resetPointer() {
    pointer_sdk_.reset();
    std::lock_guard lock(pointer_mutex_);
    pointer_projection_ = {};
  }
  std::unique_ptr<emufii_dolphin::DolphinCore> core_;
  std::string error;
  double refresh_rate = 60.0;
 private:
#ifndef EMUFII_NO_COMPANION
  void updateCompanion() {
    galaxy_placements_.arm(Core::System::GetInstance());
    auto& memory = Core::System::GetInstance().GetMemory();
    const size_t ramSize = memory.GetRamSizeReal(), extraSize = memory.GetExRamSizeReal();
    const auto* ram = memory.GetPointerForRange(0, ramSize);
    const auto* extra = memory.GetPointerForRange(0x10000000, extraSize);
    const emufii_dolphin::companion::Memory view{
      ram ? std::span<const uint8_t>(ram, ramSize) : std::span<const uint8_t>{},
      extra ? std::span<const uint8_t>(extra, extraSize) : std::span<const uint8_t>{}};
    auto next = emufii_dolphin::companion::sample(view, ++companion_frame_);
    std::lock_guard lock(companion_mutex_);
    try { galaxy_.update(view, companion_frame_); }
    catch (const std::exception&) { galaxy_.invalidate(); }
    galaxy_.annotate(next);
    companion_ = next;
    // runFrame has parked the original guest CPU. No UI thread traverses guest memory.
    try { sunshine_world_.update(view, next, companion_frame_); }
    catch (const std::exception&) { sunshine_world_.invalidate(); }
  }
#endif
  void updatePointer() {
    if (!wii_) return;
    // runFrame returns with the guest CPU parked; discovery never runs on the input thread.
    auto& system = Core::System::GetInstance();
    const auto& memory = system.GetMemory();
    const size_t ram_size = memory.GetRamSizeReal(), extra_size = memory.GetExRamSizeReal();
    const uint8_t* ram = memory.GetPointerForRange(0, ram_size);
    const uint8_t* extra = memory.GetPointerForRange(0x10000000, extra_size);
    const emufii_dolphin::PointerMemory view{
      ram ? std::span<const uint8_t>(ram, ram_size) : std::span<const uint8_t>{},
      extra ? std::span<const uint8_t>(extra, extra_size) : std::span<const uint8_t>{}};
    auto projection = pointer_sdk_.update(view, system.GetPowerPC().GetPPCState().gpr[13], seats_);
    std::lock_guard lock(pointer_mutex_);
#if defined(ANDROID)
    for (int seat = 0; seat < seats_; ++seat) {
      const auto& before = pointer_projection_[seat];
      const auto& after = projection[seat];
      if (before.valid != after.valid || std::abs(before.gain - after.gain) > .01f)
        __android_log_print(ANDROID_LOG_INFO, "EmufiiDolphin", "pointer_sdk seat=%d valid=%d gain=%.8f offset=%.8f",
            seat + 1, after.valid, after.gain, after.offset);
    }
#endif
    pointer_projection_ = projection;
  }
  void updateViewport() {
    std::array<int, 6> rectangle{};
    if (g_presenter) {
      const auto& area = g_presenter->GetTargetRectangle();
      rectangle[0] = area.left; rectangle[1] = area.top;
      rectangle[2] = area.right; rectangle[3] = area.bottom;
      rectangle[4] = g_presenter->GetBackbufferWidth();
      rectangle[5] = g_presenter->GetBackbufferHeight();
    }
    std::lock_guard lock(viewport_mutex_);
    viewport_ = rectangle;
  }
  bool leased_ = false;
  bool audio_only_ = false;
  const bool wii_;
  const int seats_;
  emufii_dolphin::WiiPointerSdk pointer_sdk_;
  std::mutex pointer_mutex_;
  std::array<emufii_dolphin::PointerProjection, 4> pointer_projection_{};
  std::thread worker_;
  std::mutex mutex_;
  std::mutex viewport_mutex_;
#ifndef EMUFII_NO_COMPANION
  std::mutex companion_mutex_;
  emufii_dolphin::companion::Snapshot companion_ = emufii_dolphin::companion::empty(0);
  uint32_t companion_frame_ = 0;
  emufii_dolphin::companion::SunshineWorld sunshine_world_;
  emufii_dolphin::companion::GalaxyPlacementHooks galaxy_placements_;
  emufii_dolphin::companion::GalaxyObserver galaxy_;
#endif
  std::array<int, 6> viewport_{};
  std::condition_variable changed_;
  emufii_dolphin::SerialJobs jobs_;
  bool ready_ = false;
};

Runtime* runtime(void* p) { return static_cast<Runtime*>(p); }
void* open(const char* game, const char* user, const char* sys, int wii, int seats,
           void* window, char* error, size_t size) {
  if (seats < 1 || seats > 4) {
    std::snprintf(error, size, "Dolphin requires 1..4 seats");
    return nullptr;
  }
  auto r = std::make_unique<Runtime>(game, user, sys, wii != 0, seats, window);
  if (!r->error.empty()) {
    std::snprintf(error, size, "%s", r->error.c_str());
    return nullptr;
  }
  return r.release();
}
void close(void* p) { delete runtime(p); }
void input(void* p, int seat, const uint8_t* data) {
  auto* r = runtime(p);
  r->invoke([&] { r->core_->setInput(seat, data); });
}
int frame(void* p, int capture_hash) {
  runtime(p)->runFrame(capture_hash != 0);
  return 1;
}
size_t stateSize(void* p) {
  auto* r = runtime(p); size_t n = 0;
  r->invoke([&] { n = r->core_->stateSize(); });
  return n;
}
int save(void* p, uint8_t* out, size_t size) {
  auto* r = runtime(p); int ok = 0;
  r->invoke([&] { if (size == r->core_->stateSize()) ok = r->core_->save(out); });
  return ok;
}
int load(void* p, const uint8_t* in, size_t size) {
  auto* r = runtime(p); int ok = 0;
  r->invoke([&] {
#ifndef EMUFII_NO_COMPANION
    r->resetCompanionPlacement();
#endif
    ok = r->core_->loadSized(in, size);
    if (ok) r->resetPointer();
  });
  return ok;
}
uint64_t hash(void* p) {
  auto* r = runtime(p); uint64_t h = 0;
  r->invoke([&] { h = r->core_->hash(); });
  return h;
}
size_t audio(void* p, int16_t* out, size_t capacity) {
  auto* r = runtime(p); size_t n = 0;
  r->invoke([&] {
    const int16_t* samples = nullptr;
    n = r->core_->audio(samples);
    if (n > capacity) n = capacity;
    if (n) std::memcpy(out, samples, n * 2 * sizeof(int16_t));
  });
  return n;
}
void surface(void* p, void* window) {
  auto* r = runtime(p);
  r->invoke([&] { if (g_presenter) g_presenter->ChangeSurface(window); });
}
double fps(void* p) { return runtime(p)->refresh_rate; }
void viewport(void* p, int* rectangle) {
  runtime(p)->copyViewport(rectangle);
}
#if defined(IPHONEOS)
// Metal draws, and without a debugger the CPU core differs: neither may meet the Thor's OpenGL JIT
// build in a session until a run shows them equal, so both are in the name the handshake compares.
const std::string ios_version =
    std::string("e8c4246-arm64-") + (Common::IsJitAvailable() ? "jit4" : "cached5") + "-v10-metal";
const char* version = ios_version.c_str();
#elif defined(ANDROID) && defined(__aarch64__)
const char* version = "e8c4246-arm64-jit2-v18-opengl";
#elif defined(__aarch64__)
const char* version = "e8c4246-arm64-jit2-v5";
#else
const char* version = "e8c4246-x64-jit1-v5";
#endif
const EmufiiDolphinApi api{EMUFII_DOLPHIN_ABI, version, open, close, input,
                          frame, stateSize, save, load, hash, audio, surface, fps, viewport};
}

extern "C" __attribute__((visibility("default"))) const EmufiiDolphinApi* emufii_dolphin_api() {
  return &api;
}

extern "C" __attribute__((visibility("default"))) int emufii_dolphin_pointer(
    void* p, int seat, float u, float v, uint8_t* record) {
  return runtime(p)->projectPointer(seat, u, v, record);
}

#ifdef ANDROID
extern "C" __attribute__((visibility("default"))) int emufii_dolphin_audio_fields(
    void* p, EmufiiDolphinAudioField consume, void* context) {
  return p && runtime(p)->runAudioFields(consume, context);
}
#endif

extern "C" __attribute__((visibility("default"))) size_t emufii_dolphin_mix(
    void* p, int16_t* out, size_t frames) {
  return runtime(p)->mixAudio(out, frames);
}

#ifndef EMUFII_NO_COMPANION
extern "C" __attribute__((visibility("default"))) int emufii_dolphin_companion(
    void* p, float* output, size_t words) {
  if (!p || !output || words != emufii_dolphin::companion::kWords) return 0;
  runtime(p)->copyCompanion(output);
  return 1;
}

// Optional ABI: zero side effects; header96 and a mesh only when knownMesh is older.
extern "C" __attribute__((visibility("default"))) size_t emufii_dolphin_companion_world(
    void* p, uint8_t* output, size_t capacity, uint64_t knownMesh) {
  if (!p) return 0;
  return runtime(p)->copyCompanionWorld(output, capacity, knownMesh);
}

extern "C" __attribute__((visibility("default"))) size_t emufii_dolphin_companion_galaxy(
    void* p, uint8_t* output, size_t capacity) {
  return p ? runtime(p)->copyCompanionGalaxy(output, capacity) : 0;
}
extern "C" __attribute__((visibility("default"))) void emufii_dolphin_companion_galaxy_assets(
    void* p, const char* root) {
  if (p) runtime(p)->companionGalaxyAssets(root);
}

// Optional diagnostic extension; EmufiiDolphinApi ABI 3 and core version stay unchanged.
// These pixels carry boundary=candidate, verified_pre_hud=0. Never expose as a qualified photo/sky.
extern "C" __attribute__((visibility("default"))) int emufii_dolphin_gpu_candidate_request(
    void* p, uint64_t token, uint32_t ordinal, uint32_t max_xfb_intervals) {
  return p && CompanionCapture::RequestCandidate(token, ordinal, max_xfb_intervals);
}
extern "C" __attribute__((visibility("default"))) size_t emufii_dolphin_gpu_candidate_copy(
    void* p, uint8_t* output, size_t capacity, uint64_t known_sequence) {
  return p ? CompanionCapture::Copy(output, capacity, known_sequence) : 0;
}

extern "C" __attribute__((visibility("default"))) int emufii_dolphin_gpu_original_boundary_request(
    void* p, uint64_t token, uint32_t profile, uint32_t max_xfb_intervals) {
  return p && runtime(p)->requestGpuBoundary(token, profile, max_xfb_intervals);
}
extern "C" __attribute__((visibility("default"))) void emufii_dolphin_gpu_capture_off(void* p) {
  if (p) runtime(p)->disableGpuCapture();
}

// Optional TEST control only: non-persistent host observer, no EmufiiDolphinApi member.
extern "C" __attribute__((visibility("default"))) int emufii_dolphin_test_galaxy_placement(
    void* p,int enabled) {
  if(!p||(enabled!=0&&enabled!=1))return 0;
  runtime(p)->testGalaxyPlacement(enabled!=0);
  return 1;
}

extern "C" __attribute__((visibility("default"))) int emufii_dolphin_test_galaxy_placement_status(
    void* p,uint32_t* output,size_t words) {
  return p&&runtime(p)->testGalaxyPlacementStatus(output,words);
}

#endif
// TEST only: queue Dolphin's normal next-XFB screenshot; never advance or flush a guest frame here.
extern "C" __attribute__((visibility("default"))) int emufii_dolphin_test_xfb_screenshot(
    void* p,const char* path) {
  return p&&runtime(p)->testXfbScreenshot(path);
}
