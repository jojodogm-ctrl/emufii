#include "snes_core.h"

#include <dlfcn.h>

#include <cstdarg>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <iterator>

#include "libretro.h"

namespace {

SnesCore* g_core = nullptr;

// Multitap device id for controller port 2. bsnes: SUBCLASS(JOYPAD, 0); Mesen-S:
// SUBCLASS(JOYPAD, 1). Read from the core's own controller info rather than assumed.
constexpr unsigned kNoMultitap = ~0u;

bool envTrampoline(unsigned cmd, void* data) { return g_core->onEnvironment(cmd, data); }
void videoTrampoline(const void* d, unsigned w, unsigned h, size_t p) { g_core->onVideo(d, w, h, p); }
void audioTrampoline(int16_t l, int16_t r) { g_core->onAudioSample(l, r); }
size_t audioBatchTrampoline(const int16_t* d, size_t n) { return g_core->onAudioBatch(d, n); }
void pollTrampoline() {}
int16_t inputTrampoline(unsigned port, unsigned dev, unsigned idx, unsigned id) {
  return g_core->onInputState(port, dev, idx, id);
}

void logPrintf(enum retro_log_level level, const char* fmt, ...) {
  if (level < RETRO_LOG_WARN) return;
  va_list ap;
  va_start(ap, fmt);
  vfprintf(stderr, fmt, ap);
  va_end(ap);
}

uint64_t mix(uint64_t h, const uint8_t* p, size_t n) {
  // FNV-1a over 8-byte words, then a byte tail. Speed matters more than quality here.
  const uint64_t prime = 0x100000001b3ull;
  size_t i = 0;
  for (; i + 8 <= n; i += 8) {
    uint64_t w;
    std::memcpy(&w, p + i, 8);
    h = (h ^ w) * prime;
  }
  for (; i < n; ++i) h = (h ^ p[i]) * prime;
  return h;
}

}  // namespace

struct SnesCore::Api {
  void (*init)();
  void (*deinit)();
  void (*set_environment)(retro_environment_t);
  void (*set_video_refresh)(retro_video_refresh_t);
  void (*set_audio_sample)(retro_audio_sample_t);
  void (*set_audio_sample_batch)(retro_audio_sample_batch_t);
  void (*set_input_poll)(retro_input_poll_t);
  void (*set_input_state)(retro_input_state_t);
  void (*set_controller_port_device)(unsigned, unsigned);
  bool (*load_game)(const retro_game_info*);
  void (*unload_game)();
  void (*run)();
  size_t (*serialize_size)();
  bool (*serialize)(void*, size_t);
  bool (*unserialize)(const void*, size_t);
  void* (*get_memory_data)(unsigned);
  size_t (*get_memory_size)(unsigned);
  void (*get_system_info)(retro_system_info*);
  unsigned multitap = kNoMultitap;
};

SnesCore::SnesCore(const Config& cfg)
    : seats_(cfg.seats), hashState_(cfg.hashState), systemDir_(cfg.systemDir),
      options_(cfg.options) {
  if (g_core) { error_ = "one SnesCore per process"; return; }
  if (seats_ < 1 || seats_ > 5) { error_ = "seats must be 1..5"; return; }
  g_core = this;

  handle_ = dlopen(cfg.corePath.c_str(), RTLD_NOW | RTLD_LOCAL);
  if (!handle_) { error_ = std::string("dlopen: ") + dlerror(); return; }
  api_ = new Api{};
  bool missing = false;
  auto sym = [&](auto& fn, const char* name) {
    fn = reinterpret_cast<std::remove_reference_t<decltype(fn)>>(dlsym(handle_, name));
    if (!fn) { error_ += std::string(" missing ") + name; missing = true; }
  };
  sym(api_->init, "retro_init");
  sym(api_->deinit, "retro_deinit");
  sym(api_->set_environment, "retro_set_environment");
  sym(api_->set_video_refresh, "retro_set_video_refresh");
  sym(api_->set_audio_sample, "retro_set_audio_sample");
  sym(api_->set_audio_sample_batch, "retro_set_audio_sample_batch");
  sym(api_->set_input_poll, "retro_set_input_poll");
  sym(api_->set_input_state, "retro_set_input_state");
  sym(api_->set_controller_port_device, "retro_set_controller_port_device");
  sym(api_->load_game, "retro_load_game");
  sym(api_->unload_game, "retro_unload_game");
  sym(api_->run, "retro_run");
  sym(api_->serialize_size, "retro_serialize_size");
  sym(api_->serialize, "retro_serialize");
  sym(api_->unserialize, "retro_unserialize");
  sym(api_->get_memory_data, "retro_get_memory_data");
  sym(api_->get_memory_size, "retro_get_memory_size");
  sym(api_->get_system_info, "retro_get_system_info");
  if (missing) return;

  std::ifstream f(cfg.romPath, std::ios::binary);
  if (!f) { error_ = "cannot read " + cfg.romPath; return; }
  rom_.assign(std::istreambuf_iterator<char>(f), {});

  api_->set_environment(envTrampoline);
  api_->init();
  api_->set_video_refresh(videoTrampoline);
  api_->set_audio_sample(audioTrampoline);
  api_->set_audio_sample_batch(audioBatchTrampoline);
  api_->set_input_poll(pollTrampoline);
  api_->set_input_state(inputTrampoline);

  retro_game_info game{};
  game.path = cfg.romPath.c_str();
  game.data = rom_.data();
  game.size = rom_.size();
  if (!api_->load_game(&game)) { error_ = "retro_load_game refused the ROM"; return; }
  loaded_ = true;

  api_->set_controller_port_device(0, RETRO_DEVICE_JOYPAD);
  if (seats_ > 2) {
    // Supafaust has no device type for it, only its supafaust_multitap option.
    bool byOption = false;
    for (auto& kv : options_) byOption |= kv.first.find("multitap") != std::string::npos;
    if (api_->multitap != kNoMultitap) api_->set_controller_port_device(1, api_->multitap);
    else if (!byOption) { error_ = "core declares no multitap device"; return; }
  } else {
    api_->set_controller_port_device(1, RETRO_DEVICE_JOYPAD);
  }

  // bsnes builds a whole synchronized state to answer this, which runs the emulation
  // forward to a sync point. Asked once here, at frame 0, the same on every peer.
  stateSize_ = api_->serialize_size();
  if (stateSize_ == 0) { error_ = "core reports no savestate"; return; }
  ok_ = true;
}

