#pragma once

#include <map>
#include <string>
#include <vector>

#include "lockstep/core.h"
#include "lockstep/session.h"

namespace lockstep {

/** RETRO_DEVICE_SUBCLASS(JOYPAD, 1): FCEUmm's "gamepad", which on ports 3-4 switches the Four Score on. */
constexpr unsigned kRetroGamepad = (2u << 8) | 1u;

/** How a seat's bytes become libretro JOYPAD and ANALOG answers. */
struct InputMap {
  struct Button {
    uint8_t byte, bit;
    uint8_t id;  // RETRO_DEVICE_ID_JOYPAD_*
  };
  struct Axis {
    uint8_t byte;   // int8, scaled to int16 by 256
    uint8_t index;  // RETRO_DEVICE_INDEX_ANALOG_LEFT/RIGHT
    uint8_t id;     // X or Y
  };
  std::string name;
  size_t size = 1;
  int seats = 2;
  std::vector<Button> buttons;
  std::vector<Axis> axes;
};

/** "nes" (1 byte, A B Select Start Up Down Left Right), "snes" (2 bytes), "joypad16", "joypad16a" (+4 axes). */
bool inputMapFor(const std::string& system, InputMap* out);
bool isGameLink(const std::string& system);

class GameLinkLease {
 public:
  GameLinkLease() = default;
  GameLinkLease(const GameLinkLease&) = delete;
  GameLinkLease& operator=(const GameLinkLease&) = delete;
  ~GameLinkLease();
  bool acquire();

 private:
  bool held_ = false;
};

enum class HashSource { State, SystemRam };

struct LibretroOptions {
  /** The verified, absolute DLL path encoded as UTF-8 on Windows. */
  std::string corePath;
  std::string system = "nes";
  std::map<std::string, std::string> options;  // overrides; the rest keep the core's defaults
  std::map<unsigned, unsigned> portDevices;    // retro_set_controller_port_device, after load
  std::string systemDir = ".";
  std::string saveDir = ".";
  HashSource hashSource = HashSource::State;
  bool quiet = true;
  std::map<std::string, std::string> soloOptions;
};

/** A dynamically loaded libretro core; its globals mean one instance per loaded file. */
class LibretroCore : public Core, public SaveRam {
 public:
  explicit LibretroCore(const LibretroOptions& opt);
  ~LibretroCore() override;

  bool open(std::string* err);
  bool loadGame(const std::string& romPath, std::string* err, const std::vector<uint8_t>& gbaBios = {});
  Identity identity() const { return identity_; }
  double fps() const { return fps_; }
  /** The core's audio rate from retro_get_system_av_info, in Hz. */
  double sampleRate() const { return sampleRate_; }
  /** Audio-only boot previews never need the frontend's retained copy of each video frame. */
  void discardVideo();
  void setLinkSeat(int seat) { linkSeat_ = seat; }
  bool healthy() const override { return !halted_; }

  int seats() override { return map_.seats; }
  size_t inputSize() override { return map_.size; }
  void setInput(int seat, const uint8_t* in) override;
  void runFrame() override;
  size_t stateSize() override;
  bool save(uint8_t* out) override;
  bool load(const uint8_t* in) override;
  uint64_t hash() override;
  const uint8_t* video(int& w, int& h, int& pitch, int& fmt) override;
  size_t audio(const int16_t*& samples) override;

  size_t saveRamSize() override;
  bool readSaveRam(uint8_t* out) override;
  bool writeSaveRam(const uint8_t* in, size_t len) override;

  uint8_t* systemRam(size_t* len);
  unsigned serializationQuirks() const { return quirks_; }
  std::string effectiveOptions() const;

  struct Variable {
    std::string label;
    std::string value;
    std::vector<std::string> choices;
  };
  const std::map<std::string, Variable>& variables() const { return vars_; }

  // Callback entry points; public only so the C trampolines can reach them.
  bool env(unsigned cmd, void* data);
  void onVideo(const void* data, unsigned w, unsigned h, size_t pitch);
  void onAudio(const int16_t* data, size_t frames);
  int16_t onInput(unsigned port, unsigned device, unsigned index, unsigned id);

 private:
  struct Api;
  void bind() const;
  LibretroOptions opt_;
  InputMap map_;
  Api* api_ = nullptr;
  void* handle_ = nullptr;
  bool gameLoaded_ = false;
  GameLinkLease linkLease_;
  bool halted_ = false;
  int linkSeat_ = 1;
  Identity identity_;
  double fps_ = 60.0;
  double sampleRate_ = 48000.0;
  unsigned pixelFormat_ = 0;
  unsigned quirks_ = 0;
  std::map<std::string, Variable> vars_;
  std::vector<uint8_t> input_[kMaxSeats];
  std::vector<uint8_t> frame_;
  int w_ = 0, h_ = 0, pitch_ = 0;
  std::vector<int16_t> audio_;
  std::vector<uint8_t> scratch_;
  std::vector<uint8_t> rom_;
  std::string romPath_;
};

}  // namespace lockstep
