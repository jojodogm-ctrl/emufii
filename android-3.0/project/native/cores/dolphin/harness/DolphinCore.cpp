#include "DolphinCore.h"

#include <chrono>
#include <thread>
#include <cstring>
#include <type_traits>
#include <variant>

#include <xxhash.h>

#include "AudioCommon/Mixer.h"
#include "AudioCommon/SoundStream.h"
#include "Common/Buffer.h"
#include "Common/Config/Config.h"
#include "Common/WindowSystemInfo.h"
#include "Core/Boot/Boot.h"
#include "Core/BootManager.h"
#include "Core/Config/GraphicsSettings.h"
#include "Core/Config/MainSettings.h"
#include "Core/Config/SessionSettings.h"
#include "Core/Config/WiimoteSettings.h"
#include "Core/Core.h"
#include "Core/HW/CPU.h"
#include "Core/HW/EXI/EXI.h"
#include "Core/HW/EXI/EXI_Device.h"
#include "Core/HW/GCPad.h"
#include "Core/HW/Memmap.h"
#include "Core/HW/SI/SI_Device.h"
#include "Core/HW/VideoInterface.h"
#include "Core/HW/Wiimote.h"
#include "Core/HW/WiimoteEmu/DesiredWiimoteState.h"
#include "Core/Lockstep.h"
#include "Core/PowerPC/PowerPC.h"
#include "Core/System.h"
#include "InputCommon/GCPadStatus.h"
#include "VideoCommon/VideoConfig.h"

namespace emufii_dolphin {
namespace {

using namespace dolphin_input;

constexpr uint32_t STATE_MAGIC = 0x534B4C44;  // "DLKS"
constexpr uint32_t STATE_VERSION = 1;
constexpr size_t HDR = 32;  // magic, version, field, Dolphin state size, boundary hash

class PullAudio final : public SoundStream {
 public:
  bool Init() override { return true; }
  bool SetRunning(bool) override { return true; }
};

DolphinCore* g_core = nullptr;

// Everything NetPlayConfigLoader forces, with the values fixed instead of copied from
// a host, at the same layer priority. A setting missing from here is one a peer's
// remembered configuration can still decide, so additions go here, not in the app.
class LockstepLayer final : public Config::ConfigLayerLoader {
 public:
  explicit LockstepLayer(const emufii_dolphin::CoreConfig& c)
      : ConfigLayerLoader(Config::LayerType::Netplay), c_(c) {}

