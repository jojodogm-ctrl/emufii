#include "retro_jingle.h"

#include <cmath>

#include "lockstep/core.h"

JingleFrames::JingleFrames(double fps, double sampleRate, uint16_t startMask, size_t padSize, uint16_t confirmMask)
    : capture_(sampleRate >= 8000 && sampleRate <= 192000 ? uint32_t(std::lround(sampleRate)) : 0),
      fps_(fps), startMask_(startMask), confirmMask_(confirmMask), padSize_(padSize),
      limit_(fps >= 1 && fps <= 240 ? unsigned(std::ceil(fps * emufii::JingleCapture::kSearchSeconds)) : 0) {}

bool JingleFrames::next(const int16_t* pcm, size_t frames, uint8_t* pad) {
  capture_.feed(pcm, frames);
  if (capture_.ready() || capture_.expired() || frame_ >= limit_ || !padSize_ ||
      (padSize_ == 1 && (startMask_ | confirmMask_) > 0xff)) return false;
  const double seconds = frame_++ / fps_;
  uint16_t buttons = capture_.startPressed(seconds) ? startMask_ : 0;
  if (confirmMask_ && capture_.confirmPressed(seconds)) buttons = confirmMask_;
  pad[0] = static_cast<uint8_t>(buttons);
  if (padSize_ >= 2) pad[1] = static_cast<uint8_t>(buttons >> 8);
  return true;
}

std::vector<uint8_t> captureRetroJingle(lockstep::Core& core, double fps, double sampleRate, uint16_t startMask,
                                        uint16_t confirmMask) {
  std::vector<uint8_t> pad(core.inputSize(), 0);
  JingleFrames capture(fps, sampleRate, startMask, pad.size(), confirmMask);
  const int16_t* pcm = nullptr;
  size_t frames = 0;
  while (capture.next(pcm, frames, pad.data())) {
    core.setInput(1, pad.data());
    core.runFrame(false);
    frames = core.audio(pcm);
  }
  return capture.wav();
}
