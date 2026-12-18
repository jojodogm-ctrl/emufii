#include "retro_audio.h"

#include <android/log.h>

#include <algorithm>
#include <cmath>
#include <chrono>
#include <cstring>

#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, "EmufiiRetro", __VA_ARGS__)

bool AudioOut::start(int sampleRate, int maxLatencyMs, int primeMs, bool correctClock) {
  stop();
  rate_ = sampleRate;
  correctClock_ = correctClock;
  maxFill_ = std::min(kCap - 1, size_t(sampleRate) * size_t(maxLatencyMs) / 1000);
  primeFill_ = std::min(maxFill_, size_t(sampleRate) * size_t(primeMs) / 1000);
  underruns_ = 0;
  dropped_ = 0;
  read_ = 0;
  write_ = 0;
  return open();
}

bool AudioOut::open() {
  std::lock_guard<std::mutex> lock(streamLock_);
  buffering_ = true;
  readFraction_ = 0;
  rateBias_ = 0;
  rateRatio_ = 1;
  previous_[0] = previous_[1] = 0;
  ratePpm_ = 0;
  maxCallbackFrames_ = 0;
  AAudioStreamBuilder* b = nullptr;
  if (AAudio_createStreamBuilder(&b) != AAUDIO_OK) return false;
  AAudioStreamBuilder_setDirection(b, AAUDIO_DIRECTION_OUTPUT);
  AAudioStreamBuilder_setFormat(b, AAUDIO_FORMAT_PCM_I16);
  AAudioStreamBuilder_setChannelCount(b, 2);
  // AAudio handles hardware-rate conversion; the callback only corrects clock drift.
  AAudioStreamBuilder_setSampleRate(b, rate_);
  AAudioStreamBuilder_setPerformanceMode(b, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY);
  AAudioStreamBuilder_setUsage(b, AAUDIO_USAGE_GAME);
  AAudioStreamBuilder_setContentType(b, AAUDIO_CONTENT_TYPE_SONIFICATION);
  AAudioStreamBuilder_setDataCallback(b, &AudioOut::onData, this);
  AAudioStreamBuilder_setErrorCallback(b, &AudioOut::onError, this);
  aaudio_result_t r = AAudioStreamBuilder_openStream(b, &stream_);
  AAudioStreamBuilder_delete(b);
  if (r != AAUDIO_OK) {
    LOGW("AAudio open at %d Hz: %s", rate_, AAudio_convertResultToText(r));
    stream_ = nullptr;
    return false;
  }
  // Large hardware bursts need enough headroom for the next callback and a late core frame.
  size_t burst = size_t(std::max(0, AAudioStream_getFramesPerBurst(stream_)));
  targetFill_ = std::min(maxFill_, std::max(primeFill_, burst * 3));
  fillAverage_ = double(targetFill_);
  __android_log_print(ANDROID_LOG_INFO, "EmufiiRetro", "AAudio rate=%d burst=%d buffer=%d target=%.1f ms",
      AAudioStream_getSampleRate(stream_), AAudioStream_getFramesPerBurst(stream_),
      AAudioStream_getBufferSizeInFrames(stream_), 1000.0 * targetFill_ / rate_);
  AAudioStream_requestStart(stream_);
  return true;
}

int AudioOut::hardwareUnderruns() const {
  std::lock_guard<std::mutex> lock(streamLock_);
  return stream_ ? AAudioStream_getXRunCount(stream_) : -1;
}

void AudioOut::stop() {
  std::lock_guard<std::mutex> lock(streamLock_);
  if (!stream_) return;
  AAudioStream_requestStop(stream_);
  AAudioStream_close(stream_);
  stream_ = nullptr;
}

void AudioOut::push(const int16_t* samples, size_t frames) {
  // A headset plugged in or out kills the stream; it is reopened from this thread, never the callback.
  if (reopen_.exchange(false)) {
    stop();
    open();
  }
  size_t w = write_.load(std::memory_order_relaxed);
  size_t r = read_.load(std::memory_order_acquire);
  size_t room = maxFill_ > (w - r) ? maxFill_ - (w - r) : 0;
  if (frames > room) dropped_.fetch_add(frames - room, std::memory_order_relaxed);
  frames = std::min(frames, room);
  for (size_t i = 0; i < frames; i++) {
    size_t at = ((w + i) & (kCap - 1)) * 2;
    ring_[at] = samples[i * 2];
    ring_[at + 1] = samples[i * 2 + 1];
  }
  write_.store(w + frames, std::memory_order_release);
}

