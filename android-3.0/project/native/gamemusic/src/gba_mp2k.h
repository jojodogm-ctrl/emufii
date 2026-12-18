#pragma once

#include <memory>
#include <vector>

#include "internal.h"

namespace gamemusic {

// Song headers of the MP2K ("Sappy") song table, found as the longest run of entries pointing at valid songs.
std::vector<uint32_t> mp2kSongs(Source& rom);

// A GBA song the way the MP2K engine plays it: a frame-rate sequencer driving DirectSound samples and the four
// CGB channels, rendered at 32768 Hz.
class Mp2kPlayer {
public:
  static constexpr int kRate = 32768;

  Mp2kPlayer(std::shared_ptr<Source> rom, uint32_t songHeader, int loops, double fadeSeconds);
  ~Mp2kPlayer();
  bool ok() const;
  int render(int16_t* stereo, int frames);
  void seek(int64_t sample);
  int64_t position() const;
  void measure(int64_t& length, int64_t& loopStart, int64_t& loopEnd);

private:
  struct State;
  std::unique_ptr<State> state_;
};

} // namespace gamemusic
