// GameCube and Wii for the lockstep engine: an embedded Dolphin, patched with
// ../patches/0001-lockstep-hooks.patch, driven one VI field per runFrame().
//
// Dolphin is a process-wide singleton (Core::System::GetInstance()): one DolphinCore
// per process, created after UICommon::Init and before nothing else boots.
#pragma once

#include <array>
#include <atomic>
#include <condition_variable>
#include <cstdint>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

#include <lockstep/core.h>

#include "dolphin_input.h"

struct WindowSystemInfo;

namespace emufii_dolphin {

struct CoreConfig {
  std::string game_path;  // disc image, .dol or .elf
  // PowerPC::CPUCore as an int: 0 interpreter, 1 Jit64, 2 JitArm64, 5 cached interpreter.
  // Every peer must name the same core; see README, "Cross-architecture".
  int cpu_core = -1;      // -1: the build's default JIT
  bool wii = false;       // decides the record size; must match the game
  int seats = 4;
  uint64_t initial_rtc = 1'000'000'000;  // seconds since 1970, chosen by the host
  std::string session_dir;               // memory card folder and SD, per session
  std::string video_backend = "Null";    // "Vulkan"/"OGL" with a surface on a device
  uint32_t hash_every = 1;               // zero hashes only requested frame boundaries
  bool fast_disc = false;                // skip drive timing during offline jingle capture
};

class DolphinCore final : public lockstep::Core {
 public:
  // Boots the game and runs to the first field boundary. Check error() before anything
  // else: a configuration Dolphin refused ends the session, never falls back to a bare boot.
  // (Dolphin builds without exceptions.)
  DolphinCore(const CoreConfig& cfg, const WindowSystemInfo& wsi);
  ~DolphinCore() override;
  const std::string& error() const { return error_; }

  int seats() override { return cfg_.seats; }
  size_t inputSize() override {
    return cfg_.wii ? dolphin_input::WII_SEAT_SIZE : dolphin_input::GC_SIZE;
  }
  void setInput(int seat, const uint8_t* in) override;
  void runFrame() override;
  void runFrame(bool captureHash) override;
  size_t stateSize() override;
  bool save(uint8_t* out) override;
  bool load(const uint8_t* in) override;
  bool loadSized(const uint8_t* in, size_t size) override;
  uint64_t hash() override { return last_hash_; }
  const uint8_t* video(int& w, int& h, int& pitch, int& fmt) override;
  size_t audio(const int16_t*& samples) override;

  // The last state Dolphin's own mapping produced for a local Wii Remote, encoded as a
  // record: what this device sends for its seat. GameCube pads are encoded by the app.
  bool sampleLocalWiimote(int slot, uint8_t out[dolphin_input::WII_SIZE]);

  uint64_t field() const { return field_; }
  uint64_t lastSaveMicros() const { return last_save_us_; }
  uint64_t lastLoadMicros() const { return last_load_us_; }

  // Hook bodies, called on Dolphin's CPU thread.
  void onField();
  bool gcPad(int channel, void* status);
  bool wiimote(int slot, void* state);

 private:
  void waitParked();
  uint64_t hashNow();

  CoreConfig cfg_;
  std::string error_;
  std::mutex mu_;
  std::condition_variable cv_;

  // staged_: what setInput wrote for the next field. latched_: what the emulated
  // machine reads now; replaced at the field boundary only, never mid-field.
  std::vector<uint8_t> staged_, latched_;
  std::array<std::array<uint8_t, dolphin_input::WII_SIZE>, 4> local_wiimote_{};
  std::array<bool, 4> local_wiimote_valid_{};

  uint64_t field_ = 0;
  uint64_t parked_field_ = 0;
  uint64_t last_hash_ = 0;
  bool hash_next_ = false;
  uint64_t last_save_us_ = 0, last_load_us_ = 0;
  size_t state_size_ = 0;
  std::vector<int16_t> audio_;
};

}  // namespace emufii_dolphin
