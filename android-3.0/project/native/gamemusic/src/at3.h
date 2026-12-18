#pragma once

#include <memory>

#include "internal.h"

namespace gamemusic {

struct At3Info {
  bool plus = false;
  int channels = 0, rate = 0, block = 0, delay = 0;
  uint8_t extra[14] = {};
  int64_t data = 0, dataSize = 0, samples = 0, loopStart = -1, loopEnd = -1;

  // The encoder delay plus the codec's own: what decodes before the first real sample.
  int skip() const { return delay + (plus ? 368 : 69); }
};

// A RIFF ATRAC3 or ATRAC3plus file, as PSP games keep their music.
bool at3Info(Source& file, At3Info& out);

class At3Player {
public:
  At3Player(std::shared_ptr<Source> file, const At3Info& info, int loops, double fadeSeconds);
  ~At3Player();
  bool ok() const;
  int render(int16_t* stereo, int frames);
  void seek(int64_t sample);
  int64_t position() const;

private:
  struct State;
  std::unique_ptr<State> state_;
};

} // namespace gamemusic
