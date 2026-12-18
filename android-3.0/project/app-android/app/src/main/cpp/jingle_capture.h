#pragma once

#include <algorithm>
#include <cstddef>
#include <cstdint>
#include <vector>

namespace emufii {

// Consumes the core's stereo PCM in emulated time, irrespective of how quickly
// the host runs frames. The WAV keeps the core's original sample rate.
class JingleCapture {
public:
  static constexpr unsigned kSearchSeconds = 90;

  explicit JingleCapture(uint32_t sampleRate)
      : rate_(sampleRate >= 8000 && sampleRate <= 192000 ? sampleRate : 0),
        window_(2 * (rate_ / 50)) {}

  bool ready() const { return rate_ != 0 && clip_.size() == 2 * clipFrames(); }
  bool expired() const { return rate_ == 0 || (searched_ == searchFrames() && !ready()); }

  // Poll once before each video frame. Time comes from the emulator, including
  // on cores that produce no PCM at all until the title screen is dismissed.
  bool startPressed(double emulatedSeconds) {
    if (emulatedSeconds < releaseStartAt_) return true;
    if (startCount_ == 2 || emulatedSeconds < nextStartAt_ || !clip_.empty()) return false;
    ++startCount_;
    releaseStartAt_ = emulatedSeconds + 0.1;
    nextStartAt_ = emulatedSeconds + kStartWaitSeconds;
    return true;
  }

  bool confirmPressed(double emulatedSeconds) {
    if (emulatedSeconds < releaseConfirmAt_) return true;
    if (releaseConfirmAt_ != 0 || startCount_ < 2 || emulatedSeconds < nextStartAt_ || !clip_.empty()) return false;
    releaseConfirmAt_ = emulatedSeconds + 0.1;
    return true;
  }

  void feed(const int16_t* stereo, size_t frames) {
    while (frames != 0 && !ready() && !expired()) {
      const size_t windowFrames = std::min(window_.size() / 2, clipFrames() - clip_.size() / 2);
      const size_t take = std::min({frames, windowFrames - buffered_, searchFrames() - searched_});
      std::copy_n(stereo, take * 2, window_.data() + buffered_ * 2);
      stereo += take * 2;
      frames -= take;
      searched_ += take;
      buffered_ += take;
      if (buffered_ == windowFrames) {
        considerWindow();
        buffered_ = 0;
      }
    }
  }

  std::vector<uint8_t> wav() const {
    if (!ready()) return {};
    const auto bytes = static_cast<uint32_t>(clip_.size() * sizeof(int16_t));
    std::vector<uint8_t> out;
    out.reserve(44 + bytes);
    auto put16 = [&](uint16_t v) {
      out.push_back(static_cast<uint8_t>(v));
      out.push_back(static_cast<uint8_t>(v >> 8));
    };
    auto put32 = [&](uint32_t v) {
      put16(static_cast<uint16_t>(v));
      put16(static_cast<uint16_t>(v >> 16));
    };
    out.insert(out.end(), {'R', 'I', 'F', 'F'});
    put32(bytes + 36);
    out.insert(out.end(), {'W', 'A', 'V', 'E', 'f', 'm', 't', ' '});
    put32(16);
    put16(1);  // linear PCM
    put16(2);
    put32(rate_);
    put32(rate_ * 4);
    put16(4);
    put16(16);
    out.insert(out.end(), {'d', 'a', 't', 'a'});
    put32(bytes);
    for (int16_t sample : clip_) put16(static_cast<uint16_t>(sample));
    return out;
  }

private:
  size_t clipFrames() const { return rate_ * 10; }
  size_t searchFrames() const { return rate_ * kSearchSeconds; }

  bool audible() const {
    // RMS above -54 dBFS in either channel after removing DC. Some cores
    // output a constant offset during boot, and stereo can be out of phase.
    const int64_t n = static_cast<int64_t>(buffered_);
    for (size_t channel = 0; channel < 2; ++channel) {
      int64_t sum = 0;
      int64_t squares = 0;
      for (size_t i = channel; i < buffered_ * 2; i += 2) {
        const int64_t sample = window_[i];
        sum += sample;
        squares += sample * sample;
      }
      if (squares * n - sum * sum >= (64 * n) * (64 * n)) return true;
    }
    return false;
  }

  void considerWindow() {
    if (audible()) {
      checkForNewPassage();
      audibleFrames_ += buffered_;
      quietFrames_ = 0;
    } else {
      if (clip_.empty()) return;
      quietFrames_ += buffered_;
      if (quietFrames_ >= shortPauseFrames()) nextPassageAt_ = 0;
      // A gap after a short startup sound discards that candidate. Once
      // two seconds of sound have accumulated, allow longer musical rests.
      const size_t maxRest = audibleFrames_ < rate_ * 2 ? rate_ / 5 : rate_ * 3 / 2;
      if (quietFrames_ >= maxRest) {
        discardCandidate();
        return;
      }
    }
    if (clip_.empty()) clip_.reserve(2 * clipFrames());
    clip_.insert(clip_.end(), window_.begin(), window_.begin() + buffered_ * 2);
    if (clip_.size() == 2 * clipFrames() && audibleFrames_ < 2 * rate_) discardCandidate();
  }

  size_t shortPauseFrames() const { return rate_ / 20; }

  void checkForNewPassage() {
    // After the first short pause, wait for half a second of sustained
    // audio. Another pause within that time suggests a staccato phrase.
    if (!checkedFirstPause_ && quietFrames_ >= shortPauseFrames() && audibleFrames_ < 2 * rate_) {
      checkedFirstPause_ = true;
      nextPassageAt_ = clip_.size() / 2;
      earlierAudible_ = audibleFrames_;
    }
    if (nextPassageAt_ != 0 && clip_.size() / 2 + buffered_ - nextPassageAt_ >= rate_ / 2) {
      clip_.erase(clip_.begin(), clip_.begin() + 2 * nextPassageAt_);
      audibleFrames_ -= earlierAudible_;
      nextPassageAt_ = 0;
    }
  }

  void discardCandidate() {
    clip_.clear();
    audibleFrames_ = 0;
    quietFrames_ = 0;
    checkedFirstPause_ = false;
    nextPassageAt_ = 0;
  }

  uint32_t rate_;
  static constexpr double kStartWaitSeconds = 15.0;
  double nextStartAt_ = kStartWaitSeconds;
  double releaseStartAt_ = 0.0;
  double releaseConfirmAt_ = 0.0;
  unsigned startCount_ = 0;
  std::vector<int16_t> window_;
  std::vector<int16_t> clip_;
  size_t buffered_ = 0;
  size_t searched_ = 0;
  size_t audibleFrames_ = 0;
  size_t quietFrames_ = 0;
  bool checkedFirstPause_ = false;
  size_t nextPassageAt_ = 0;
  size_t earlierAudible_ = 0;
};

} // namespace emufii
