#pragma once

#include <memory>
#include <string>
#include <vector>

#include "internal.h"

namespace gamemusic {

struct SdatSequence {
  int index = 0;  // in the SDAT's SEQ record
  std::string name;
  int volume = 127;
  int file = -1, bank = -1;  // two entries naming the same sequence through the same bank play the same thing
};

// The sequences an SDAT names, with the bank and wave archives they play through.
std::vector<SdatSequence> sdatSequences(Source& sdat);

// A DS sequence rendered the way the console's sound driver plays it: a 192 Hz sequencer tick driving up to
// sixteen channels of SWAV samples, PSG squares and noise, mixed at 32728 Hz.
class SseqPlayer {
public:
  static constexpr int kRate = 32728;

  SseqPlayer(std::shared_ptr<Source> sdat, int sequence, int loops, double fadeSeconds);
  ~SseqPlayer();
  bool ok() const;
  int render(int16_t* stereo, int frames);
  void seek(int64_t sample);
  int64_t position() const;
  // Samples to the first time the sequence jumps back, and to where that jump returns; -1 when it never loops.
  void measure(int64_t& length, int64_t& loopStart, int64_t& loopEnd);

private:
  struct State;
  std::unique_ptr<State> state_;
};

} // namespace gamemusic