std::map<std::string, std::string> SnesCore::supafaustOptions(int seats) {
  return {
      {"supafaust_region", "auto"},
      {"supafaust_frame_begin_vblank", "enabled"},
      {"supafaust_run_ahead", "disabled"},
      {"supafaust_multitap", seats > 2 ? "port2" : "disabled"},
      {"supafaust_cx4_clock_rate", "100"},
      {"supafaust_superfx_clock_rate", "100"},
      {"supafaust_superfx_icache", "disabled"},
      {"supafaust_audio_rate", "disabled"},
      {"supafaust_pixel_format", "rgb565"},
      {"supafaust_h_filter", "phr256blend_auto512"},
      {"supafaust_deinterlacer", "bob_offset"},
      {"supafaust_correct_aspect", "enabled"},
      {"supafaust_slstart", "0"},
      {"supafaust_slend", "223"},
      {"supafaust_slstartp", "0"},
      {"supafaust_slendp", "238"},
      // Upstream pins the emulation thread to CPU 1 and the PPU to CPU 0 by default:
      // on a big.LITTLE phone those are little cores. 0x0 leaves it to the scheduler.
      {"supafaust_thread_affinity_emu", "0x0"},
      {"supafaust_thread_affinity_ppu", "0x0"},
      // One thread. "mt" hashed identically (lockstep, mode7 ROMs, 20000 frames) but
      // buys nothing at these speeds and adds a thread per session.
      {"supafaust_renderer", "st"},
  };
}

SnesCore::~SnesCore() {
  if (api_) {
    if (loaded_) api_->unload_game();
    if (api_->deinit) api_->deinit();
    delete api_;
  }
  if (handle_) dlclose(handle_);
  if (g_core == this) g_core = nullptr;
}

void SnesCore::setInput(int seat, const uint8_t* in) {
  // Seats are 1..seats_, as LockstepSession and LibretroCore count them.
  if (seat < 1 || seat > seats_) return;
  seat -= 1;
  pads_[seat] = uint16_t(in[0] | (in[1] << 8)) & snes_input::MASK;
}

void SnesCore::runFrame() {
  audio_.clear();
  api_->run();
}

bool SnesCore::save(uint8_t* out) { return api_->serialize(out, stateSize_); }
bool SnesCore::load(const uint8_t* in) { return api_->unserialize(in, stateSize_); }

uint64_t SnesCore::hash() {
  // The full state when serializing is free of side effects, else what the core
  // exposes as memory; then the frame and its audio in both cases.
  uint64_t h = 0xcbf29ce484222325ull;
  if (hashState_) {
    scratch_.resize(stateSize_);
    if (api_->serialize(scratch_.data(), stateSize_)) h = mix(h, scratch_.data(), stateSize_);
  }
  for (unsigned id : {RETRO_MEMORY_SYSTEM_RAM, RETRO_MEMORY_VIDEO_RAM, RETRO_MEMORY_SAVE_RAM}) {
    auto* p = static_cast<const uint8_t*>(api_->get_memory_data(id));
    size_t n = api_->get_memory_size(id);
    if (p && n) h = mix(h, p, n);
  }
  if (!frame_.empty()) h = mix(h, frame_.data(), frame_.size());
  if (!audio_.empty())
    h = mix(h, reinterpret_cast<const uint8_t*>(audio_.data()), audio_.size() * 2);
  return h;
}

