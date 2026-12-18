// SNES core for the lockstep engine: a libretro core loaded with dlopen.
//
// The Core interface below is a copy of the engine's. Once native/lockstep/ publishes
// its header, define EMUFII_LOCKSTEP_CORE_INTERFACE and include that header first.
#pragma once

#include <cstddef>
#include <cstdint>
#include <map>
#include <string>
#include <vector>

#ifndef EMUFII_LOCKSTEP_CORE_INTERFACE
#define EMUFII_LOCKSTEP_CORE_INTERFACE
struct Core {
  virtual ~Core() = default;
  virtual int seats() = 0;
  virtual size_t inputSize() = 0;
  virtual void setInput(int seat, const uint8_t* in) = 0;
  virtual void runFrame() = 0;
  virtual size_t stateSize() = 0;
  virtual bool save(uint8_t*) = 0;
  virtual bool load(const uint8_t*) = 0;
  virtual uint64_t hash() = 0;
  virtual const uint8_t* video(int& w, int& h, int& pitch, int& fmt) = 0;
  virtual size_t audio(const int16_t*&) = 0;
};
#endif

// Seat input, 2 bytes little-endian. Bit i is RETRO_DEVICE_ID_JOYPAD id i, which is
// also the SNES serial order ($4218 read from bit 15 down):
//   0 B  1 Y  2 Select  3 Start  4 Up  5 Down  6 Left  7 Right  8 A  9 X  10 L  11 R
// Bits 12-15 are ignored.
namespace snes_input {
constexpr uint16_t B = 1u << 0, Y = 1u << 1, SELECT = 1u << 2, START = 1u << 3;
constexpr uint16_t UP = 1u << 4, DOWN = 1u << 5, LEFT = 1u << 6, RIGHT = 1u << 7;
constexpr uint16_t A = 1u << 8, X = 1u << 9, L = 1u << 10, R = 1u << 11;
constexpr uint16_t MASK = 0x0FFF;
}  // namespace snes_input

// libretro callbacks carry no user pointer: one instance per process.
class SnesCore final : public Core {
 public:
  struct Config {
    std::string corePath;
    std::string romPath;
    std::string systemDir = ".";
    // Seats 3-5 exist only through the multitap in controller port 2.
    int seats = 2;
    std::map<std::string, std::string> options;
    // Hash the full savestate. Only for a core whose retro_serialize has no effect on
    // the emulation: true for Supafaust, measured; false for bsnes, which runs forward.
    bool hashState = true;
  };

  // Every Supafaust option that changes emulation or its output, at one value for
  // every peer. Netplay carries inputs, not options.
  static std::map<std::string, std::string> supafaustOptions(int seats);

  explicit SnesCore(const Config& cfg);
  ~SnesCore() override;

  bool ok() const { return ok_; }
  const std::string& error() const { return error_; }

  int seats() override { return seats_; }
  size_t inputSize() override { return 2; }
  void setInput(int seat, const uint8_t* in) override;
  void runFrame() override;
  size_t stateSize() override { return stateSize_; }
  bool save(uint8_t* out) override;
  bool load(const uint8_t* in) override;
  uint64_t hash() override;
  const uint8_t* video(int& w, int& h, int& pitch, int& fmt) override;
  size_t audio(const int16_t*& out) override;

  // Callback entry points, public for the C trampolines only.
  bool onEnvironment(unsigned cmd, void* data);
  void onVideo(const void* data, unsigned w, unsigned h, size_t pitch);
  void onAudioSample(int16_t l, int16_t r);
  size_t onAudioBatch(const int16_t* data, size_t frames);
  int16_t onInputState(unsigned port, unsigned device, unsigned index, unsigned id);

 private:
  struct Api;
  Api* api_ = nullptr;
  void* handle_ = nullptr;
  bool ok_ = false;
  bool loaded_ = false;
  std::string error_;
  int seats_ = 2;
  size_t stateSize_ = 0;
  uint16_t pads_[5] = {};
  int pixelFormat_ = 0;
  std::vector<uint8_t> frame_;
  int w_ = 0, h_ = 0, pitch_ = 0;
  std::vector<int16_t> audio_;
  std::vector<uint8_t> rom_;
  bool hashState_ = true;
  std::vector<uint8_t> scratch_;
  std::string systemDir_;
  std::map<std::string, std::string> options_;
  std::map<std::string, std::string> defaults_;
};
