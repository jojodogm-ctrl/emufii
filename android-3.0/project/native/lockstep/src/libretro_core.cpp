#include "lockstep/libretro_core.h"

#ifdef _WIN32
#include <windows.h>
#include <filesystem>
#else
#include <dlfcn.h>
#endif

#include <algorithm>
#include <atomic>
#include <cstdarg>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <iterator>
#include <utility>

#include "libretro_abi.h"
#include "lockstep/util.h"

namespace lockstep {

namespace {

// The core calls back through plain C function pointers: the instance being driven is set before every call in.
thread_local LibretroCore* g_current = nullptr;
thread_local bool g_quiet = true;
std::atomic_flag linkInUse = ATOMIC_FLAG_INIT;

bool envTrampoline(unsigned cmd, void* data) { return g_current && g_current->env(cmd, data); }
void videoTrampoline(const void* data, unsigned w, unsigned h, size_t pitch) {
  if (g_current) g_current->onVideo(data, w, h, pitch);
}
void audioSampleTrampoline(int16_t l, int16_t r) {
  int16_t s[2] = {l, r};
  if (g_current) g_current->onAudio(s, 1);
}
size_t audioBatchTrampoline(const int16_t* data, size_t frames) {
  if (g_current) g_current->onAudio(data, frames);
  return frames;
}
void pollTrampoline() {}
int16_t inputTrampoline(unsigned port, unsigned device, unsigned index, unsigned id) {
  return g_current ? g_current->onInput(port, device, index, id) : 0;
}
void logTrampoline(enum retro_log_level level, const char* fmt, ...) {
  if (g_quiet && level < RETRO_LOG_WARN) return;
  va_list ap;
  va_start(ap, fmt);
  fprintf(stderr, "[core] ");
  vfprintf(stderr, fmt, ap);
  va_end(ap);
}

}  // namespace

struct LibretroCore::Api {
  void (*init)();
  void (*deinit)();
  unsigned (*api_version)();
  void (*get_system_info)(retro_system_info*);
  void (*get_system_av_info)(retro_system_av_info*);
  void (*set_environment)(retro_environment_t);
  void (*set_video_refresh)(retro_video_refresh_t);
  void (*set_audio_sample)(retro_audio_sample_t);
  void (*set_audio_sample_batch)(retro_audio_sample_batch_t);
  void (*set_input_poll)(retro_input_poll_t);
  void (*set_input_state)(retro_input_state_t);
  void (*set_controller_port_device)(unsigned, unsigned);
  void (*run)();
  size_t (*serialize_size)();
  bool (*serialize)(void*, size_t);
  bool (*unserialize)(const void*, size_t);
  bool (*load_game)(const retro_game_info*);
  bool (*load_game_special)(unsigned, const retro_game_info*, size_t);
  void (*unload_game)();
  void* (*get_memory_data)(unsigned);
  size_t (*get_memory_size)(unsigned);
};

bool isGameLink(const std::string& system) {
  return system == "gb" || system == "gbc" || system == "gba";
}

bool inputMapFor(const std::string& system, InputMap* out) {
  InputMap m;
  m.name = system;
  if (system == "nes") {
    // Bit order of the NES shift register: A B Select Start Up Down Left Right.
    const uint8_t ids[8] = {8, 0, 2, 3, 4, 5, 6, 7};
    m.size = 1;
    m.seats = 4;
    for (uint8_t b = 0; b < 8; b++) m.buttons.push_back({0, b, ids[b]});
  } else if (system == "snes") {
    // SNES serial order: B Y Select Start Up Down Left Right A X L R.
    const uint8_t ids[12] = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11};
    m.size = 2;
    m.seats = 4;
    for (uint8_t b = 0; b < 12; b++) m.buttons.push_back({uint8_t(b / 8), uint8_t(b % 8), ids[b]});
  } else if (system == "joypad16" || system == "joypad16a" || system == "sms" || system == "md" ||
             isGameLink(system)) {
    m.size = 2;
    m.seats = (system == "joypad16" || system == "joypad16a") ? 4 : 2;
    for (uint8_t b = 0; b < 16; b++) m.buttons.push_back({uint8_t(b / 8), uint8_t(b % 8), b});
    if (system == "joypad16a") {
      m.size = 6;
      m.axes = {{2, 0, 0}, {3, 0, 1}, {4, 1, 0}, {5, 1, 1}};
    }
  } else {
    return false;
  }
  *out = m;
  return true;
}

