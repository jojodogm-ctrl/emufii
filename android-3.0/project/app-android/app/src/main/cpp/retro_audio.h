#pragma once

#include <aaudio/AAudio.h>

#include <atomic>
#include <cstddef>
#include <cstdint>
#include <mutex>
#include <thread>
#include <vector>

class AudioOut {
 public:
  ~AudioOut() { stop(); }
  bool start(int sampleRate, int maxLatencyMs, int primeMs, bool correctClock = true);
  void stop();
  void push(const int16_t* samples, size_t frames);
  int sampleRate() const { return rate_; }
  size_t targetFrames() const { return targetFill_; }
  uint64_t underruns() const { return underruns_.load(); }
  uint64_t droppedFrames() const { return dropped_.load(); }
  int rateCorrectionPpm() const { return ratePpm_.load(); }
  int maxCallbackFrames() const { return maxCallbackFrames_.load(); }
  int hardwareUnderruns() const;
  size_t queuedFrames() const {
    size_t read = read_.load(std::memory_order_acquire);
    return write_.load(std::memory_order_acquire) - read;
  }

 private:
  static aaudio_data_callback_result_t onData(AAudioStream*, void* user, void* data, int32_t frames);
  static void onError(AAudioStream*, void* user, aaudio_result_t error);
  bool open();

  AAudioStream* stream_ = nullptr;
  mutable std::mutex streamLock_;
  int rate_ = 0;
  bool correctClock_ = true;
  size_t maxFill_ = 0;
  size_t primeFill_ = 0;
  size_t targetFill_ = 0;
  static constexpr size_t kCap = 1 << 15;  // frames, a power of two
  std::vector<int16_t> ring_ = std::vector<int16_t>(kCap * 2);
  std::atomic<size_t> read_{0}, write_{0};
  std::atomic<bool> reopen_{false};
  bool buffering_ = true;
  double readFraction_ = 0;
  double fillAverage_ = 0;
  double rateBias_ = 0;
  double rateRatio_ = 1;
  int16_t previous_[2] = {};
  std::atomic<int> ratePpm_{0};
  std::atomic<int> maxCallbackFrames_{0};
  std::atomic<uint64_t> underruns_{0}, dropped_{0};
};

class AudioPump {
 public:
  using Source = size_t (*)(void*, int16_t*, size_t);
  ~AudioPump() { stop(); }
  void start(AudioOut& output, Source source, void* context);
  void stop();
  uint64_t pulls() const { return pulls_.load(); }
  uint64_t misses() const { return misses_.load(); }
  uint64_t silentFrames() const { return silentFrames_.load(); }
  uint64_t longestSilence() const { return longestSilence_.load(); }

 private:
  std::thread thread_;
  std::atomic<bool> quit_{true};
  std::atomic<uint64_t> pulls_{0}, misses_{0}, silentFrames_{0}, longestSilence_{0};
};