aaudio_data_callback_result_t AudioOut::onData(AAudioStream*, void* user, void* data, int32_t frames) {
  auto* self = static_cast<AudioOut*>(user);
  auto* out = static_cast<int16_t*>(data);
  int maximum = self->maxCallbackFrames_.load(std::memory_order_relaxed);
  if (frames > maximum) self->maxCallbackFrames_.store(frames, std::memory_order_relaxed);
  size_t r = self->read_.load(std::memory_order_relaxed);
  size_t w = self->write_.load(std::memory_order_acquire);
  if (self->buffering_) {
    size_t prime = std::min(self->maxFill_, self->targetFill_ + size_t(frames) / 2 + 2);
    if (w - r < prime) {
      memset(out, 0, size_t(frames) * 4);
      return AAUDIO_CALLBACK_RESULT_CONTINUE;
    }
    self->buffering_ = false;
  }
  double target = double(std::max(size_t(1), self->targetFill_));
  if (self->correctClock_) {
    double dt = double(frames) / self->rate_;
    // Correct only the output clock, within 0.5%; emulation stays on the VI clock.
    // Pre-read depth includes half a callback more than the average queued latency.
    double depth = double(w - r) - self->readFraction_ - double(frames) * 0.5;
    self->fillAverage_ += dt / (0.1 + dt) * (depth - self->fillAverage_);
    double error = (self->fillAverage_ - target) / target;
    self->rateBias_ = std::clamp(self->rateBias_ + error * dt * 0.0005, -0.005, 0.005);
    double desired = std::clamp(1.0 + self->rateBias_ + error * 0.005, 0.995, 1.005);
    self->rateRatio_ += std::clamp(desired - self->rateRatio_, -dt * 0.002, dt * 0.002);
    self->ratePpm_.store(int(std::lround((self->rateRatio_ - 1.0) * 1e6)), std::memory_order_relaxed);
  }

  int32_t n = 0;
  for (; n < frames && w - r >= 3; ++n) {
    size_t at = (r & (kCap - 1)) * 2;
    size_t next = ((r + 1) & (kCap - 1)) * 2;
    size_t after = ((r + 2) & (kCap - 1)) * 2;
    double t = self->readFraction_;
    for (int channel = 0; channel < 2; ++channel) {
      double a = self->previous_[channel];
      double b = self->ring_[at + channel];
      double c = self->ring_[next + channel];
      double d = self->ring_[after + channel];
      double value = b + t * (0.5 * (c - a) + t * (a - 2.5 * b + 2 * c - 0.5 * d +
          t * (0.5 * (d - a) + 1.5 * (b - c))));
      out[n * 2 + channel] = int16_t(std::clamp(std::lround(value), -32768L, 32767L));
    }
    self->readFraction_ += self->rateRatio_;
    size_t advance = size_t(self->readFraction_);
    if (advance) {
      size_t last = ((r + advance - 1) & (kCap - 1)) * 2;
      self->previous_[0] = self->ring_[last];
      self->previous_[1] = self->ring_[last + 1];
      r += advance;
      self->readFraction_ -= double(advance);
    }
  }
  if (n < frames) {
    memset(out + n * 2, 0, (size_t(frames) - n) * 4);
    self->buffering_ = true;
    self->fillAverage_ = target;
    self->underruns_.fetch_add(1, std::memory_order_relaxed);
  }
  self->read_.store(r, std::memory_order_release);
  return AAUDIO_CALLBACK_RESULT_CONTINUE;
}

void AudioOut::onError(AAudioStream*, void* user, aaudio_result_t error) {
  if (error == AAUDIO_ERROR_DISCONNECTED) static_cast<AudioOut*>(user)->reopen_ = true;
}

void AudioPump::start(AudioOut& output, Source source, void* context) {
  stop();
  if (!source || output.sampleRate() <= 0) return;
  pulls_ = misses_ = silentFrames_ = longestSilence_ = 0;
  quit_ = false;
  thread_ = std::thread([this, &output, source, context] {
    const size_t chunk = std::clamp(size_t(output.sampleRate() / 50), size_t(1), size_t(4096));
    std::vector<int16_t> samples(chunk * 2);
    uint64_t silent = 0;
    while (!quit_.load(std::memory_order_acquire)) {
      output.push(nullptr, 0);
      const size_t target = output.targetFrames() + size_t(output.maxCallbackFrames()) / 2 + 2;
      if (output.queuedFrames() < target) {
        size_t frames = source(context, samples.data(), chunk);
        pulls_.fetch_add(1, std::memory_order_relaxed);
        if (frames == 0 || frames > chunk) {
          misses_.fetch_add(1, std::memory_order_relaxed);
        } else {
          for (size_t i = 0; i < frames; ++i) {
            if (samples[i * 2] == 0 && samples[i * 2 + 1] == 0) {
              ++silent;
              silentFrames_.fetch_add(1, std::memory_order_relaxed);
            } else {
              silent = 0;
            }
            if (silent > longestSilence_.load(std::memory_order_relaxed))
              longestSilence_.store(silent, std::memory_order_relaxed);
          }
          output.push(samples.data(), frames);
          continue;
        }
      }
      std::this_thread::sleep_for(std::chrono::milliseconds(1));
    }
  });
}

void AudioPump::stop() {
  quit_.store(true, std::memory_order_release);
  if (thread_.joinable()) thread_.join();
}