LibretroCore::LibretroCore(const LibretroOptions& opt) : opt_(opt) {
  for (auto& v : input_) v.assign(kMaxInputSize, 0);
}

LibretroCore::~LibretroCore() {
  if (api_) {
    bind();
    if (gameLoaded_) api_->unload_game();
    api_->deinit();
    g_current = nullptr;
  }
  delete api_;
  if (handle_) {
#ifdef _WIN32
    FreeLibrary(static_cast<HMODULE>(handle_));
#else
    dlclose(handle_);
#endif
  }
}

bool GameLinkLease::acquire() {
  if (linkInUse.test_and_set()) return false;
  held_ = true;
  return true;
}

GameLinkLease::~GameLinkLease() {
  if (held_) linkInUse.clear();
}

void LibretroCore::bind() const {
  g_current = const_cast<LibretroCore*>(this);
  g_quiet = opt_.quiet;
}

bool LibretroCore::open(std::string* err) {
  if (!inputMapFor(opt_.system, &map_)) {
    *err = "no input mapping for system '" + opt_.system + "'";
    return false;
  }
  // Activity teardown is asynchronous. A second frontend must not deinit the active pair.
  if (isGameLink(opt_.system) && !linkLease_.acquire()) {
    *err = "a Game Link session is still open";
    return false;
  }
#ifdef _WIN32
  try {
    const auto path = std::filesystem::u8path(opt_.corePath);
    if (!path.is_absolute()) {
      *err = "an absolute core DLL path is required";
      return false;
    }
    handle_ = LoadLibraryExW(path.c_str(), nullptr, LOAD_LIBRARY_SEARCH_SYSTEM32);
  } catch (const std::filesystem::filesystem_error&) {
    *err = "the core DLL path is not valid UTF-8";
    return false;
  }
  if (!handle_) {
    *err = "LoadLibraryExW: Windows error " + std::to_string(GetLastError());
    return false;
  }
#else
  handle_ = dlopen(opt_.corePath.c_str(), RTLD_NOW | RTLD_LOCAL);
  if (!handle_) {
    *err = std::string("dlopen: ") + dlerror();
    return false;
  }
#endif
  api_ = new Api{};
  bool ok = true;
  auto sym = [&](const char* name) {
#ifdef _WIN32
    auto p = GetProcAddress(static_cast<HMODULE>(handle_), name);
#else
    auto p = dlsym(handle_, name);
#endif
    if (!p) {
      ok = false;
      *err = std::string("missing symbol ") + name;
    }
    return p;
  };
#define LOAD(field, name) api_->field = reinterpret_cast<decltype(api_->field)>(sym(name))
  LOAD(init, "retro_init");
  LOAD(deinit, "retro_deinit");
  LOAD(api_version, "retro_api_version");
  LOAD(get_system_info, "retro_get_system_info");
  LOAD(get_system_av_info, "retro_get_system_av_info");
  LOAD(set_environment, "retro_set_environment");
  LOAD(set_video_refresh, "retro_set_video_refresh");
  LOAD(set_audio_sample, "retro_set_audio_sample");
  LOAD(set_audio_sample_batch, "retro_set_audio_sample_batch");
  LOAD(set_input_poll, "retro_set_input_poll");
  LOAD(set_input_state, "retro_set_input_state");
  LOAD(set_controller_port_device, "retro_set_controller_port_device");
  LOAD(run, "retro_run");
  LOAD(serialize_size, "retro_serialize_size");
  LOAD(serialize, "retro_serialize");
  LOAD(unserialize, "retro_unserialize");
  LOAD(load_game, "retro_load_game");
  if (isGameLink(opt_.system)) LOAD(load_game_special, "retro_load_game_special");
  LOAD(unload_game, "retro_unload_game");
  LOAD(get_memory_data, "retro_get_memory_data");
  LOAD(get_memory_size, "retro_get_memory_size");
#undef LOAD
  if (!ok) {
    delete api_;
    api_ = nullptr;
    return false;
  }
  if (api_->api_version() != RETRO_API_VERSION) {
    *err = "libretro API version " + std::to_string(api_->api_version());
    delete api_;
    api_ = nullptr;
    return false;
  }
  bind();
  api_->set_environment(envTrampoline);
  api_->init();
  api_->set_video_refresh(videoTrampoline);
  api_->set_audio_sample(audioSampleTrampoline);
  api_->set_audio_sample_batch(audioBatchTrampoline);
  api_->set_input_poll(pollTrampoline);
  api_->set_input_state(inputTrampoline);
  for (auto& kv : opt_.options)
    if (!vars_.count(kv.first)) vars_[kv.first].value = kv.second;
  return true;
}

