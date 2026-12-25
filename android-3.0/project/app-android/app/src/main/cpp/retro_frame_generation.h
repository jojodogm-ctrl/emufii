#pragma once

#include <functional>

#include "retro_video.h"

class RetroFrameGeneration {
 public:
  using Frame = RetroVideo::Frame;
  using Clock = RetroVideo::Clock;
  using Presenter = std::function<void(const Frame&)>;

  explicit RetroFrameGeneration(Presenter display) : display_(std::move(display)) {}
  void present(Frame& frame);

 private:
  struct Motion { int x = 0, y = 0; bool reliable = false; };

  bool interpolate(const Frame& newer, Clock::time_point deadline);

  Presenter display_;
  Frame source_, intermediate_;
  std::vector<uint8_t> olderLuma_, newerLuma_;
  std::vector<Motion> motion_;
  Clock::time_point lastCapture_;
  uint32_t lastTick_ = 0;
  int matchedPairs_ = 0;
  bool pending_ = false;
};
