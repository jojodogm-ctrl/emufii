#pragma once

#include <cstddef>
#include <cstdint>

namespace lockstep {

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
  virtual void runFrame(bool captureHash) { runFrame(); }
  virtual bool loadSized(const uint8_t* data, size_t size) {
    return size == stateSize() && load(data);
  }
  virtual bool healthy() const { return true; }
};

/** Battery RAM the host pushes before frame 0; a core without one leaves the session pointer null. */
struct SaveRam {
  virtual ~SaveRam() = default;
  virtual size_t saveRamSize() = 0;
  virtual bool readSaveRam(uint8_t* out) = 0;
  virtual bool writeSaveRam(const uint8_t* in, size_t len) = 0;
};

}  // namespace lockstep