bool LibretroCore::loadGame(const std::string& romPath, std::string* err, const std::vector<uint8_t>& gbaBios) {
  const auto mode = opt_.options.find("emufii_link_mode");
  const bool radio = mode != opt_.options.end() && mode->second == "wireless";
  const bool single = mode != opt_.options.end() && mode->second == "single";
  if (mode != opt_.options.end() && (opt_.system != "gba" || (!radio && !single))) {
    *err = "unsupported Game Link mode";
    return false;
  }
  if (single ? gbaBios.size() != 16384 || crc32(gbaBios.data(), gbaBios.size()) != 0x81977335u : !gbaBios.empty()) {
    *err = "invalid GBA BIOS for this Game Link mode";
    return false;
  }
#ifdef _WIN32
  std::ifstream f;
  try {
    f.open(std::filesystem::u8path(romPath), std::ios::binary);
  } catch (const std::filesystem::filesystem_error&) {
    *err = "the cartridge path is not valid UTF-8";
    return false;
  }
#else
  std::ifstream f(romPath, std::ios::binary);
#endif
  if (!f) {
    *err = "cannot read " + romPath;
    return false;
  }
  rom_.assign(std::istreambuf_iterator<char>(f), {});
  romPath_ = romPath;
  bind();
  retro_system_info info{};
  api_->get_system_info(&info);
  // Full-path cores perform their own format handling (e.g. interleaved Mega Drive cartridges).
  retro_game_info game{romPath_.c_str(), info.need_fullpath ? nullptr : rom_.data(),
                       info.need_fullpath ? 0 : rom_.size(), nullptr};
  const bool link = isGameLink(opt_.system);
  const unsigned subsystem = opt_.system != "gba" ? 0x101 : single ? 0x203 : radio ? 0x202 : 0x201;
  const retro_game_info pair[] = {
    game, single ? retro_game_info{} : game, {nullptr, gbaBios.data(), gbaBios.size(), nullptr}
  };
  if (!(link ? api_->load_game_special(subsystem, pair, single ? 3 : 2)
             : api_->load_game(&game))) {
    *err = "the core refused " + romPath;
    return false;
  }
  gameLoaded_ = true;
  for (auto& kv : opt_.portDevices) api_->set_controller_port_device(kv.first, kv.second);
  retro_system_av_info av{};
  api_->get_system_av_info(&av);
  fps_ = av.timing.fps > 0 ? av.timing.fps : 60.0;
  sampleRate_ = av.timing.sample_rate > 0 ? av.timing.sample_rate : 48000.0;

  identity_.coreId = info.library_name ? info.library_name : "?";
  identity_.coreVersion = info.library_version ? info.library_version : "?";
  identity_.romCrc = romIdentityCrc(opt_.system, rom_);
  std::string desc = "system=" + opt_.system + "\nmap=" + map_.name + "\n" + effectiveOptions();
  for (auto& kv : opt_.portDevices) desc += "port" + std::to_string(kv.first) + "=" + std::to_string(kv.second) + "\n";
  if (link) {
    desc += "link=" + std::to_string(subsystem) + "\n";
    desc += "cartridge=" + std::to_string(fnv1a64(rom_.data(), rom_.size())) + "\n";
    if (single) desc += "bios=" + std::to_string(fnv1a64(gbaBios.data(), gbaBios.size())) + "\n";
    runFrame();
  }
  identity_.optionsHash = fnv1a64(reinterpret_cast<const uint8_t*>(desc.data()), desc.size());
  identity_.state0Hash = hash();
  if (link && (!healthy() || !identity_.state0Hash)) {
    *err = "could not initialize the Game Link pair";
    return false;
  }
  if (quirks_ & (RETRO_SERIALIZATION_QUIRK_INCOMPLETE | RETRO_SERIALIZATION_QUIRK_CORE_VARIABLE_SIZE |
                 RETRO_SERIALIZATION_QUIRK_SINGLE_SESSION | RETRO_SERIALIZATION_QUIRK_PLATFORM_DEPENDENT |
                 RETRO_SERIALIZATION_QUIRK_ENDIAN_DEPENDENT))
    fprintf(stderr, "[core] warning: serialization quirks 0x%x, resync may not be exact\n", quirks_);
  return true;
}