  void Load(Config::Layer* layer) override {
    layer->Set(Config::MAIN_CPU_THREAD, false);
    if (c_.cpu_core >= 0)
      layer->Set(Config::MAIN_CPU_CORE, static_cast<PowerPC::CPUCore>(c_.cpu_core));
    layer->Set(Config::MAIN_ENABLE_CHEATS, false);
    layer->Set(Config::MAIN_OVERRIDE_REGION_SETTINGS, false);
    layer->Set(Config::MAIN_DSP_HLE, true);
    layer->Set(Config::MAIN_AUDIO_BACKEND, std::string(BACKEND_NULLSOUND));
    layer->Set(Config::MAIN_DSP_THREAD, false);
    layer->Set(Config::MAIN_OVERCLOCK_ENABLE, false);
    layer->Set(Config::MAIN_VI_OVERCLOCK_ENABLE, false);
    layer->Set(Config::MAIN_RAM_OVERRIDE_ENABLE, false);
    layer->Set(Config::MAIN_SLOT_A, ExpansionInterface::EXIDeviceType::MemoryCardFolder);
    layer->Set(Config::MAIN_SLOT_B, ExpansionInterface::EXIDeviceType::None);
    layer->Set(Config::MAIN_SERIAL_PORT_1, ExpansionInterface::EXIDeviceType::None);
    layer->Set(Config::MAIN_GCI_FOLDER_A_PATH_OVERRIDE, c_.session_dir + "/Card A");
    layer->Set(Config::SESSION_GCI_FOLDER_CURRENT_GAME_ONLY, true);
    layer->Set(Config::MAIN_WII_SD_CARD, false);
    layer->Set(Config::MAIN_ALLOW_SD_WRITES, false);
    layer->Set(Config::MAIN_FLOAT_EXCEPTIONS, false);
    layer->Set(Config::MAIN_DIVIDE_BY_ZERO_EXCEPTIONS, false);
    layer->Set(Config::MAIN_FPRF, false);
    layer->Set(Config::MAIN_ACCURATE_NANS, false);
    layer->Set(Config::MAIN_ACCURATE_FMADDS, true);
    layer->Set(Config::MAIN_DISABLE_ICACHE, false);
    layer->Set(Config::MAIN_SYNC_ON_SKIP_IDLE, true);
    layer->Set(Config::MAIN_SYNC_GPU, false);
    layer->Set(Config::MAIN_JIT_FOLLOW_BRANCH, true);
    layer->Set(Config::MAIN_FAST_DISC_SPEED, c_.fast_disc);
    layer->Set(Config::MAIN_MMU, false);
    layer->Set(Config::MAIN_SKIP_IPL, true);
    layer->Set(Config::SESSION_LOAD_IPL_DUMP, false);
    // Every arm64 core has FMA; an x86-64 peer without it emulates the fused result.
    layer->Set(Config::SESSION_USE_FMA, true);
    layer->Set(Config::MAIN_BLUETOOTH_PASSTHROUGH_ENABLED, false);
    layer->Set(Config::MAIN_WIIMOTE_CONTINUOUS_SCANNING, false);
    layer->Set(Config::MAIN_EMULATION_SPEED, 0.0f);  // the engine paces, not Dolphin
    layer->Set(Config::MAIN_ENABLE_SAVESTATES, true);
    layer->Set(Config::MAIN_TIME_TRACKING, false);
    layer->Set(Config::MAIN_USE_PANIC_HANDLERS, false);
    layer->Set(Config::MAIN_GFX_BACKEND, c_.video_backend);
    layer->Set(Config::GFX_HACK_EFB_ACCESS_ENABLE, true);
    layer->Set(Config::GFX_HACK_BBOX_ENABLE, false);
    layer->Set(Config::GFX_HACK_SKIP_EFB_COPY_TO_RAM, true);
    layer->Set(Config::GFX_HACK_SKIP_XFB_COPY_TO_RAM, true);
    layer->Set(Config::GFX_HACK_IMMEDIATE_XFB, false);
    layer->Set(Config::GFX_HACK_DEFER_EFB_COPIES, true);
    layer->Set(Config::GFX_MSAA, 1u);
    layer->Set(Config::GFX_SSAA, false);
#if defined(ANDROID)
    layer->Set(Config::GFX_SHADER_COMPILATION_MODE, ShaderCompilationMode::AsynchronousUberShaders);
    layer->Set(Config::GFX_WAIT_FOR_SHADERS_BEFORE_STARTING, true);
#endif
    for (int i = 0; i < 4; ++i) {
      const bool seated = i < c_.seats;
      layer->Set(Config::GetInfoForSIDevice(i), seated && !c_.wii ? SerialInterface::SIDEVICE_GC_CONTROLLER :
                                                         SerialInterface::SIDEVICE_NONE);
      layer->Set(Config::GetInfoForWiimoteSource(i),
                 seated && c_.wii ? WiimoteSource::Emulated : WiimoteSource::None);
    }
  }
  void Save(Config::Layer*) override {}