const uint8_t* SnesCore::video(int& w, int& h, int& pitch, int& fmt) {
  w = w_;
  h = h_;
  pitch = pitch_;
  fmt = pixelFormat_;
  return frame_.empty() ? nullptr : frame_.data();
}

size_t SnesCore::audio(const int16_t*& out) {
  out = audio_.data();
  return audio_.size() / 2;
}

bool SnesCore::onEnvironment(unsigned cmd, void* data) {
  switch (cmd) {
    case RETRO_ENVIRONMENT_GET_LOG_INTERFACE:
      static_cast<retro_log_callback*>(data)->log = logPrintf;
      return true;
    case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY:
    case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY:
    case RETRO_ENVIRONMENT_GET_CORE_ASSETS_DIRECTORY:
      *static_cast<const char**>(data) = systemDir_.c_str();
      return true;
    case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT: {
      auto f = *static_cast<const retro_pixel_format*>(data);
      if (f != RETRO_PIXEL_FORMAT_RGB565 && f != RETRO_PIXEL_FORMAT_XRGB8888) return false;
      pixelFormat_ = f;
      return true;
    }
    case RETRO_ENVIRONMENT_GET_CAN_DUPE:
      *static_cast<bool*>(data) = true;
      return true;
    case RETRO_ENVIRONMENT_GET_INPUT_BITMASKS:
      return true;
    case RETRO_ENVIRONMENT_GET_FASTFORWARDING:
      *static_cast<bool*>(data) = false;
      return true;
    case RETRO_ENVIRONMENT_GET_CORE_OPTIONS_VERSION:
      *static_cast<unsigned*>(data) = 0;  // legacy SET_VARIABLES only
      return true;
    case RETRO_ENVIRONMENT_SET_VARIABLES: {
      // "Description; first|second|...": the first value is the default.
      for (auto* v = static_cast<const retro_variable*>(data); v && v->key; ++v) {
        std::string s = v->value ? v->value : "";
        auto semi = s.find("; ");
        std::string vals = semi == std::string::npos ? s : s.substr(semi + 2);
        defaults_[v->key] = vals.substr(0, vals.find('|'));
      }
      return true;
    }
    case RETRO_ENVIRONMENT_GET_VARIABLE: {
      auto* v = static_cast<retro_variable*>(data);
      auto it = options_.find(v->key);
      if (it != options_.end()) { v->value = it->second.c_str(); return true; }
      auto d = defaults_.find(v->key);
      if (d != defaults_.end()) { v->value = d->second.c_str(); return true; }
      v->value = nullptr;
      return false;
    }
    case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE:
      *static_cast<bool*>(data) = false;
      return true;
    case RETRO_ENVIRONMENT_SET_CONTROLLER_INFO: {
      // Port 2's entry named "Multitap" gives the device id this core expects.
      auto* info = static_cast<const retro_controller_info*>(data);
      if (info && info[0].types && info[1].types) {
        for (unsigned i = 0; i < info[1].num_types; ++i) {
          const char* d = info[1].types[i].desc;
          if (d && std::strstr(d, "Multitap")) api_->multitap = info[1].types[i].id;
        }
      }
      return true;
    }
    default:
      return false;
  }
}

void SnesCore::onVideo(const void* data, unsigned w, unsigned h, size_t pitch) {
  if (!data) return;  // duplicate frame: keep the previous one
  int bpp = pixelFormat_ == RETRO_PIXEL_FORMAT_XRGB8888 ? 4 : 2;
  w_ = int(w);
  h_ = int(h);
  pitch_ = int(w) * bpp;
  frame_.resize(size_t(pitch_) * h);
  for (unsigned y = 0; y < h; ++y)
    std::memcpy(frame_.data() + size_t(y) * pitch_, static_cast<const uint8_t*>(data) + y * pitch,
                size_t(pitch_));
}

void SnesCore::onAudioSample(int16_t l, int16_t r) {
  audio_.push_back(l);
  audio_.push_back(r);
}

size_t SnesCore::onAudioBatch(const int16_t* data, size_t frames) {
  audio_.insert(audio_.end(), data, data + frames * 2);
  return frames;
}

int16_t SnesCore::onInputState(unsigned port, unsigned device, unsigned, unsigned id) {
  // Seat n is libretro port n: bsnes and Mesen-S both put multitap pads 2-5 on ports 1-4.
  if (port >= unsigned(seats_) || (device & RETRO_DEVICE_MASK) != RETRO_DEVICE_JOYPAD) return 0;
  if (id == RETRO_DEVICE_ID_JOYPAD_MASK) return int16_t(pads_[port]);
  return id < 12 ? (pads_[port] >> id) & 1 : 0;
}