std::string LibretroCore::effectiveOptions() const {
  std::string s;
  for (auto& kv : vars_) s += kv.first + "=" + kv.second.value + "\n";
  return s;
}

void LibretroCore::setInput(int seat, const uint8_t* in) {
  if (seat < 1 || seat > kMaxSeats) return;
  memcpy(input_[seat - 1].data(), in, map_.size);
}

void LibretroCore::discardVideo() {
  bind();
  api_->set_video_refresh([](const void*, unsigned, unsigned, size_t) {});
}

void LibretroCore::runFrame() {
  bind();
  audio_.clear();
  api_->run();
}

size_t LibretroCore::stateSize() {
  if (isGameLink(opt_.system)) return 0;
  bind();
  return api_->serialize_size();
}

bool LibretroCore::save(uint8_t* out) {
  if (isGameLink(opt_.system)) return false;
  bind();
  return api_->serialize(out, api_->serialize_size());
}

bool LibretroCore::load(const uint8_t* in) {
  if (isGameLink(opt_.system)) return false;
  bind();
  return api_->unserialize(in, api_->serialize_size());
}

uint64_t LibretroCore::hash() {
  bind();
  if (opt_.hashSource == HashSource::SystemRam) {
    size_t n = 0;
    uint8_t* p = systemRam(&n);
    return p ? fnv1a64(p, n) : 0;
  }
  size_t n = api_->serialize_size();
  scratch_.resize(n);
  if (!api_->serialize(scratch_.data(), n)) {
    if (isGameLink(opt_.system)) halted_ = true;
    return 0;
  }
  return fnv1a64(scratch_.data(), n);
}

const uint8_t* LibretroCore::video(int& w, int& h, int& pitch, int& fmt) {
  w = w_;
  h = h_;
  pitch = pitch_;
  fmt = int(pixelFormat_);
  return frame_.empty() ? nullptr : frame_.data();
}

size_t LibretroCore::audio(const int16_t*& samples) {
  samples = audio_.data();
  return audio_.size() / 2;
}

size_t LibretroCore::saveRamSize() {
  bind();
  return api_->get_memory_data(RETRO_MEMORY_SAVE_RAM) ? api_->get_memory_size(RETRO_MEMORY_SAVE_RAM) : 0;
}

bool LibretroCore::readSaveRam(uint8_t* out) {
  bind();
  void* p = api_->get_memory_data(RETRO_MEMORY_SAVE_RAM);
  if (!p) return false;
  memcpy(out, p, api_->get_memory_size(RETRO_MEMORY_SAVE_RAM));
  return true;
}

bool LibretroCore::writeSaveRam(const uint8_t* in, size_t len) {
  bind();
  void* p = api_->get_memory_data(RETRO_MEMORY_SAVE_RAM);
  if (!p || len != api_->get_memory_size(RETRO_MEMORY_SAVE_RAM)) return false;
  memcpy(p, in, len);
  return true;
}

uint8_t* LibretroCore::systemRam(size_t* len) {
  bind();
  *len = api_->get_memory_size(RETRO_MEMORY_SYSTEM_RAM);
  return static_cast<uint8_t*>(api_->get_memory_data(RETRO_MEMORY_SYSTEM_RAM));
}