 private:
  const emufii_dolphin::CoreConfig c_;
};

uint64_t nowMicros() {
  return std::chrono::duration_cast<std::chrono::microseconds>(
             std::chrono::steady_clock::now().time_since_epoch())
      .count();
}

template <size_t I = 0>
void setExtension(WiimoteEmu::DesiredExtensionState::ExtensionData& v, size_t index,
                  const uint8_t* bytes) {
  using V = WiimoteEmu::DesiredExtensionState::ExtensionData;
  if constexpr (I < std::variant_size_v<V>) {
    if (I == index) {
      using T = std::variant_alternative_t<I, V>;
      // The alternatives are not assignable (bitfield members): construct in place.
      if constexpr (std::is_same_v<T, std::monostate>) {
        v.template emplace<I>();
      } else {
        static_assert(sizeof(T) <= 6 && std::is_trivially_copyable_v<T>);
        T& t = v.template emplace<I>();
        std::memcpy(&t, bytes, sizeof(T));
      }
      return;
    }
    setExtension<I + 1>(v, index, bytes);
  }
}

void decodeWiimote(const uint8_t* r, WiimoteEmu::DesiredWiimoteState* st) {
  st->buttons.hex = 0;
  st->camera_points = WiimoteEmu::DesiredWiimoteState::DEFAULT_CAMERA;
  st->motion_plus.reset();
  const uint16_t b = rd16(r + 2);
  st->buttons.a = (b >> 0) & 1;
  st->buttons.b = (b >> 1) & 1;
  st->buttons.plus = (b >> 2) & 1;
  st->buttons.minus = (b >> 3) & 1;
  st->buttons.one = (b >> 4) & 1;
  st->buttons.two = (b >> 5) & 1;
  st->buttons.home = (b >> 6) & 1;
  st->buttons.up = (b >> 8) & 1;
  st->buttons.down = (b >> 9) & 1;
  st->buttons.left = (b >> 10) & 1;
  st->buttons.right = (b >> 11) & 1;

  const auto rest = WiimoteEmu::DesiredWiimoteState::DEFAULT_ACCELERATION.value;
  const auto axis = [&](int i, u16 base) {
    const int v = int(base) + int16_t(rd16(r + 4 + 2 * i));
    return u16(v < 0 ? 0 : v > 1023 ? 1023 : v);
  };
  st->acceleration = WiimoteCommon::AccelData({axis(0, rest.x), axis(1, rest.y), axis(2, rest.z)});

  if (r[0] & 0x20) {
    for (int i = 0; i < 4; ++i) {
      const uint8_t* p = r + 10 + 3 * i;
      const u16 x = u16(p[0] | ((p[2] >> 4) & 3) << 8);
      const u16 y = u16(p[1] | ((p[2] >> 6) & 3) << 8);
      st->camera_points[i] = (x == 0x3FF && y == 0x3FF) ?
                                 WiimoteEmu::CameraPoint() :
                                 WiimoteEmu::CameraPoint({x, y}, u8(p[2] & 0x0F));
    }
  }

  if (r[0] & 0x10) {
    WiimoteEmu::MotionPlus::DataFormat::Data d{};
    const u16 pitch = rd16(r + 22), roll = rd16(r + 24), yaw = rd16(r + 26);
    d.gyro.value = {u16(pitch & 0x3FFF), u16(roll & 0x3FFF), u16(yaw & 0x3FFF)};
    d.is_slow = {bool(pitch >> 15), bool(roll >> 15), bool(yaw >> 15)};
    st->motion_plus = d;
  }

  setExtension(st->extension.data, r[0] & 0x0F, r + 28);
}

void encodeWiimote(const WiimoteEmu::DesiredWiimoteState& st, uint8_t* r) {
  std::memset(r, 0, WII_SIZE);
  const auto& bt = st.buttons;
  wr16(r + 2, uint16_t(bt.a | bt.b << 1 | bt.plus << 2 | bt.minus << 3 | bt.one << 4 |
                       bt.two << 5 | bt.home << 6 | bt.up << 8 | bt.down << 9 | bt.left << 10 |
                       bt.right << 11));
  const auto rest = WiimoteEmu::DesiredWiimoteState::DEFAULT_ACCELERATION.value;
  const auto a = st.acceleration.value;
  wr16(r + 4, uint16_t(int16_t(int(a.x) - int(rest.x))));
  wr16(r + 6, uint16_t(int16_t(int(a.y) - int(rest.y))));
  wr16(r + 8, uint16_t(int16_t(int(a.z) - int(rest.z))));

  if (st.camera_points != WiimoteEmu::DesiredWiimoteState::DEFAULT_CAMERA) {
    r[0] |= 0x20;
    for (int i = 0; i < 4; ++i) {
      const auto& cp = st.camera_points[i];
      u16 x = cp.position.x, y = cp.position.y;
      u8 size = cp.size;
      if (cp == WiimoteEmu::CameraPoint()) {
        x = y = 0x3FF;
        size = 0x0F;
      }
      uint8_t* p = r + 10 + 3 * i;
      p[0] = uint8_t(x);
      p[1] = uint8_t(y);
      p[2] = uint8_t((size & 0x0F) | ((x >> 8) & 3) << 4 | ((y >> 8) & 3) << 6);
    }
  }

  if (st.motion_plus) {
    r[0] |= 0x10;
    const auto& d = *st.motion_plus;
    wr16(r + 22, uint16_t((d.gyro.value.x & 0x3FFF) | (d.is_slow.x ? 0x8000 : 0)));
    wr16(r + 24, uint16_t((d.gyro.value.y & 0x3FFF) | (d.is_slow.y ? 0x8000 : 0)));
    wr16(r + 26, uint16_t((d.gyro.value.z & 0x3FFF) | (d.is_slow.z ? 0x8000 : 0)));
  }

  const size_t ext = st.extension.data.index();
  r[0] |= uint8_t(ext & 0x0F);
  std::visit(
      [r](const auto& e) {
        using T = std::decay_t<decltype(e)>;
        if constexpr (!std::is_same_v<T, std::monostate>)
          std::memcpy(r + 28, &e, sizeof(T));
      },
      st.extension.data);
}

}  // namespace

DolphinCore::DolphinCore(const CoreConfig& cfg, const WindowSystemInfo& wsi) : cfg_(cfg) {
  if (g_core) {
    error_ = "one DolphinCore per process";
    return;
  }
  if (cfg_.seats < 1 || cfg_.seats > 4) {
    error_ = "seats must be 1..4";
    return;
  }
  g_core = this;
  staged_.assign(size_t(cfg_.seats) * inputSize(), 0);
  latched_ = staged_;

  ::Config::AddLayer(std::make_unique<LockstepLayer>(cfg_));

  Lockstep::Hooks hooks;
  hooks.ctx = this;
  hooks.on_field = [](void* c) { static_cast<DolphinCore*>(c)->onField(); };
  hooks.gc_pad = [](void* c, int ch, GCPadStatus* s) {
    return static_cast<DolphinCore*>(c)->gcPad(ch, s);
  };
  hooks.wiimote = [](void* c, int slot, WiimoteEmu::DesiredWiimoteState* s) {
    return static_cast<DolphinCore*>(c)->wiimote(slot, s);
  };
  hooks.initial_rtc = cfg_.initial_rtc;
  Lockstep::Install(hooks);

  auto& system = ::Core::System::GetInstance();
  auto boot = BootParameters::GenerateFromFile(cfg_.game_path, BootSessionData());
  if (!boot || !BootManager::BootCore(system, std::move(boot), wsi)) {
    error_ = "Dolphin refused to boot " + cfg_.game_path;
    return;
  }

  // Boot ends at the first field boundary, parked by onField.
  std::unique_lock lk(mu_);
  while (field_ < 1) {
    lk.unlock();
    ::Core::HostDispatchJobs(system);
    lk.lock();
    cv_.wait_for(lk, std::chrono::milliseconds(2));
  }
  lk.unlock();
  waitParked();
  system.SetSoundStream(std::make_unique<PullAudio>());
  if (system.IsWii() != cfg_.wii)
    error_ = "the game's console does not match the session's";
}

DolphinCore::~DolphinCore() {
  if (g_core != this)
    return;
  auto& system = ::Core::System::GetInstance();
  ::Core::Stop(system);
  while (::Core::GetState(system) != ::Core::State::Uninitialized) {
    ::Core::HostDispatchJobs(system);
    std::this_thread::sleep_for(std::chrono::milliseconds(2));
  }
  ::Core::Shutdown(system);
  Lockstep::Uninstall();
  g_core = nullptr;
}

void DolphinCore::setInput(int seat, const uint8_t* in) {
  // Seats are 1..cfg_.seats, as LockstepSession and LibretroCore count them.
  if (seat < 1 || seat > cfg_.seats)
    return;
  seat -= 1;
  std::lock_guard lk(mu_);
  std::memcpy(staged_.data() + size_t(seat) * inputSize(), in, inputSize());
}

void DolphinCore::onField() {
  auto& system = ::Core::System::GetInstance();
  std::lock_guard lk(mu_);
  latched_ = staged_;
  ++field_;
  if (field_ == 1 || hash_next_ || (cfg_.hash_every && field_ % cfg_.hash_every == 0))
    last_hash_ = hashNow();
  hash_next_ = false;
  system.GetCPU().Break();
  cv_.notify_all();
}

uint64_t DolphinCore::hashNow() {
  auto& system = ::Core::System::GetInstance();
  auto& mem = system.GetMemory();
  XXH3_state_t* s = XXH3_createState();
  XXH3_64bits_reset(s);
  XXH3_64bits_update(s, mem.GetRAM(), mem.GetRamSizeReal());
  if (system.IsWii())
    XXH3_64bits_update(s, mem.GetEXRAM(), mem.GetExRamSizeReal());
  const auto& ppc = system.GetPPCState();
  XXH3_64bits_update(s, ppc.gpr, sizeof(ppc.gpr));
  XXH3_64bits_update(s, ppc.ps, sizeof(ppc.ps));
  const uint64_t h = XXH3_64bits_digest(s);
  XXH3_freeState(s);
  return h;
}

bool DolphinCore::gcPad(int channel, void* out) {
  auto* st = static_cast<GCPadStatus*>(out);
  if (cfg_.wii || channel < 0 || channel >= cfg_.seats)
    return false;
  const uint8_t* r = latched_.data() + size_t(channel) * inputSize();
  if (!validGc(r))
    return false;
  const uint16_t b = rd16(r);
  if (b & GC_DISCONNECTED)
    return false;
  *st = {};
  st->button = b & GC_BUTTON_MASK;
  st->stickX = uint8_t(0x80 + int8_t(r[2]));
  st->stickY = uint8_t(0x80 + int8_t(r[3]));
  st->substickX = uint8_t(0x80 + int8_t(r[4]));
  st->substickY = uint8_t(0x80 + int8_t(r[5]));
  st->triggerLeft = r[6];
  st->triggerRight = r[7];
  st->analogA = (b & PAD_BUTTON_A) ? 0xFF : 0;
  st->analogB = (b & PAD_BUTTON_B) ? 0xFF : 0;
  st->isConnected = true;
  return true;
}

bool DolphinCore::wiimote(int slot, void* state) {
  auto* st = static_cast<WiimoteEmu::DesiredWiimoteState*>(state);
  if (slot < 0 || slot >= cfg_.seats || !cfg_.wii)
    return false;
  {
    // What the local mapping produced: this device's next record for its own seat.
    std::lock_guard lk(mu_);
    encodeWiimote(*st, local_wiimote_[slot].data());
    local_wiimote_valid_[slot] = true;
  }
  const uint8_t* r = latched_.data() + size_t(slot) * inputSize() + GC_SIZE;
  uint8_t idle[WII_SIZE] = {};
  decodeWiimote(validWii(r) ? r : idle, st);
  return true;
}

bool DolphinCore::sampleLocalWiimote(int slot, uint8_t out[WII_SIZE]) {
  if (slot < 0 || slot >= 4)
    return false;
  std::lock_guard lk(mu_);
  if (!local_wiimote_valid_[slot])
    return false;
  std::memcpy(out, local_wiimote_[slot].data(), WII_SIZE);
  return true;
}

void DolphinCore::waitParked() {
  const ::Core::CPUThreadGuard guard(::Core::System::GetInstance());
  parked_field_ = field_;
}

void DolphinCore::runFrame() {
  runFrame(true);
}

void DolphinCore::runFrame(bool captureHash) {
  auto& system = ::Core::System::GetInstance();
  std::unique_lock lk(mu_);
  hash_next_ = captureHash;
  const uint64_t target = field_ + 1;
  lk.unlock();
  ::Core::SetState(system, ::Core::State::Running, false);
  lk.lock();
  while (field_ < target) {
    if (cv_.wait_for(lk, std::chrono::milliseconds(5)) == std::cv_status::timeout) {
      lk.unlock();
      ::Core::HostDispatchJobs(system);
      lk.lock();
    }
  }
  lk.unlock();
  waitParked();
}

// State: header, then the latched inputs (they are machine state: the field in
// progress reads them), then Dolphin's own savestate.
size_t DolphinCore::stateSize() {
  Common::UniqueBuffer<u8> buf;
  size_t n = 0;
  {
    const ::Core::CPUThreadGuard guard(::Core::System::GetInstance());
    n = Lockstep::SaveState(::Core::System::GetInstance(), buf);
  }
  state_size_ = n ? HDR + latched_.size() + n : 0;
  return state_size_;
}

bool DolphinCore::save(uint8_t* out) {
  if (!state_size_)
    stateSize();
  const uint64_t t0 = nowMicros();
  Common::UniqueBuffer<u8> buf(state_size_);
  size_t n = 0;
  {
    const ::Core::CPUThreadGuard guard(::Core::System::GetInstance());
    n = Lockstep::SaveState(::Core::System::GetInstance(), buf);
  }
  last_save_us_ = nowMicros() - t0;
  if (!n || HDR + latched_.size() + n != state_size_) {
    // The size moved since stateSize(): the engine asks again.
    state_size_ = n ? HDR + latched_.size() + n : 0;
    return false;
  }
  const uint32_t hdr[2] = {STATE_MAGIC, STATE_VERSION};
  const uint64_t f = field_, ds = n;
  std::memcpy(out, hdr, 8);
  std::memcpy(out + 8, &f, 8);
  std::memcpy(out + 16, &ds, 8);
  std::memcpy(out + 24, &last_hash_, 8);
  std::memcpy(out + HDR, latched_.data(), latched_.size());
  std::memcpy(out + HDR + latched_.size(), buf.data(), n);
  return true;
}

bool DolphinCore::load(const uint8_t* in) {
  return loadSized(in, state_size_);
}

bool DolphinCore::loadSized(const uint8_t* in, size_t size) {
  if (size < HDR + latched_.size()) return false;
  uint32_t hdr[2];
  uint64_t f, ds, h;
  std::memcpy(hdr, in, 8);
  std::memcpy(&f, in + 8, 8);
  std::memcpy(&ds, in + 16, 8);
  std::memcpy(&h, in + 24, 8);
  if (hdr[0] != STATE_MAGIC || hdr[1] != STATE_VERSION || ds != size - HDR - latched_.size())
    return false;
  const uint64_t t0 = nowMicros();
  std::vector<u8> copy(in + HDR + latched_.size(), in + HDR + latched_.size() + ds);
  bool ok = false;
  {
    const ::Core::CPUThreadGuard guard(::Core::System::GetInstance());
    ok = Lockstep::LoadState(::Core::System::GetInstance(), std::span<u8>(copy));
  }
  last_load_us_ = nowMicros() - t0;
  if (!ok)
    return false;
  std::lock_guard lk(mu_);
  state_size_ = size;
  std::memcpy(latched_.data(), in + HDR, latched_.size());
  staged_ = latched_;
  field_ = parked_field_ = f;
  last_hash_ = h;
  hash_next_ = false;
  return true;
}

const uint8_t* DolphinCore::video(int& w, int& h, int& pitch, int& fmt) {
  // GPU backends draw into the surface given at boot; nothing to copy out.
  w = h = pitch = fmt = 0;
  return nullptr;
}

size_t DolphinCore::audio(const int16_t*& samples) {
  auto& system = ::Core::System::GetInstance();
  SoundStream* stream = system.GetSoundStream();
  Mixer* mixer = stream ? stream->GetMixer() : nullptr;
  if (!mixer) {
    samples = nullptr;
    return 0;
  }
  const double hz = system.GetVideoInterface().GetTargetRefreshRate();
  const double per_field = mixer->GetSampleRate() / (hz > 0 ? hz : 60.0);
  const size_t frames = size_t(field_ * per_field) - size_t((field_ - 1) * per_field);
  audio_.resize(frames * 2);
  mixer->Mix(audio_.data(), frames);
  samples = audio_.data();
  return frames;
}

}  // namespace emufii_dolphin
