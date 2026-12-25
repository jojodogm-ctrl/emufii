#pragma once

#include <chrono>
#include <condition_variable>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <limits>
#include <mutex>
#include <thread>
#include <utility>
#include <vector>

class RetroVideo {
 public:
  using Clock = std::chrono::steady_clock;

  struct Frame {
    int width = 0, height = 0, pitch = 0, format = 0;
    uint64_t surface = 0;
    uint32_t tick = 0;
    Clock::time_point captured;
    std::vector<uint8_t> pixels;
  };

  ~RetroVideo() { stop(); }

  template <typename Present>
  void start(Present present) {
    stop();
    stopped_ = false;
    thread_ = std::thread([this, present] {
      Frame current;
      for (;;) {
        {
          std::unique_lock<std::mutex> lock(mutex_);
          ready_.wait(lock, [this] { return stopped_ || pending_; });
          if (stopped_) return;
          std::swap(current, next_);
          pending_ = false;
        }
        present(current);
      }
    });
  }

  void stop() {
    {
      std::lock_guard<std::mutex> lock(mutex_);
      stopped_ = true;
      pending_ = false;
    }
    ready_.notify_one();
    if (thread_.joinable()) thread_.join();
  }

  void submit(const uint8_t* src, int width, int height, int pitch, int format, uint64_t surface,
              uint32_t tick = 0, Clock::time_point captured = {}) {
    if (!src || width <= 0 || height <= 0 || pitch <= 0 ||
        width > pitch / (format == 1 ? 4 : 2) ||
        size_t(height) > std::numeric_limits<size_t>::max() / size_t(pitch)) return;
    {
      std::lock_guard<std::mutex> lock(mutex_);
      if (stopped_) return;
      next_.width = width;
      next_.height = height;
      next_.pitch = pitch;
      next_.format = format;
      next_.surface = surface;
      next_.tick = tick;
      next_.captured = captured;
      next_.pixels.resize(size_t(pitch) * height);
      std::memcpy(next_.pixels.data(), src, next_.pixels.size());
      pending_ = true;
    }
    ready_.notify_one();
  }

 private:
  std::mutex mutex_;
  std::condition_variable ready_;
  bool stopped_ = true;
  bool pending_ = false;
  Frame next_;
  std::thread thread_;
};
