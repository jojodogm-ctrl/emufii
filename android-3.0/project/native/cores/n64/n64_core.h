// N64 core for the lockstep engine: Mupen64Plus-Next (libretro) with paraLLEl-RDP on a
// headless Vulkan device the adapter owns. One instance per process: libretro callbacks
// carry no user pointer and the core keeps its machine in globals.
#pragma once

#include <cstddef>
#include <cstdint>
#include <map>
#include <string>
#include <vector>

#include "lockstep/core.h"

// Seat input, 4 bytes:
//   bytes 0-1  buttons, little-endian, bits below (14 and 15 ignored)
//   byte  2    stick X, int8, N64 units, right positive
//   byte  3    stick Y, int8, N64 units, up positive
// The stick reaches the game unchanged (patch EMUFII_LOCKSTEP); -128 is clamped to -127.
// A real pad tops out near +-80, which is what a frontend should map full deflection to.
namespace n64_input {
constexpr uint16_t A = 1u << 0, B = 1u << 1, Z = 1u << 2, START = 1u << 3;
constexpr uint16_t UP = 1u << 4, DOWN = 1u << 5, LEFT = 1u << 6, RIGHT = 1u << 7;
constexpr uint16_t L = 1u << 8, R = 1u << 9;
constexpr uint16_t C_UP = 1u << 10, C_DOWN = 1u << 11, C_LEFT = 1u << 12, C_RIGHT = 1u << 13;
constexpr uint16_t MASK = 0x3FFF;
}  // namespace n64_input

class N64Core final : public lockstep::Core, public lockstep::SaveRam {
 public:
  struct Config {
    std::string corePath;
    std::string romPath;
    std::string dataDir = ".";  // system and save directory; the core writes Mupen64plus/ under it
    std::string optionsPath;    // key = "value" lines, core-options.cfg
    std::map<std::string, std::string> overrides;
    int seats = 4;
    int vulkanDevice = -1;  // physical device index; -1 takes the first
    void* vulkanLibrary = nullptr;
    std::string requiredVulkanDevicePrefix;
    bool supportsEarlyDeinit = false;  // Stock Mupen enters the game thread if deinitialized before retro_run.
  };

  explicit N64Core(const Config& cfg);
  ~N64Core() override;

  bool ok() const { return ok_; }
  bool vulkanUnavailable() const { return vulkanUnavailable_; }
  const std::string& error() const { return error_; }

  int seats() override { return seats_; }
  size_t inputSize() override { return 4; }
  void setInput(int seat, const uint8_t* in) override;
  void runFrame() override;
  size_t stateSize() override { return stateSize_; }
  bool save(uint8_t* out) override;
  bool load(const uint8_t* in) override;
  uint64_t hash() override;
  const uint8_t* video(int& w, int& h, int& pitch, int& fmt) override;
  size_t audio(const int16_t*& out) override;

  size_t saveRamSize() override;
  bool readSaveRam(uint8_t* out) override;
  bool writeSaveRam(const uint8_t* in, size_t len) override;

  const uint8_t* rdram(size_t& size);
  const std::map<std::string, std::string>& optionDefaults() const { return defaults_; }
  const std::string& vulkanDeviceName() const { return deviceName_; }
  const std::string& libraryName() const { return libraryName_; }
  const std::string& libraryVersion() const { return libraryVersion_; }
  const std::vector<uint8_t>& romImage() const { return rom_; }
  double fps() const { return fps_; }
  double sampleRate() const { return sampleRate_; }

  // Callback entry points, public for the C trampolines only.
  bool onEnvironment(unsigned cmd, void* data);
  void onVideo(const void* data, unsigned w, unsigned h, size_t pitch);
  size_t onAudioBatch(const int16_t* data, size_t frames);
  int16_t onInputState(unsigned port, unsigned device, unsigned index, unsigned id);

  struct Vk;  // public for the Vulkan interface trampolines

 private:
  struct Api;
  bool fail(const std::string& why);
  bool initVulkan();
  void waitGpu();

  Api* api_ = nullptr;
  Vk* vk_ = nullptr;
  void* handle_ = nullptr;
  bool ok_ = false;
  bool vulkanUnavailable_ = false;
  bool loaded_ = false;
  bool canDeinit_ = false;
  std::string error_;
  std::string dataDir_;
  std::string deviceName_;
  std::string libraryName_, libraryVersion_;
  double fps_ = 60.0;
  double sampleRate_ = 44100.0;
  int seats_ = 4;
  int vulkanDevice_ = -1;
  void* vulkanLibrary_ = nullptr;
  std::string requiredVulkanDevicePrefix_;
  size_t stateSize_ = 0;
  size_t coreStateSize_ = 0;
  uint64_t hash_ = 0;
  bool hashValid_ = false;
  std::vector<uint8_t> rom_;
  std::map<std::string, std::string> defaults_;
  std::map<std::string, std::string> options_;
  uint16_t buttons_[4] = {};
  int16_t stickX_[4] = {};
  int16_t stickY_[4] = {};
  std::vector<int16_t> audio_;
  std::vector<uint8_t> frame_;
  int frameW_ = 0, frameH_ = 0;
  bool frameValid_ = false;
  bool frameRead_ = false;
};
