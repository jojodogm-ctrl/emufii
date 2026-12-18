#pragma once

#include <cstdint>
#include <vector>
#include "jingle_capture.h"

namespace lockstep { struct Core; }

class JingleFrames {
 public:
  JingleFrames(double fps, double sampleRate, uint16_t startMask, size_t padSize, uint16_t confirmMask = 0);
  bool next(const int16_t* pcm, size_t frames, uint8_t* pad);
  std::vector<uint8_t> wav() const { return capture_.wav(); }

 private:
  emufii::JingleCapture capture_;
  double fps_;
  uint16_t startMask_;
  uint16_t confirmMask_;
  size_t padSize_;
  unsigned frame_ = 0, limit_;
};

std::vector<uint8_t> captureRetroJingle(lockstep::Core& core, double fps, double sampleRate, uint16_t startMask,
                                        uint16_t confirmMask = 0);