bool LibretroCore::env(unsigned cmd, void* data) {
  switch (cmd & ~unsigned(RETRO_ENVIRONMENT_EXPERIMENTAL)) {
    case RETRO_ENVIRONMENT_SHUTDOWN:
      if (!isGameLink(opt_.system)) return false;
      halted_ = true;
      return true;
    case RETRO_ENVIRONMENT_GET_CAN_DUPE:
      *static_cast<bool*>(data) = true;
      return true;
    case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT:
      pixelFormat_ = *static_cast<const unsigned*>(data);
      return true;
    case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY:
      *static_cast<const char**>(data) = opt_.systemDir.c_str();
      return true;
    case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY:
      *static_cast<const char**>(data) = opt_.saveDir.c_str();
      return true;
    case RETRO_ENVIRONMENT_GET_VARIABLE: {
      auto* v = static_cast<retro_variable*>(data);
      if (v->key && !strcmp(v->key, "emufii_link_seat") && isGameLink(opt_.system)) {
        v->value = linkSeat_ == 2 ? "2" : "1";
        return true;
      }
      auto it = vars_.find(v->key ? v->key : "");
      v->value = it == vars_.end() ? nullptr : it->second.value.c_str();
      return it != vars_.end();
    }
    case RETRO_ENVIRONMENT_SET_VARIABLES: {
      // "Description; first|second|third": the first choice is the default.
      for (auto* v = static_cast<const retro_variable*>(data); v && v->key; v++) {
        std::string spec = v->value ? v->value : "";
        auto semi = spec.find("; ");
        std::string list = semi == std::string::npos ? spec : spec.substr(semi + 2);
        Variable var;
        var.label = semi == std::string::npos ? v->key : spec.substr(0, semi);
        size_t start = 0;
        while (start <= list.size()) {
          auto bar = list.find('|', start);
          var.choices.push_back(list.substr(start, bar == std::string::npos ? std::string::npos : bar - start));
          if (bar == std::string::npos) break;
          start = bar + 1;
        }
        auto ov = opt_.options.find(v->key);
        var.value = ov != opt_.options.end() ? ov->second : (var.choices.empty() ? "" : var.choices[0]);
        auto solo = opt_.soloOptions.find(v->key);
        if (solo != opt_.soloOptions.end() &&
            std::find(var.choices.begin(), var.choices.end(), solo->second) != var.choices.end())
          var.value = solo->second;
        vars_[v->key] = std::move(var);
      }
      return true;
    }
    case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE:
      *static_cast<bool*>(data) = false;
      return true;
    case RETRO_ENVIRONMENT_GET_LOG_INTERFACE:
      static_cast<retro_log_callback*>(data)->log = logTrampoline;
      return true;
    case RETRO_ENVIRONMENT_SET_MESSAGE:
      if (!opt_.quiet) fprintf(stderr, "[core] %s\n", static_cast<const retro_message*>(data)->msg);
      return true;
    case RETRO_ENVIRONMENT_GET_LANGUAGE:
      *static_cast<unsigned*>(data) = 0;
      return true;
    case RETRO_ENVIRONMENT_GET_INPUT_BITMASKS:
      return true;
    case RETRO_ENVIRONMENT_SET_SERIALIZATION_QUIRKS:
      quirks_ = unsigned(*static_cast<const uint64_t*>(data));
      return true;
    case RETRO_ENVIRONMENT_SET_PERFORMANCE_LEVEL:
    case RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS:
    case RETRO_ENVIRONMENT_SET_SUPPORT_NO_GAME:
    case RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO:
    case RETRO_ENVIRONMENT_SET_CONTROLLER_INFO:
    case RETRO_ENVIRONMENT_SET_MEMORY_MAPS:
    case RETRO_ENVIRONMENT_SET_GEOMETRY:
      return true;
    case RETRO_ENVIRONMENT_GET_CORE_OPTIONS_VERSION:
      return false;  // version 0: the core falls back to SET_VARIABLES, which is all we parse
    default:
      return false;
  }
}

void LibretroCore::onVideo(const void* data, unsigned w, unsigned h, size_t pitch) {
  if (!data) return;  // dupe: the previous frame stays
  w_ = int(w);
  h_ = int(h);
  pitch_ = int(pitch);
  frame_.resize(size_t(h) * pitch);
  memcpy(frame_.data(), data, frame_.size());
}

void LibretroCore::onAudio(const int16_t* data, size_t frames) {
  audio_.insert(audio_.end(), data, data + frames * 2);
}

int16_t LibretroCore::onInput(unsigned port, unsigned device, unsigned index, unsigned id) {
  if (port >= kMaxSeats || int(port) >= map_.seats) return 0;
  const uint8_t* in = input_[port].data();
  switch (device & RETRO_DEVICE_MASK) {
    case RETRO_DEVICE_JOYPAD: {
      if (id == RETRO_DEVICE_ID_JOYPAD_MASK) {
        int16_t mask = 0;
        for (auto& b : map_.buttons)
          if (in[b.byte] & (1u << b.bit)) mask = int16_t(mask | (1 << b.id));
        return mask;
      }
      for (auto& b : map_.buttons)
        if (b.id == id) return (in[b.byte] >> b.bit) & 1;
      return 0;
    }
    case RETRO_DEVICE_ANALOG:
      for (auto& a : map_.axes)
        if (a.index == index && a.id == id) return int16_t(int8_t(in[a.byte]) * 256);
      return 0;
    default:
      return 0;
  }
}

}  // namespace lockstep
