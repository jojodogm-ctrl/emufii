#pragma once

#include <algorithm>
#include <cmath>
#include <cstdint>

namespace gamemusic {

// Between sequencer ticks, every voice advances at a constant pitch.
template <typename State>
void seekSequence(State& s, int64_t sample, double& clock, double period, void (State::*tick)()) {
  if (s.stopAt >= 0) sample = std::min(sample, s.stopAt);
  while (s.produced < sample && !(s.finished && s.stopAt < 0)) {
    if (clock <= 0) {
      (s.*tick)();
      clock += period;
    }
    const int frames = int(std::min<int64_t>(sample - s.produced, int(std::ceil(clock))));
    int32_t left = 0, right = 0;
    s.mix(left, right, frames);
    clock -= frames;
    s.produced += frames;
  }
}

} // namespace gamemusic
